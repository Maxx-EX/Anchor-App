#!/usr/bin/env python3
"""ANPK —— ANCHOR 专用加密容器。ChaCha20 流加密 + CRC32 校验。

布局（小端）：
  0   magic   4B  "ANPK"
  4   ver     1B  1
  5   algo    1B  1 = chacha20
  6   flags   2B  0
  8   nonce  12B  每个文件独立随机
  20  plen    4B  明文长度
  24  crc     4B  明文 CRC32
  28  body    plen 字节密文
"""
import struct, sys, zlib, os, hashlib

MAGIC = b"ANPK"
VER = 1
ALGO_CHACHA = 1
HEADER = 28

# 32 字节主密钥（App 里以异或混淆形式存在 anchor.c）
KEY = bytes.fromhex("6a1f9c04d7b2e5831c40af96d2e75b38049c1dfa63b8e20754c9a1f0b6d3e8a2")

M32 = 0xffffffff

def _rotl(v, n):
    return ((v << n) | (v >> (32 - n))) & M32

def _qr(s, a, b, c, d):
    s[a] = (s[a] + s[b]) & M32; s[d] ^= s[a]; s[d] = _rotl(s[d], 16)
    s[c] = (s[c] + s[d]) & M32; s[b] ^= s[c]; s[b] = _rotl(s[b], 12)
    s[a] = (s[a] + s[b]) & M32; s[d] ^= s[a]; s[d] = _rotl(s[d], 8)
    s[c] = (s[c] + s[d]) & M32; s[b] ^= s[c]; s[b] = _rotl(s[b], 7)

def chacha20(key: bytes, nonce: bytes, data: bytes) -> bytes:
    assert len(key) == 32 and len(nonce) == 12
    k = struct.unpack("<8I", key)
    n = struct.unpack("<3I", nonce)
    out = bytearray(len(data))
    ctr = 0
    off = 0
    while off < len(data):
        st = [0x61707865, 0x3320646e, 0x79622d32, 0x6b206574,
              k[0], k[1], k[2], k[3], k[4], k[5], k[6], k[7],
              ctr & M32, n[0], n[1], n[2]]
        w = st[:]
        for _ in range(10):
            _qr(w, 0, 4, 8, 12); _qr(w, 1, 5, 9, 13)
            _qr(w, 2, 6, 10, 14); _qr(w, 3, 7, 11, 15)
            _qr(w, 0, 5, 10, 15); _qr(w, 1, 6, 11, 12)
            _qr(w, 2, 7, 8, 13); _qr(w, 3, 4, 9, 14)
        ks = struct.pack("<16I", *[(w[i] + st[i]) & M32 for i in range(16)])
        take = min(64, len(data) - off)
        for i in range(take):
            out[off + i] = data[off + i] ^ ks[i]
        off += take
        ctr += 1
    return bytes(out)

def pack(raw: bytes, key=KEY) -> bytes:
    nonce = os.urandom(12)
    body = chacha20(key, nonce, raw)
    return MAGIC + bytes([VER, ALGO_CHACHA]) + b"\0\0" + nonce + \
        struct.pack("<II", len(raw), zlib.crc32(raw) & M32) + body

def unpack(blob: bytes, key=KEY) -> bytes:
    if len(blob) < HEADER or blob[:4] != MAGIC:
        raise ValueError("不是 ANPK 容器")
    ver, algo = blob[4], blob[5]
    if ver != 1 or algo != ALGO_CHACHA:
        raise ValueError("版本或算法不支持: %d/%d" % (ver, algo))
    nonce = blob[8:20]
    plen, crc = struct.unpack("<II", blob[20:28])
    raw = chacha20(key, nonce, blob[HEADER:])
    if len(raw) != plen or (zlib.crc32(raw) & M32) != crc:
        raise ValueError("长度或校验失败")
    return raw

def main():
    if len(sys.argv) < 4:
        print("用法: anp.py pack|unpack in out"); return 1
    mode, src, dst = sys.argv[1], sys.argv[2], sys.argv[3]
    data = open(src, "rb").read()
    out = pack(data) if mode == "pack" else unpack(data)
    open(dst, "wb").write(out)
    print("%s %s -> %s  %d B" % (mode, src, dst, len(out)))
    return 0

if __name__ == "__main__":
    sys.exit(main())
