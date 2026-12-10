/*
 * anchor.c —— ANCHOR v2 记忆内核（C 实现，JNI 暴露给 Kotlin）
 *
 * 与 anchor.js（v1）同一套模型，改动：
 *   - 四通道 + 稳定度 + 难度 + 干扰邻域，全部在 C 里算，Kotlin 只负责画界面
 *   - 词库从 assets/words.tsv 解析进来（9k+ 词），状态可二进制导出/导入
 *   - 组队做成 O(n log n)，支持 9k 词规模
 *
 * 线程模型：所有调用都从主线程 JNI 进来，不加锁。
 */
#ifdef ANCHOR_HOST_TEST
#include <stddef.h>
#else
#include <jni.h>
#endif
#include <stdlib.h>
#include <string.h>
#include <math.h>
#include <stdint.h>
#include <stdio.h>
#include <time.h>

#define DAY_MS 86400000.0

/* ---------- 词条 ---------- */
typedef struct {
    int off[9];      /* 0 level 1 word 2 phon 3 pos 4 meaning 5 ex 6 excn 7 phrase 8 extra */
    int len[9];
} Word;

/* ---------- 记忆状态 ---------- */
typedef struct {
    float S;         /* 稳定度（天） */
    float D;         /* 难度 1..10 */
    float cap[4];    /* 认/忆/拼/用 */
    double last;     /* 上次作答（ms） */
    double due;      /* 下次到期（ms） */
    int32_t seen;
    int32_t lapses;
    int32_t streak;
} AState;

static char   *g_text = NULL;
static int     g_text_len = 0;
static Word   *g_words = NULL;
static int     g_word_count = 0;
static AState *g_state = NULL;
static unsigned char *g_allow = NULL;   /* 阶段/词包过滤，NULL 表示全量 */
static int    *g_fam = NULL;            /* 每词的干扰族编号，解析后算一次 */
static int    *g_famsize = NULL;
static int     g_famn = 0;
static uint64_t *g_hash = NULL;         /* 每词 word 字段的 64 位指纹，存档按它对齐 */
static char   *g_acc = NULL;            /* 多段词库/词包拼装缓冲 */
static int     g_acc_len = 0, g_acc_cap = 0;

static double clampd(double x, double lo, double hi) { return x < lo ? lo : (x > hi ? hi : x); }
static float  clampf(float x, float lo, float hi) { return x < lo ? lo : (x > hi ? hi : x); }

static void state_fresh(int i);
static int parse_tsv(const char *src, int len);
static void fam_key(int i, char *key);
static void build_fams(void);
static uint64_t hash_word(const char *p, int n);
static void build_hash(void);
static int parse_tsv(const char *src, int len);

/* ---------- ANPK 容器 ----------
   28 字节头 + ChaCha20 密文。密钥以异或散射形式存在，源码里看不到原值。 */
typedef struct {
    int ver, hdr;
    uint32_t crc, version;
    uint64_t plen;
    uint16_t lang, kind;
    unsigned char salt[8];
    unsigned char nonce[12];
} ANPHead;

static const unsigned char ANP_KEY_OBF[32] = {
    0xDC, 0x96, 0x70, 0xCB, 0xF5, 0xB7, 0xFD, 0xF8,
    0x42, 0xF1, 0x3B, 0x61, 0x18, 0xCA, 0x5B, 0x5B,
    0x42, 0xC5, 0xA1, 0x65, 0x91, 0x6D, 0xCA, 0x0C,
    0x3A, 0x88, 0x05, 0x77, 0x2C, 0x2E, 0x38, 0x91
};

static void anp_key(unsigned char out[32]) {
    for (int i = 0; i < 32; i++)
        out[i] = (unsigned char) (ANP_KEY_OBF[i] ^ ((i * 29 + 17) & 0xff) ^ 0xA7);
}

#define ROTL32(v, n) ((uint32_t) (((v) << (n)) | ((v) >> (32 - (n)))))

static void chacha_block(const uint32_t in[16], uint32_t out[16]) {
    uint32_t x[16];
    memcpy(x, in, 64);
    for (int i = 0; i < 10; i++) {
        x[0] += x[4]; x[12] = ROTL32(x[12] ^ x[0], 16);
        x[8] += x[12]; x[4] = ROTL32(x[4] ^ x[8], 12);
        x[0] += x[4]; x[12] = ROTL32(x[12] ^ x[0], 8);
        x[8] += x[12]; x[4] = ROTL32(x[4] ^ x[8], 7);
        x[1] += x[5]; x[13] = ROTL32(x[13] ^ x[1], 16);
        x[9] += x[13]; x[5] = ROTL32(x[5] ^ x[9], 12);
        x[1] += x[5]; x[13] = ROTL32(x[13] ^ x[1], 8);
        x[9] += x[13]; x[5] = ROTL32(x[5] ^ x[9], 7);
        x[2] += x[6]; x[14] = ROTL32(x[14] ^ x[2], 16);
        x[10] += x[14]; x[6] = ROTL32(x[6] ^ x[10], 12);
        x[2] += x[6]; x[14] = ROTL32(x[14] ^ x[2], 8);
        x[10] += x[14]; x[6] = ROTL32(x[6] ^ x[10], 7);
        x[3] += x[7]; x[15] = ROTL32(x[15] ^ x[3], 16);
        x[11] += x[15]; x[7] = ROTL32(x[7] ^ x[11], 12);
        x[3] += x[7]; x[15] = ROTL32(x[15] ^ x[3], 8);
        x[11] += x[15]; x[7] = ROTL32(x[7] ^ x[11], 7);

        x[0] += x[5]; x[15] = ROTL32(x[15] ^ x[0], 16);
        x[10] += x[15]; x[5] = ROTL32(x[5] ^ x[10], 12);
        x[0] += x[5]; x[15] = ROTL32(x[15] ^ x[0], 8);
        x[10] += x[15]; x[5] = ROTL32(x[5] ^ x[10], 7);
        x[1] += x[6]; x[12] = ROTL32(x[12] ^ x[1], 16);
        x[11] += x[12]; x[6] = ROTL32(x[6] ^ x[11], 12);
        x[1] += x[6]; x[12] = ROTL32(x[12] ^ x[1], 8);
        x[11] += x[12]; x[6] = ROTL32(x[6] ^ x[11], 7);
        x[2] += x[7]; x[13] = ROTL32(x[13] ^ x[2], 16);
        x[8] += x[13]; x[7] = ROTL32(x[7] ^ x[8], 12);
        x[2] += x[7]; x[13] = ROTL32(x[13] ^ x[2], 8);
        x[8] += x[13]; x[7] = ROTL32(x[7] ^ x[8], 7);
        x[3] += x[4]; x[14] = ROTL32(x[14] ^ x[3], 16);
        x[9] += x[14]; x[4] = ROTL32(x[4] ^ x[9], 12);
        x[3] += x[4]; x[14] = ROTL32(x[14] ^ x[3], 8);
        x[9] += x[14]; x[4] = ROTL32(x[4] ^ x[9], 7);
    }
    for (int i = 0; i < 16; i++) out[i] = x[i] + in[i];
}

static uint32_t ld32(const unsigned char *p) {
    return (uint32_t) p[0] | ((uint32_t) p[1] << 8) | ((uint32_t) p[2] << 16) | ((uint32_t) p[3] << 24);
}

/* 四路并行：一次算 256 字节密钥流。ChaCha20 每块之间只有计数器不同，
   四条链互相独立，正好把流水线塞满。不足 256 字节的尾巴退回单块。 */
#define QR4(a, b, c, d) \
    for (int k = 0; k < 4; k++) { \
        x[k][a] += x[k][b]; x[k][d] = ROTL32(x[k][d] ^ x[k][a], 16); \
        x[k][c] += x[k][d]; x[k][b] = ROTL32(x[k][b] ^ x[k][c], 12); \
        x[k][a] += x[k][b]; x[k][d] = ROTL32(x[k][d] ^ x[k][a], 8); \
        x[k][c] += x[k][d]; x[k][b] = ROTL32(x[k][b] ^ x[k][c], 7); \
    }

static void chacha_xor(const unsigned char key[32], const unsigned char nonce[12],
                       unsigned char *buf, int len) {
    uint32_t base[16], x[4][16], ks[16];
    unsigned char kb[256];
    base[0] = 0x61707865u; base[1] = 0x3320646eu;
    base[2] = 0x79622d32u; base[3] = 0x6b206574u;
    for (int i = 0; i < 8; i++) base[4 + i] = ld32(key + i * 4);
    base[13] = ld32(nonce); base[14] = ld32(nonce + 4); base[15] = ld32(nonce + 8);

    uint32_t ctr = 0;
    int off = 0;
    while (len - off >= 256) {
        for (int k = 0; k < 4; k++) {
            memcpy(x[k], base, sizeof(base));
            x[k][12] = ctr + (uint32_t) k;
        }
        for (int r = 0; r < 10; r++) {
            QR4(0, 4, 8, 12) QR4(1, 5, 9, 13) QR4(2, 6, 10, 14) QR4(3, 7, 11, 15)
            QR4(0, 5, 10, 15) QR4(1, 6, 11, 12) QR4(2, 7, 8, 13) QR4(3, 4, 9, 14)
        }
        for (int k = 0; k < 4; k++)
            for (int i = 0; i < 16; i++) {
                uint32_t v = x[k][i] + (i == 12 ? ctr + (uint32_t) k : base[i]);
                unsigned char *q = buf + off + k * 64 + i * 4;
                uint32_t w;
                memcpy(&w, q, 4);
                w ^= v;
                memcpy(q, &w, 4);
            }
        off += 256;
        ctr += 4;
    }
    while (off < len) {
        memcpy(ks, base, sizeof(base));
        base[12] = ctr;
        chacha_block(base, ks);
        for (int i = 0; i < 16; i++) {
            kb[i * 4]     = (unsigned char) (ks[i] & 0xff);
            kb[i * 4 + 1] = (unsigned char) ((ks[i] >> 8) & 0xff);
            kb[i * 4 + 2] = (unsigned char) ((ks[i] >> 16) & 0xff);
            kb[i * 4 + 3] = (unsigned char) ((ks[i] >> 24) & 0xff);
        }
        int take = len - off < 64 ? len - off : 64;
        for (int i = 0; i < take; i++) buf[off + i] ^= kb[i];
        off += take;
        ctr++;
    }
}

static uint32_t g_crc_tab[256];
static int g_crc_ready = 0;

static uint32_t crc32_buf(const unsigned char *p, int n) {
    if (!g_crc_ready) {
        for (uint32_t i = 0; i < 256; i++) {
            uint32_t c = i;
            for (int k = 0; k < 8; k++) c = (c & 1) ? (0xEDB88320u ^ (c >> 1)) : (c >> 1);
            g_crc_tab[i] = c;
        }
        g_crc_ready = 1;
    }
    uint32_t c = 0xFFFFFFFFu;
    for (int i = 0; i < n; i++) c = g_crc_tab[(c ^ p[i]) & 0xff] ^ (c >> 8);
    return c ^ 0xFFFFFFFFu;
}

/* 从主密钥和一个盐派生子密钥（ChaCha20 的一轮输出当 KDF 用） */
static void anp_subkey(const unsigned char master[32], const unsigned char salt[8],
                       unsigned char out[32]) {
    uint32_t in[16], o[16];
    in[0] = 0x61707865u; in[1] = 0x3320646eu; in[2] = 0x79622d32u; in[3] = 0x6b206574u;
    for (int i = 0; i < 8; i++) in[4 + i] = ld32(master + i * 4);
    in[12] = ld32(salt); in[13] = ld32(salt + 4);
    in[14] = 0x48434E41u; in[15] = 1u;
    chacha_block(in, o);
    for (int i = 0; i < 8; i++) {
        out[i * 4]     = (unsigned char) (o[i] & 0xff);
        out[i * 4 + 1] = (unsigned char) ((o[i] >> 8) & 0xff);
        out[i * 4 + 2] = (unsigned char) ((o[i] >> 16) & 0xff);
        out[i * 4 + 3] = (unsigned char) ((o[i] >> 24) & 0xff);
    }
}

static uint64_t ld64(const unsigned char *p) {
    return (uint64_t) ld32(p) | ((uint64_t) ld32(p + 4) << 32);
}

/* ANPK 头信息；成功返回头长度，失败返回 0 */
static int anp_head(const unsigned char *blob, int len, ANPHead *h) {
    if (len < 28 || memcmp(blob, "ANPK", 4) != 0) return 0;
    memset(h, 0, sizeof(*h));
    h->ver = blob[4];
    if (h->ver == 1) {
        if (blob[5] != 1) return 0;
        h->plen = ld32(blob + 20);
        h->crc = ld32(blob + 24);
        memcpy(h->nonce, blob + 8, 12);
        h->hdr = 28;
        return 28;
    }
    if (h->ver != 2 || blob[5] != 1) return 0;
    h->crc = ld32(blob + 12);
    h->plen = ld64(blob + 16);
    memcpy(h->salt, blob + 24, 8);
    memcpy(h->nonce, blob + 32, 12);
    h->version = ld32(blob + 8);
    h->lang = (uint16_t) (blob[44] | (blob[45] << 8));
    h->kind = (uint16_t) (blob[46] | (blob[47] << 8));
    h->hdr = 64;
    return 64;
}

/* 解一个 ANPK；返回 malloc 的明文（尾部补 0），长度给 outLen。失败给 NULL。 */
static unsigned char *anp_open(const unsigned char *blob, int len, int *outLen) {
    ANPHead h;
    if (!anp_head(blob, len, &h)) return NULL;
    if (h.plen > (96u << 20) || (uint64_t) (len - h.hdr) < h.plen) return NULL;
    unsigned char *raw = (unsigned char *) malloc((size_t) h.plen + 1);
    if (!raw) return NULL;
    memcpy(raw, blob + h.hdr, (size_t) h.plen);
    unsigned char key[32];
    anp_key(key);
    if (h.ver >= 2) anp_subkey(key, h.salt, key);
    chacha_xor(key, h.nonce, raw, (int) h.plen);
    if (crc32_buf(raw, (int) h.plen) != h.crc) { free(raw); return NULL; }
    raw[h.plen] = 0;
    *outLen = (int) h.plen;
    return raw;
}

/* 只读头，不碰密文 */
static int anp_info(const unsigned char *blob, int len, int *out) {
    ANPHead h;
    if (!anp_head(blob, len, &h)) return 0;
    out[0] = (int) h.ver;
    out[1] = h.version;
    out[2] = h.lang;
    out[3] = h.kind;
    out[4] = (int) (h.plen > 0x7fffffff ? 0x7fffffff : (int) h.plen);
    out[5] = (int) h.crc;
    return 1;
}

/* 传入的可能是 .anp，也可能是没加密的 tsv；统一变成可解析文本 */
static int parse_any(const unsigned char *data, int len) {
    int plen = 0;
    unsigned char *raw = anp_open(data, len, &plen);
    if (raw) {
        int r = parse_tsv((const char *) raw, plen);
        free(raw);
        return r;
    }
    return parse_tsv((const char *) data, len);
}

static void free_words(void) {
    if (g_text) { free(g_text); g_text = NULL; }
    if (g_words) { free(g_words); g_words = NULL; }
    if (g_state) { free(g_state); g_state = NULL; }
    if (g_allow) { free(g_allow); g_allow = NULL; }
    if (g_fam) { free(g_fam); g_fam = NULL; }
    if (g_famsize) { free(g_famsize); g_famsize = NULL; }
    if (g_hash) { free(g_hash); g_hash = NULL; }
    g_famn = 0;
    g_word_count = 0; g_text_len = 0;
}

static int parse_tsv(const char *src, int len) {
    free_words();
    g_text = (char *) malloc((size_t) len + 1);
    if (!g_text) return -1;
    memcpy(g_text, src, (size_t) len);
    g_text[len] = 0;
    g_text_len = len;

    int lines = 0;
    for (int i = 0; i < len; i++) if (g_text[i] == '\n') lines++;
    if (len > 0 && g_text[len - 1] != '\n') lines++;
    if (lines <= 0) return 0;

    g_words = (Word *) calloc((size_t) lines, sizeof(Word));
    if (!g_words) return -1;

    int idx = 0, i = 0;
    while (i < len && idx < lines) {
        int start = i;
        while (i < len && g_text[i] != '\n') i++;
        int end = i;
        if (i < len) i++;
        if (end > start && g_text[end - 1] == '\r') end--;
        if (end == start) continue;

        Word w; memset(&w, 0, sizeof(w));
        int field = 0, fs = start;
        for (int j = start; j <= end; j++) {
            if (j == end || g_text[j] == '\t') {
                if (field < 9) { w.off[field] = fs; w.len[field] = j - fs; }
                field++;
                fs = j + 1;
            }
        }
        if (field < 6) continue;
        g_words[idx++] = w;
    }
    g_word_count = idx;

    g_state = (AState *) calloc((size_t) (idx > 0 ? idx : 1), sizeof(AState));
    if (!g_state) return -1;
    for (int k = 0; k < idx; k++) state_fresh(k);
    build_fams();
    build_hash();
    return idx;
}

/* FNV-1a 64，只看 word 字段，ASCII 小写化。同一个词在词库里换了位置也能认出来。 */
static uint64_t hash_word(const char *p, int n) {
    uint64_t h = 1469598103934665603ULL;
    for (int i = 0; i < n; i++) {
        unsigned char c = (unsigned char) p[i];
        if (c >= 'A' && c <= 'Z') c = (unsigned char) (c + 32);
        h ^= (uint64_t) c;
        h *= 1099511628211ULL;
    }
    return h;
}

static void build_hash(void) {
    if (g_hash) free(g_hash);
    g_hash = (uint64_t *) malloc(sizeof(uint64_t) * (size_t) (g_word_count > 0 ? g_word_count : 1));
    if (!g_hash) return;
    for (int i = 0; i < g_word_count; i++)
        g_hash[i] = hash_word(g_text + g_words[i].off[1], g_words[i].len[1]);
}

static void state_fresh(int i) {
    AState *s = &g_state[i];
    memset(s, 0, sizeof(AState));
    s->S = 0.35f;
    s->D = 5.5f;
}

/* ---------- 基础量 ---------- */
static float mastery_of(const AState *s) {
    float n = s->seen / 12.0f; if (n > 1) n = 1;
    float w0 = 0.34f - 0.10f * n;
    float w1 = 0.30f + 0.08f * n;
    float w2 = 0.19f + 0.02f * n;
    float w3 = 0.17f;
    float m = w0 * s->cap[0] + w1 * s->cap[1] + w2 * s->cap[2] + w3 * s->cap[3];
    return clampf(m, 0, 1);
}

static float target_r(const AState *s) { return 0.90f - 0.26f * mastery_of(s); }

static float interval_days(const AState *s) {
    float S = s->S < 0.08f ? 0.08f : s->S;
    float I = -S * (float) log((double) target_r(s));
    return clampf(I, 0.5f, 365.0f);
}

/* ---------- 结算 ---------- */
static void settle(int i, int channel, float score, int elapsed_ms, int hint, float load, double now) {
    AState *s = &g_state[i];
    score = clampf(score, 0, 1);
    double dt = (now - s->last) / DAY_MS;
    if (dt < 0) dt = 0;
    double R = exp(-dt / (s->S < 0.08f ? 0.08f : s->S));

    double t = clampd((double) elapsed_ms, 0, 20000);
    double effort = score >= 0.85f ? clampd(0.55 + t / 18000.0, 0.55, 1.25) : 0.8;
    if (hint) effort *= 0.55;

    if (score >= 0.85f) {
        s->D = s->D - 0.12f > 2.0f ? s->D - 0.12f : 2.0f;
    } else if (score < 0.5f) {
        s->D = s->D + 0.85f > 10.0f ? 10.0f : s->D + 0.85f;
    }

    if (score >= 0.85f) {
        double gain = 1.0 + 1.55 * (1.0 - R) * effort * (1.0 + (10.0 - s->D) * 0.03);
        s->S = (float) fmin(400.0, s->S * gain + 0.08);
        s->streak += 1;
    } else if (score >= 0.5f) {
        s->S = (float) fmin(400.0, s->S * (1.0 + 0.45 * (1.0 - R)));
        s->streak = 0;
    } else {
        s->S = (float) fmax(0.25, s->S * (0.42 + 0.03 * s->D));
        s->lapses += 1;
        s->streak = 0;
    }

    int ch = channel < 0 ? 0 : (channel > 3 ? 3 : channel);
    float old = s->cap[ch];
    s->cap[ch] = clampf(old + (score - old) * 0.30f, 0, 1);

    s->seen += 1;
    s->last = now;

    float I = interval_days(s);
    if (s->seen == 1 && I < 1.0f) I = 1.0f;
    float ld = clampf(load, 0, 3);
    if (ld > 1.0f) I *= 1.0f + 0.55f * (ld - 1.0f);
    I = clampf(I, 0.5f, 365.0f);
    s->due = now + (double) I * DAY_MS;
}

/* ---------- 组队 ---------- */
typedef struct { int idx; float over; float S; } Cand;

static int cmp_due(const void *a, const void *b) {
    const Cand *x = (const Cand *) a, *y = (const Cand *) b;
    if (x->over > y->over) return -1;
    if (x->over < y->over) return 1;
    if (x->S < y->S) return -1;
    if (x->S > y->S) return 1;
    return x->idx - y->idx;
}

#define NB_MAX 24
#define FAM_MAX 8192

/* 邻域键：首 3 字母 + 词长。比人工标注省事，对 quiet/quite、advice/advise 这类形近词有效 */
static void fam_key(int i, char *key) {
    const char *w = g_text + g_words[i].off[1];
    int len = g_words[i].len[1];
    if (len < 3) { key[0] = 0; return; }
    int p = 0;
    for (int k = 0; k < 3; k++) {
        char c = w[k];
        key[p++] = (c >= 'A' && c <= 'Z') ? (char) (c + 32) : c;
    }
    key[p++] = '_';
    key[p++] = (char) ('0' + (len > 9 ? 9 : len));
    key[p] = 0;
}

static void build_fams(void) {
    if (g_word_count <= 0) return;
    g_fam = (int *) malloc(sizeof(int) * (size_t) g_word_count);
    g_famsize = (int *) calloc(FAM_MAX, sizeof(int));
    char (*keys)[NB_MAX] = (char (*)[NB_MAX]) calloc(FAM_MAX, NB_MAX);
    if (!g_fam || !g_famsize || !keys) { free(keys); return; }
    int n = 0;
    for (int i = 0; i < g_word_count; i++) {
        char key[NB_MAX]; fam_key(i, key);
        if (!key[0]) { g_fam[i] = -1; continue; }
        int found = -1;
        for (int f = 0; f < n; f++) if (strcmp(keys[f], key) == 0) { found = f; break; }
        if (found < 0 && n < FAM_MAX) { strcpy(keys[n], key); found = n++; }
        g_fam[i] = found;
        if (found >= 0) g_famsize[found]++;
    }
    g_famn = n;
    free(keys);
}



static int queue_build(double now, int new_limit, int review_limit, int ratio,
                       int *out, int out_cap, float *load_out) {
    int due_cap = 0, fresh_cap = 0, total_due = 0;
    for (int i = 0; i < g_word_count; i++) {
        if (g_allow && !g_allow[i]) continue;
        AState *s = &g_state[i];
        if (s->seen <= 0) fresh_cap++;
        else if (s->due <= now) due_cap++;
    }
    total_due = due_cap;

    Cand *due = (Cand *) malloc(sizeof(Cand) * (size_t) (due_cap + 1));
    int *fresh = (int *) malloc(sizeof(int) * (size_t) (fresh_cap + 1));
    if (!due || !fresh) { free(due); free(fresh); return 0; }

    int k = 0;
    for (int i = 0; i < g_word_count; i++) {
        if (g_allow && !g_allow[i]) continue;
        AState *s = &g_state[i];
        if (s->seen > 0 && s->due <= now) {
            double I = (s->due - s->last) / DAY_MS;
            if (I < 0.5) I = 0.5;
            due[k].idx = i;
            due[k].over = (float) clampd((now - s->last) / DAY_MS / I, 0, 6);
            due[k].S = s->S;
            k++;
        }
    }
    qsort(due, (size_t) due_cap, sizeof(Cand), cmp_due);

    int due_n = due_cap > review_limit ? review_limit : due_cap;
    int fresh_n = 0;
    for (int i = 0; i < g_word_count && fresh_n < fresh_cap; i++) {
        if (g_allow && !g_allow[i]) continue;
        if (g_state[i].seen <= 0) fresh[fresh_n++] = i;
    }
    if (fresh_n > new_limit) fresh_n = new_limit;

    int *seq = (int *) malloc(sizeof(int) * (size_t) (due_n + fresh_n + 1));
    if (!seq) { free(due); free(fresh); return 0; }
    int sn = 0, di = 0, fi = 0, since_new = 0;
    while (di < due_n || fi < fresh_n) {
        int want_new = since_new >= ratio;
        if (want_new && fi < fresh_n) { seq[sn++] = fresh[fi++]; since_new = 0; }
        else if (di < due_n) { seq[sn++] = due[di++].idx; since_new++; }
        else if (fi < fresh_n) { seq[sn++] = fresh[fi++]; since_new = 0; }
        else break;
    }

    /* 族表在解析时算好，这里只读 */
    if (!g_fam) build_fams();
    const int *famof = g_fam;
    const int *famsize = g_famsize;
    #define IS_SMALL(f) ((f) >= 0 && famsize[f] <= 6)

    for (int i = 1; i < sn; i++) {
        int f = famof[seq[i]];
        if (!IS_SMALL(f) || f != famof[seq[i - 1]]) continue;
        for (int j = i + 1; j < sn; j++) {
            if (famof[seq[j]] != f) { int t = seq[i]; seq[i] = seq[j]; seq[j] = t; break; }
        }
    }

    int *cnt = (int *) calloc(FAM_MAX, sizeof(int));
    int *rest = (int *) malloc(sizeof(int) * (size_t) (sn + 1));
    int *keep = (int *) malloc(sizeof(int) * (size_t) (sn + 1));
    int kn = 0, rn = 0;
    for (int i = 0; i < sn; i++) {
        int f = famof[seq[i]];
        if (IS_SMALL(f)) {
            cnt[f]++;
            if (cnt[f] > 2) { rest[rn++] = seq[i]; continue; }
        }
        keep[kn++] = seq[i];
    }
    int outn = 0;
    for (int i = 0; i < kn && outn < out_cap; i++) out[outn++] = keep[i];
    for (int i = 0; i < rn && outn < out_cap; i++) out[outn++] = rest[i];

    if (load_out) *load_out = (float) total_due / (float) (review_limit > 20 ? review_limit : 20);

    free(keep); free(rest); free(cnt);
    free(seq); free(fresh); free(due);
    return outn;
}


/* ---------- 打包：把一份明文封成 ANPK v2 ---------- */
static void st32(unsigned char *p, uint32_t v) {
    p[0] = (unsigned char) (v & 0xff); p[1] = (unsigned char) ((v >> 8) & 0xff);
    p[2] = (unsigned char) ((v >> 16) & 0xff); p[3] = (unsigned char) ((v >> 24) & 0xff);
}

static void st64(unsigned char *p, uint64_t v) {
    st32(p, (uint32_t) (v & 0xffffffffu));
    st32(p + 4, (uint32_t) ((v >> 32) & 0xffffffffu));
}

/* salt / nonce 不保密，只要每次不同；优先 /dev/urandom，没有就退到 LCG */
static void fill_rand(unsigned char *p, int n) {
    FILE *f = fopen("/dev/urandom", "rb");
    if (f) {
        size_t got = fread(p, 1, (size_t) n, f);
        fclose(f);
        if ((int) got == n) return;
    }
    static uint32_t seed = 0;
    if (!seed) seed = (uint32_t) time(NULL) ^ (uint32_t) (size_t) p;
    for (int i = 0; i < n; i++) {
        seed = seed * 1103515245u + 12345u;
        p[i] = (unsigned char) ((seed >> 16) & 0xff);
    }
}

/* 明文 → ANPK v2 容器（64 字节头 + ChaCha20 密文），返回 malloc 的 blob */
static unsigned char *anp_seal(const unsigned char *raw, int len, int lang, int kind, int version, int *outLen) {
    if (len < 0) return NULL;
    unsigned char *out = (unsigned char *) malloc((size_t) len + 64);
    if (!out) return NULL;
    unsigned char salt[8], nonce[12];
    fill_rand(salt, 8);
    fill_rand(nonce, 12);

    memcpy(out, "ANPK", 4);
    out[4] = 2; out[5] = 1; out[6] = 0; out[7] = 0;
    st32(out + 8, (uint32_t) version);
    st32(out + 12, crc32_buf(raw, len));
    st64(out + 16, (uint64_t) len);
    memcpy(out + 24, salt, 8);
    memcpy(out + 32, nonce, 12);
    out[44] = (unsigned char) (lang & 0xff); out[45] = (unsigned char) ((lang >> 8) & 0xff);
    out[46] = (unsigned char) (kind & 0xff); out[47] = (unsigned char) ((kind >> 8) & 0xff);
    memset(out + 48, 0, 16);

    unsigned char key[32];
    anp_key(key);
    anp_subkey(key, salt, key);
    memcpy(out + 64, raw, (size_t) len);
    chacha_xor(key, nonce, out + 64, len);
    *outLen = len + 64;
    return out;
}

/* ---------- JNI ---------- */
#ifndef ANCHOR_HOST_TEST

static jstring field_str(JNIEnv *env, int idx, int f) {
    if (idx < 0 || idx >= g_word_count || f < 0 || f > 8) return (*env)->NewStringUTF(env, "");
    const char *p = g_text + g_words[idx].off[f];
    int n = g_words[idx].len[f];
    char tmp[600];
    int c = n < 590 ? n : 590;
    /* 只有真的发生截断时才回退到 UTF-8 字符边界（p[c] 是断点后的第一个字节，
       若它是 10xxxxxx 续接字节，说明被劈开，往前退到首字节） */
    if (c < n) {
        while (c > 0 && ((unsigned char) p[c] & 0xC0) == 0x80) c--;
    }
    memcpy(tmp, p, (size_t) c);
    tmp[c] = 0;
    return (*env)->NewStringUTF(env, tmp);
}

JNIEXPORT jint JNICALL
Java_com_maxx_anchor_NativeCore_loadData(JNIEnv *env, jclass cl, jbyteArray data) {
    jsize n = (*env)->GetArrayLength(env, data);
    jbyte *buf = (*env)->GetByteArrayElements(env, data, NULL);
    int r = parse_any((const unsigned char *) buf, (int) n);
    (*env)->ReleaseByteArrayElements(env, data, buf, JNI_ABORT);
    return r < 0 ? -1 : g_word_count;
}

/* ---------- 分段装载：底库 + 若干词包在一趟里拼成一份词表 ---------- */
JNIEXPORT void JNICALL
Java_com_maxx_anchor_NativeCore_beginPack(JNIEnv *env, jclass cl) {
    if (g_acc) { free(g_acc); g_acc = NULL; }
    g_acc_len = 0; g_acc_cap = 0;
}

/* 追加时把第一列换成 tag（词包 id），一行都不落地到 Kotlin 字符串 */
static int append_tagged(const char *src, int len, const char *tag, int taglen) {
    int need = len + (tag ? (len / 16 + 1) * (taglen + 1) : 0) + 8;
    if (g_acc_len + need > g_acc_cap) {
        int cap = g_acc_cap ? g_acc_cap : (1 << 20);
        while (cap < g_acc_len + need) cap <<= 1;
        char *nb = (char *) realloc(g_acc, (size_t) cap);
        if (!nb) return -1;
        g_acc = nb; g_acc_cap = cap;
    }
    int i = 0;
    while (i < len) {
        int st = i;
        while (i < len && src[i] != '\n') i++;
        int en = i;
        if (i < len) i++;
        if (en > st && src[en - 1] == '\r') en--;
        if (en <= st) continue;
        int tab = st;
        while (tab < en && src[tab] != '\t') tab++;
        if (tag) {
            memcpy(g_acc + g_acc_len, tag, (size_t) taglen);
            g_acc_len += taglen;
            if (tab < en) {
                memcpy(g_acc + g_acc_len, src + tab, (size_t) (en - tab));
                g_acc_len += en - tab;
            } else {
                g_acc[g_acc_len++] = '\t';
                g_acc[g_acc_len++] = ' ';
            }
        } else {
            memcpy(g_acc + g_acc_len, src + st, (size_t) (en - st));
            g_acc_len += en - st;
        }
        g_acc[g_acc_len++] = '\n';
    }
    g_acc[g_acc_len] = 0;
    return g_acc_len;
}

JNIEXPORT jint JNICALL
Java_com_maxx_anchor_NativeCore_addPack(JNIEnv *env, jclass cl, jbyteArray blob, jstring tag) {
    if (!blob) return -1;
    jsize n = (*env)->GetArrayLength(env, blob);
    if (n <= 0) return -1;
    jbyte *b = (*env)->GetByteArrayElements(env, blob, NULL);
    if (!b) return -1;
    int plen = 0;
    unsigned char *raw = anp_open((const unsigned char *) b, (int) n, &plen);
    int owned = 1;
    if (!raw) {
        raw = (unsigned char *) malloc((size_t) n + 1);
        if (!raw) { (*env)->ReleaseByteArrayElements(env, blob, b, JNI_ABORT); return -1; }
        memcpy(raw, b, (size_t) n);
        raw[n] = 0;
        plen = (int) n;
    }
    (*env)->ReleaseByteArrayElements(env, blob, b, JNI_ABORT);
    (void) owned;

    const char *tagp = NULL;
    int taglen = 0;
    if (tag) {
        tagp = (*env)->GetStringUTFChars(env, tag, NULL);
        taglen = tagp ? (int) strlen(tagp) : 0;
        if (taglen == 0) tagp = NULL;
    }
    int r = append_tagged((const char *) raw, plen, tagp, taglen);
    if (tagp) (*env)->ReleaseStringUTFChars(env, tag, tagp);
    free(raw);
    return r > 0 ? plen : -1;
}

/* 全部追加完，一次解析。返回词数 */
JNIEXPORT jint JNICALL
Java_com_maxx_anchor_NativeCore_endPack(JNIEnv *env, jclass cl) {
    if (!g_acc || g_acc_len <= 0) return 0;
    int r = parse_tsv(g_acc, g_acc_len);
    free(g_acc); g_acc = NULL; g_acc_len = 0; g_acc_cap = 0;
    return r < 0 ? -1 : g_word_count;
}

/* 读 ANPK 头：{ver, contentVersion, lang, kind, plainLen, crc}；不是 ANPK 返回 null */
JNIEXPORT jintArray JNICALL
Java_com_maxx_anchor_NativeCore_packInfo(JNIEnv *env, jclass cl, jbyteArray blob) {
    if (!blob) return NULL;
    jsize n = (*env)->GetArrayLength(env, blob);
    if (n < 28) return NULL;
    jbyte *b = (*env)->GetByteArrayElements(env, blob, NULL);
    int out[6];
    int ok = anp_info((const unsigned char *) b, (int) n, out);
    (*env)->ReleaseByteArrayElements(env, blob, b, JNI_ABORT);
    if (!ok) return NULL;
    jintArray arr = (*env)->NewIntArray(env, 6);
    (*env)->SetIntArrayRegion(env, arr, 0, 6, (const jint *) out);
    return arr;
}


/* 手机上自己打包：明文 JSON 进来，ANPK 容器出去。
   lang: 1=en 2=ja 3=zh 0=不分；kind: 1=词包；version 由界面填。 */
JNIEXPORT jbyteArray JNICALL
Java_com_maxx_anchor_NativeCore_sealPack(JNIEnv *env, jclass cl, jbyteArray plain, jint lang, jint kind, jint version) {
    if (!plain) return NULL;
    jsize n = (*env)->GetArrayLength(env, plain);
    if (n <= 0 || n > (32 << 20)) return NULL;
    jbyte *buf = (*env)->GetByteArrayElements(env, plain, NULL);
    if (!buf) return NULL;
    int olen = 0;
    unsigned char *blob = anp_seal((const unsigned char *) buf, (int) n, (int) lang, (int) kind, (int) version, &olen);
    (*env)->ReleaseByteArrayElements(env, plain, buf, JNI_ABORT);
    if (!blob) return NULL;
    jbyteArray out = (*env)->NewByteArray(env, olen);
    (*env)->SetByteArrayRegion(env, out, 0, olen, (const jbyte *) blob);
    free(blob);
    return out;
}

/* 给 Kotlin 用的解密入口（语法表走这条）：失败返回 null */
JNIEXPORT jbyteArray JNICALL
Java_com_maxx_anchor_NativeCore_decryptBytes(JNIEnv *env, jclass cl, jbyteArray in) {
    jsize n = (*env)->GetArrayLength(env, in);
    jbyte *buf = (*env)->GetByteArrayElements(env, in, NULL);
    int olen = 0;
    unsigned char *raw = anp_open((const unsigned char *) buf, (int) n, &olen);
    (*env)->ReleaseByteArrayElements(env, in, buf, JNI_ABORT);
    if (!raw) return NULL;
    jbyteArray out = (*env)->NewByteArray(env, olen);
    (*env)->SetByteArrayRegion(env, out, 0, olen, (const jbyte *) raw);
    free(raw);
    return out;
}

JNIEXPORT jint JNICALL
Java_com_maxx_anchor_NativeCore_count(JNIEnv *env, jclass cl) { return g_word_count; }

/* 一次性把 (level, word, meaning) 三列打包给 Kotlin：
   u32 条数，之后每条 [u8 lvLen|lv][u16 wordLen|word][u16 meanLen|mean]。
   5 万词只跨一次 JNI，省掉十几万次往返。 */
JNIEXPORT jbyteArray JNICALL
Java_com_maxx_anchor_NativeCore_indexBlob(JNIEnv *env, jclass cl) {
    int cap = 16 + g_word_count * 96;
    unsigned char *b = (unsigned char *) malloc((size_t) cap);
    if (!b) return (*env)->NewByteArray(env, 0);
    int n = 0;
#define PUT32(v) do { uint32_t _v = (v); memcpy(b + n, &_v, 4); n += 4; } while (0)
#define PUT16(v) do { uint16_t _v = (uint16_t) (v); memcpy(b + n, &_v, 2); n += 2; } while (0)
    PUT32(g_word_count);
    for (int i = 0; i < g_word_count; i++) {
        int lvlen = g_words[i].len[0] > 255 ? 255 : g_words[i].len[0];
        int wl = g_words[i].len[1] > 65535 ? 65535 : g_words[i].len[1];
        int ml = g_words[i].len[4] > 65535 ? 65535 : g_words[i].len[4];
        int need = lvlen + wl + ml + 8;
        if (n + need > cap) {
            while (cap < n + need) cap = cap * 2 + 1024;
            unsigned char *nb = (unsigned char *) realloc(b, (size_t) cap);
            if (!nb) { free(b); return (*env)->NewByteArray(env, 0); }
            b = nb;
        }
        b[n++] = (unsigned char) lvlen;
        memcpy(b + n, g_text + g_words[i].off[0], (size_t) lvlen); n += lvlen;
        PUT16(wl); memcpy(b + n, g_text + g_words[i].off[1], (size_t) wl); n += wl;
        PUT16(ml); memcpy(b + n, g_text + g_words[i].off[4], (size_t) ml); n += ml;
    }
#undef PUT32
#undef PUT16
    jbyteArray arr = (*env)->NewByteArray(env, n);
    (*env)->SetByteArrayRegion(env, arr, 0, n, (const jbyte *) b);
    free(b);
    return arr;
}

/* 传入阶段内允许的索引集合；传空数组等价于取消过滤 */
JNIEXPORT jint JNICALL
Java_com_maxx_anchor_NativeCore_setFilter(JNIEnv *env, jclass cl, jintArray ids) {
    if (g_allow) { free(g_allow); g_allow = NULL; }
    if (g_fam) { free(g_fam); g_fam = NULL; }
    if (g_famsize) { free(g_famsize); g_famsize = NULL; }
    if (g_hash) { free(g_hash); g_hash = NULL; }
    g_famn = 0;
    jsize n = ids ? (*env)->GetArrayLength(env, ids) : 0;
    if (n <= 0 || g_word_count <= 0) return 0;
    jint *arr = (*env)->GetIntArrayElements(env, ids, NULL);
    if (!arr) return -1;
    g_allow = (unsigned char *) calloc((size_t) g_word_count, 1);
    if (!g_allow) { (*env)->ReleaseIntArrayElements(env, ids, arr, JNI_ABORT); return -1; }
    int c = 0;
    for (jsize i = 0; i < n; i++) {
        jint v = arr[i];
        if (v >= 0 && v < g_word_count && !g_allow[v]) { g_allow[v] = 1; c++; }
    }
    (*env)->ReleaseIntArrayElements(env, ids, arr, JNI_ABORT);
    return c;
}

JNIEXPORT jstring JNICALL
Java_com_maxx_anchor_NativeCore_field(JNIEnv *env, jclass cl, jint idx, jint f) {
    return field_str(env, idx, f);
}

JNIEXPORT jfloat JNICALL
Java_com_maxx_anchor_NativeCore_mastery(JNIEnv *env, jclass cl, jint idx) {
    if (idx < 0 || idx >= g_word_count) return 0;
    return mastery_of(&g_state[idx]);
}

JNIEXPORT jint JNICALL
Java_com_maxx_anchor_NativeCore_seen(JNIEnv *env, jclass cl, jint idx) {
    if (idx < 0 || idx >= g_word_count) return 0;
    return g_state[idx].seen;
}

JNIEXPORT jfloat JNICALL
Java_com_maxx_anchor_NativeCore_retention(JNIEnv *env, jclass cl, jint idx, jlong now) {
    if (idx < 0 || idx >= g_word_count) return 0;
    AState *s = &g_state[idx];
    if (s->seen <= 0) return 0;
    double dt = (now - s->last) / DAY_MS;
    if (dt < 0) dt = 0;
    return (jfloat) exp(-dt / (s->S < 0.08f ? 0.08f : s->S));
}

JNIEXPORT jint JNICALL
Java_com_maxx_anchor_NativeCore_pickChannel(JNIEnv *env, jclass cl, jint idx, jint seed) {
    if (idx < 0 || idx >= g_word_count) return 1;
    AState *s = &g_state[idx];
    if (s->seen == 0) return 0;
    int cand[4], n = 0;
    if (s->cap[1] < 0.95f) cand[n++] = 1;
    if (s->cap[2] < 0.95f) cand[n++] = 2;
    if (s->cap[3] < 0.95f) cand[n++] = 3;
    cand[n++] = 0;
    int r = seed % 100;
    int pick = r < 70 ? 0 : (r < 90 ? 1 : 2);
    if (pick >= n) pick = 0;
    return cand[pick];
}

JNIEXPORT void JNICALL
Java_com_maxx_anchor_NativeCore_settle(JNIEnv *env, jclass cl, jint idx, jint ch, jfloat score,
                                       jint elapsed, jint hint, jfloat load, jlong now) {
    if (idx < 0 || idx >= g_word_count) return;
    settle(idx, ch, score, elapsed, hint, load, (double) now);
}

JNIEXPORT jfloat JNICALL
Java_com_maxx_anchor_NativeCore_load(JNIEnv *env, jclass cl, jlong now) {
    int due = 0;
    for (int i = 0; i < g_word_count; i++)
        if (g_state[i].seen > 0 && g_state[i].due <= (double) now) due++;
    return (jfloat) due / 120.0f;
}

/* 返回 int[]{ 队列..., n, load*1000 } */
JNIEXPORT jintArray JNICALL
Java_com_maxx_anchor_NativeCore_buildQueue(JNIEnv *env, jclass cl, jint newLimit, jint reviewLimit,
                                           jint ratio, jlong now) {
    int cap = newLimit + reviewLimit + 8;
    int *buf = (int *) malloc(sizeof(int) * (size_t) cap);
    float load = 0;
    int n = buf ? queue_build((double) now, newLimit, reviewLimit, ratio, buf, cap, &load) : 0;
    jintArray arr = (*env)->NewIntArray(env, n + 2);
    if (n > 0 && buf) (*env)->SetIntArrayRegion(env, arr, 0, n, (jint *) buf);
    jint tail[2];
    tail[0] = n;
    tail[1] = (jint) (load * 1000);
    (*env)->SetIntArrayRegion(env, arr, n, 2, tail);
    if (buf) free(buf);
    return arr;
}

/* 存档 v3：每条按 word 指纹存，词库换了、词包换了、词序变了都不会串 */
#pragma pack(push, 1)
typedef struct {
    uint64_t h;
    float S, D;
    float cap[4];
    double last, due;
    int32_t seen, lapses, streak;
} SRec;
#pragma pack(pop)

JNIEXPORT jbyteArray JNICALL
Java_com_maxx_anchor_NativeCore_exportState(JNIEnv *env, jclass cl) {
    int sz = 16 + g_word_count * (int) sizeof(SRec);
    unsigned char *buf = (unsigned char *) calloc((size_t) sz, 1);
    if (!buf) return (*env)->NewByteArray(env, 0);
    memcpy(buf, "ANC3", 4);
    int32_t ver = 3, cnt = g_word_count;
    memcpy(buf + 4, &ver, 4);
    memcpy(buf + 8, &cnt, 4);
    int32_t crc = 0;
    unsigned char *p = buf + 16;
    for (int i = 0; i < g_word_count; i++) {
        SRec r;
        memset(&r, 0, sizeof(r));
        r.h = g_hash ? g_hash[i] : 0;
        r.S = g_state[i].S; r.D = g_state[i].D;
        memcpy(r.cap, g_state[i].cap, sizeof(r.cap));
        r.last = g_state[i].last; r.due = g_state[i].due;
        r.seen = g_state[i].seen; r.lapses = g_state[i].lapses; r.streak = g_state[i].streak;
        memcpy(p, &r, sizeof(r));
        p += sizeof(r);
        crc = (crc * 31 + (int32_t) (r.h ^ (uint64_t) (r.S * 100))) & 0x7fffffff;
    }
    memcpy(buf + 12, &crc, 4);
    jbyteArray arr = (*env)->NewByteArray(env, sz);
    (*env)->SetByteArrayRegion(env, arr, 0, sz, (const jbyte *) buf);
    free(buf);
    return arr;
}

typedef struct { uint64_t h; int idx; } HIdx;
static int cmp_hidx(const void *a, const void *b) {
    const HIdx *x = (const HIdx *) a, *y = (const HIdx *) b;
    return x->h < y->h ? -1 : (x->h > y->h ? 1 : 0);
}

/* 把一批记录按指纹落到当前词表；返回落上的条数 */
static int apply_records(const SRec *rec, int cnt) {
    if (cnt <= 0 || g_word_count <= 0 || !g_hash) return 0;
    HIdx *idx = (HIdx *) malloc(sizeof(HIdx) * (size_t) g_word_count);
    if (!idx) return 0;
    for (int i = 0; i < g_word_count; i++) { idx[i].h = g_hash[i]; idx[i].idx = i; }
    qsort(idx, (size_t) g_word_count, sizeof(HIdx), cmp_hidx);
    int hit = 0;
    for (int k = 0; k < cnt; k++) {
        if (rec[k].h == 0) continue;
        HIdx key; key.h = rec[k].h; key.idx = -1;
        HIdx *f = (HIdx *) bsearch(&key, idx, (size_t) g_word_count, sizeof(HIdx), cmp_hidx);
        if (!f) continue;
        AState *s = &g_state[f->idx];
        s->S = rec[k].S; s->D = rec[k].D;
        memcpy(s->cap, rec[k].cap, sizeof(s->cap));
        s->last = rec[k].last; s->due = rec[k].due;
        s->seen = rec[k].seen; s->lapses = rec[k].lapses; s->streak = rec[k].streak;
        hit++;
    }
    free(idx);
    return hit;
}

/* 返回：>=0 落上的条数；-2 格式不认识；-3 截断 */
JNIEXPORT jint JNICALL
Java_com_maxx_anchor_NativeCore_importState(JNIEnv *env, jclass cl, jbyteArray data) {
    if (!data) return -2;
    jsize n = (*env)->GetArrayLength(env, data);
    if (n < 16) return -2;
    jbyte *b = (*env)->GetByteArrayElements(env, data, NULL);
    if (!b) return -2;
    int32_t cnt = 0; memcpy(&cnt, b + 8, 4);
    if (memcmp(b, "ANC3", 4) == 0) {
        if (cnt < 0 || n < 16 + cnt * (int) sizeof(SRec)) {
            (*env)->ReleaseByteArrayElements(env, data, b, JNI_ABORT); return -3;
        }
        int hit = apply_records((const SRec *) (b + 16), cnt);
        (*env)->ReleaseByteArrayElements(env, data, b, JNI_ABORT);
        return hit;
    }
    if (memcmp(b, "ANC2", 4) == 0) {
        /* 老存档是按位置存的，词序一变就全错，交给 importLegacyState 用映射表翻译 */
        (*env)->ReleaseByteArrayElements(env, data, b, JNI_ABORT);
        return -4;
    }
    (*env)->ReleaseByteArrayElements(env, data, b, JNI_ABORT);
    return -2;
}

/* ANC2 + 旧词序的指纹表 -> 迁到当前词表。返回迁移条数，失败负值 */
JNIEXPORT jint JNICALL
Java_com_maxx_anchor_NativeCore_importLegacyState(JNIEnv *env, jclass cl, jbyteArray data, jbyteArray map) {
    if (!data || !map) return -2;
    jsize n = (*env)->GetArrayLength(env, data);
    jsize m = (*env)->GetArrayLength(env, map);
    if (n < 16 || m < 8) return -3;
    jbyte *b = (*env)->GetByteArrayElements(env, data, NULL);
    jbyte *mp = (*env)->GetByteArrayElements(env, map, NULL);
    int32_t cnt = 0;
    memcpy(&cnt, b + 8, 4);
    int oldn = (int) (m / 8);
    if (cnt < 0 || cnt > oldn) { (*env)->ReleaseByteArrayElements(env, data, b, JNI_ABORT); (*env)->ReleaseByteArrayElements(env, map, mp, JNI_ABORT); return -3; }
    if (n < 16 + cnt * (int) sizeof(AState)) { (*env)->ReleaseByteArrayElements(env, data, b, JNI_ABORT); (*env)->ReleaseByteArrayElements(env, map, mp, JNI_ABORT); return -3; }
    const unsigned char *mpb = (const unsigned char *) mp;
    SRec *rec = (SRec *) calloc((size_t) cnt, sizeof(SRec));
    if (!rec) { (*env)->ReleaseByteArrayElements(env, data, b, JNI_ABORT); (*env)->ReleaseByteArrayElements(env, map, mp, JNI_ABORT); return -1; }
    const AState *old = (const AState *) (b + 16);
    for (int i = 0; i < cnt; i++) {
        rec[i].h = ld64(mpb + i * 8);
        rec[i].S = old[i].S; rec[i].D = old[i].D;
        memcpy(rec[i].cap, old[i].cap, sizeof(rec[i].cap));
        rec[i].last = old[i].last; rec[i].due = old[i].due;
        rec[i].seen = old[i].seen; rec[i].lapses = old[i].lapses; rec[i].streak = old[i].streak;
    }
    int hit = apply_records(rec, cnt);
    free(rec);
    (*env)->ReleaseByteArrayElements(env, data, b, JNI_ABORT);
    (*env)->ReleaseByteArrayElements(env, map, mp, JNI_ABORT);
    return hit;
}

JNIEXPORT void JNICALL
Java_com_maxx_anchor_NativeCore_resetAll(JNIEnv *env, jclass cl) {
    for (int i = 0; i < g_word_count; i++) state_fresh(i);
}

/* {总数, 已学, 掌握, 今日到期} */
JNIEXPORT jintArray JNICALL
Java_com_maxx_anchor_NativeCore_stats(JNIEnv *env, jclass cl, jint level, jlong now) {
    int total = 0, learned = 0, mastered = 0, due = 0;
    for (int i = 0; i < g_word_count; i++) {
        if (level >= 0) {
            const char *lv = g_text + g_words[i].off[0];
            int c = lv[0];
            int cur = c == 'p' ? 0 : c == 'j' ? 1 : c == 'h' ? 2 : c == 'u' ? 3 : 4;
            if (cur != level) continue;
        }
        total++;
        AState *s = &g_state[i];
        if (s->seen > 0) {
            learned++;
            if (mastery_of(s) >= 0.7f) mastered++;
            if (s->due <= (double) now) due++;
        }
    }
    jintArray arr = (*env)->NewIntArray(env, 4);
    jint v[4] = {total, learned, mastered, due};
    (*env)->SetIntArrayRegion(env, arr, 0, 4, v);
    return arr;
}
#endif /* ANCHOR_HOST_TEST */
