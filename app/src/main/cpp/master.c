// 离线合成出来的东西天生发毛：高频沙沙、词间停顿拖得老长、开头结尾还有爆音。
// 这一层只做“修音”，不改音色：掐掉多余静音、压掉高频毛刺、统一响度、加淡入淡出。
#include "master.h"

#include <math.h>
#include <stdlib.h>
#include <string.h>

#define KEEP_HEAD_FRAMES 5  /* 停顿只留 50ms，听着不闷 */

/** 把词与词之间的长停顿压短，句子立刻紧凑，不会有“念一句停一下”的重复感 */
static void squeeze(short *p, int *len, int rate) {
    int frame = rate / 100;
    if (frame < 16) frame = 16;
    int frames = *len / frame;
    if (frames < 8) return;

    /* 先量一遍每格的响度，阈值跟着这段音频自己的峰值走 —— 日语那种轻声过场也能认出来 */
    double *rms = (double *) malloc((size_t) frames * sizeof(double));
    if (!rms) return;
    double top = 0;
    for (int f = 0; f < frames; f++) {
        const short *src = p + (size_t) f * frame;
        double acc = 0;
        for (int i = 0; i < frame; i++) acc += (double) src[i] * src[i];
        rms[f] = sqrt(acc / frame);
        if (rms[f] > top) top = rms[f];
    }
    double thr = top * 0.045;
    if (thr < 90) thr = 90;

    int w = 0, silent_run = 0;
    for (int f = 0; f < frames; f++) {
        int silent = rms[f] < thr;
        if (silent) {
            silent_run++;
            /* 开头留 30ms，中间和结尾的停顿只留 50ms */
            int keep = (f < 8) ? 3 : KEEP_HEAD_FRAMES;
            if (silent_run > keep) continue;
        } else {
            silent_run = 0;
        }
        if (w != f) memmove(p + (size_t) w * frame, p + (size_t) f * frame, (size_t) frame * sizeof(short));
        w++;
    }
    int rest = *len - frames * frame;
    if (rest > 0) {
        memmove(p + (size_t) w * frame, p + (size_t) frames * frame, (size_t) rest * sizeof(short));
    }
    *len = w * frame + rest;
    free(rms);
}

/** 去掉直流偏置，不然喇叭会“嗡” */
static void kill_dc(short *p, int len) {
    if (len <= 0) return;
    double sum = 0;
    for (int i = 0; i < len; i++) sum += p[i];
    int mean = (int) (sum / len);
    if (mean == 0) return;
    for (int i = 0; i < len; i++) {
        int v = p[i] - mean;
        p[i] = (short) (v > 32767 ? 32767 : (v < -32768 ? -32768 : v));
    }
}

/** 两级二阶低通（Butterworth，Q=0.707）串起来，-24dB/oct，专治 espeak 的沙沙声 */
static void lowpass(short *p, int len, int rate) {
    double fc = 5400.0;
    double nyq = rate * 0.5;
    if (fc > nyq * 0.85) fc = nyq * 0.85;
    double w0 = 2.0 * 3.14159265358979323846 * fc / rate;
    double cw = cos(w0);
    double alpha = sin(w0) / (2.0 * 0.70710678);
    double b0 = (1.0 - cw) * 0.5, b1 = 1.0 - cw, b2 = b0;
    double a0 = 1.0 + alpha, a1 = -2.0 * cw, a2 = 1.0 - alpha;
    b0 /= a0; b1 /= a0; b2 /= a0; a1 /= a0; a2 /= a0;

    for (int pass = 0; pass < 2; pass++) {
        double x1 = 0, x2 = 0, y1 = 0, y2 = 0;
        for (int i = 0; i < len; i++) {
            double x = p[i];
            double y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2;
            x2 = x1; x1 = x;
            y2 = y1; y1 = y;
            int v = (int) lrint(y);
            p[i] = (short) (v > 32767 ? 32767 : (v < -32768 ? -32768 : v));
        }
    }
}

/** 响度统一到 -3dB 附近，首尾加淡入淡出，避免“啪”的一声 */
static void level(short *p, int len, int rate) {
    int peak = 0;
    for (int i = 0; i < len; i++) {
        int v = p[i] < 0 ? -p[i] : p[i];
        if (v > peak) peak = v;
    }
    if (peak < 64) return;
    double target = 32767.0 * 0.86;
    double g = target / peak;
    if (g > 6.0) g = 6.0;
    if (g < 0.2) g = 0.2;
    if (g < 0.98 || g > 1.02) {
        for (int i = 0; i < len; i++) {
            int v = (int) lrint(p[i] * g);
            p[i] = (short) (v > 32767 ? 32767 : (v < -32768 ? -32768 : v));
        }
    }
    int fin = rate / 160;  /* ~6ms */
    int fout = rate / 80;  /* ~12ms */
    if (fin > len / 2) fin = len / 2;
    if (fout > len / 2) fout = len / 2;
    for (int i = 0; i < fin; i++) p[i] = (short) (p[i] * (double) i / fin);
    for (int i = 0; i < fout; i++) {
        int k = len - 1 - i;
        if (k < 0) break;
        p[k] = (short) (p[k] * (double) i / fout);
    }
}

void master_pcm(short *p, int *len, int rate) {
    if (!p || !len || *len < 64 || rate <= 0) return;
    squeeze(p, len, rate);
    if (*len < 64) return;
    kill_dc(p, *len);
    lowpass(p, *len, rate);
    level(p, *len, rate);
}