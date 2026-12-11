#ifndef ANCHOR_MASTER_H
#define ANCHOR_MASTER_H

/* 就地修饰一段 16 位单声道 PCM：压停顿、去直流、低通、统一响度、淡入淡出 */
void master_pcm(short *pcm, int *len, int rate);

#endif
