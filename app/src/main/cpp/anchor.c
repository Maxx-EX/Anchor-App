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

#define DAY_MS 86400000.0

/* ---------- 词条 ---------- */
typedef struct {
    int off[8];      /* 0 level 1 word 2 phon 3 pos 4 meaning 5 ex 6 excn 7 phrase */
    int len[8];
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

static double clampd(double x, double lo, double hi) { return x < lo ? lo : (x > hi ? hi : x); }
static float  clampf(float x, float lo, float hi) { return x < lo ? lo : (x > hi ? hi : x); }

static void state_fresh(int i);
static int parse_tsv(const char *src, int len);
static void fam_key(int i, char *key);
static void build_fams(void);

/* ---------- ANPK 容器 ----------
   28 字节头 + ChaCha20 密文。密钥以异或散射形式存在，源码里看不到原值。 */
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

static void chacha_xor(const unsigned char key[32], const unsigned char nonce[12],
                       unsigned char *buf, int len) {
    uint32_t st[16], ks[16];
    unsigned char kb[64];
    st[0] = 0x61707865u; st[1] = 0x3320646eu; st[2] = 0x79622d32u; st[3] = 0x6b206574u;
    for (int i = 0; i < 8; i++) st[4 + i] = ld32(key + i * 4);
    st[13] = ld32(nonce); st[14] = ld32(nonce + 4); st[15] = ld32(nonce + 8);
    uint32_t ctr = 0;
    int off = 0;
    while (off < len) {
        st[12] = ctr++;
        chacha_block(st, ks);
        for (int i = 0; i < 16; i++) {
            kb[i * 4]     = (unsigned char) (ks[i] & 0xff);
            kb[i * 4 + 1] = (unsigned char) ((ks[i] >> 8) & 0xff);
            kb[i * 4 + 2] = (unsigned char) ((ks[i] >> 16) & 0xff);
            kb[i * 4 + 3] = (unsigned char) ((ks[i] >> 24) & 0xff);
        }
        int take = len - off < 64 ? len - off : 64;
        for (int i = 0; i < take; i++) buf[off + i] ^= kb[i];
        off += take;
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

/* 解一个 ANPK；返回 malloc 的明文（尾部补 0），长度给 outLen。失败给 NULL。 */
static unsigned char *anp_open(const unsigned char *blob, int len, int *outLen) {
    if (len < 28 || memcmp(blob, "ANPK", 4) != 0) return NULL;
    if (blob[4] != 1 || blob[5] != 1) return NULL;
    uint32_t plen = ld32(blob + 20), crc = ld32(blob + 24);
    if (plen > (64u << 20) || (uint32_t) (len - 28) < plen) return NULL;
    unsigned char *raw = (unsigned char *) malloc((size_t) plen + 1);
    if (!raw) return NULL;
    memcpy(raw, blob + 28, plen);
    unsigned char key[32];
    anp_key(key);
    chacha_xor(key, blob + 8, raw, (int) plen);
    if (crc32_buf(raw, (int) plen) != crc) { free(raw); return NULL; }
    raw[plen] = 0;
    *outLen = (int) plen;
    return raw;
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
                if (field < 8) { w.off[field] = fs; w.len[field] = j - fs; }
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
    return idx;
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

/* ---------- JNI ---------- */
#ifndef ANCHOR_HOST_TEST

static jstring field_str(JNIEnv *env, int idx, int f) {
    if (idx < 0 || idx >= g_word_count || f < 0 || f > 7) return (*env)->NewStringUTF(env, "");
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

/* 传入阶段内允许的索引集合；传空数组等价于取消过滤 */
JNIEXPORT jint JNICALL
Java_com_maxx_anchor_NativeCore_setFilter(JNIEnv *env, jclass cl, jintArray ids) {
    if (g_allow) { free(g_allow); g_allow = NULL; }
    if (g_fam) { free(g_fam); g_fam = NULL; }
    if (g_famsize) { free(g_famsize); g_famsize = NULL; }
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

JNIEXPORT jbyteArray JNICALL
Java_com_maxx_anchor_NativeCore_exportState(JNIEnv *env, jclass cl) {
    int body = g_word_count * (int) sizeof(AState);
    int sz = 16 + body;
    unsigned char *buf = (unsigned char *) malloc((size_t) sz);
    if (!buf) return (*env)->NewByteArray(env, 0);
    memcpy(buf, "ANC2", 4);
    int32_t ver = 2, cnt = g_word_count;
    memcpy(buf + 4, &ver, 4);
    memcpy(buf + 8, &cnt, 4);
    int32_t crc = 0;
    for (int i = 0; i < g_word_count; i++) crc = (crc * 31 + (int32_t) (g_state[i].S * 100)) & 0x7fffffff;
    memcpy(buf + 12, &crc, 4);
    memcpy(buf + 16, g_state, (size_t) body);
    jbyteArray arr = (*env)->NewByteArray(env, sz);
    (*env)->SetByteArrayRegion(env, arr, 0, sz, (const jbyte *) buf);
    free(buf);
    return arr;
}

JNIEXPORT jint JNICALL
Java_com_maxx_anchor_NativeCore_importState(JNIEnv *env, jclass cl, jbyteArray data) {
    jsize n = (*env)->GetArrayLength(env, data);
    if (n < 16) return -1;
    jbyte *b = (*env)->GetByteArrayElements(env, data, NULL);
    if (memcmp(b, "ANC2", 4) != 0) { (*env)->ReleaseByteArrayElements(env, data, b, JNI_ABORT); return -2; }
    int32_t cnt = 0; memcpy(&cnt, b + 8, 4);
    /* 词库变大（装了新词包）时旧存档仍然有效：只覆盖前 cnt 条，其余重置 */
    if (cnt < 0 || cnt > g_word_count) { (*env)->ReleaseByteArrayElements(env, data, b, JNI_ABORT); return -3; }
    if (n < 16 + cnt * (int) sizeof(AState)) { (*env)->ReleaseByteArrayElements(env, data, b, JNI_ABORT); return -1; }
    memcpy(g_state, b + 16, (size_t) cnt * sizeof(AState));
    for (int i = cnt; i < g_word_count; i++) state_fresh(i);
    (*env)->ReleaseByteArrayElements(env, data, b, JNI_ABORT);
    return 0;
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
