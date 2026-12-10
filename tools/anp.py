#!/usr/bin/env python3
"""ANPK v2 —— ANCHOR 的专用加密容器。

一个文件 = 64 字节头 + ChaCha20 密文。头里带语言、类型、内容版本号，
App 侧（C）只读头就能判断"这个包是不是更新版"，不用先解密。

布局（小端）：
  0   magic    4B  "ANPK"
  4   ver      1B  2
  5   algo     1B  1 = chacha20
  6   flags    2B  0
  8   version  4B  内容版本，远程更新靠它比较
  12  crc      4B  明文 CRC32
  16  plen     8B  明文长度
  24  salt     8B  每文件独立，用来从主密钥派生子密钥
  32  nonce   12B
  44  lang     2B  1=en 2=ja 3=zh 0=其他
  46  kind     2B  0=底库 1=词包 2=语法 3=其他
  48  reserved 16B

v1 的旧容器（28 字节头、单一密钥）仍然能解，方便老词包继续用。
"""
import struct
import sys
import zlib
import hashlib

MAGIC = b"ANPK"
VER = 2
ALGO_CHACHA = 1
HEADER = 64
HEADER_V1 = 28

# 32 字节主密钥（App 里以异或散射形式存在 anchor.c 的 ANP_KEY_OBF）
KEY = bytes.fromhex("6a1f9c04d7b2e5831c40af96d2e75b38049c1dfa63b8e20754c9a1f0b6d3e8a2")

M32 = 0xffffffff


def _rotl(v, n):
    return ((v << n) | (v >> (32 - n))) & M32


def _qr(s, a, b, c, d):
    s[a] = (s[a] + s[b]) & M32; s[d] ^= s[a]; s[d] = _rotl(s[d], 16)
    s[c] = (s[c] + s[d]) & M32; s[b] ^= s[c]; s[b] = _rotl(s[b], 12)
    s[a] = (s[a] + s[b]) & M32; s[d] ^= s[a]; s[d] = _rotl(s[d], 8)
    s[c] = (s[c] + s[d]) & M32; s[b] ^= s[c]; s[b] = _rotl(s[b], 7)


def _block(st):
    w = st[:]
    for _ in range(10):
        _qr(w, 0, 4, 8, 12); _qr(w, 1, 5, 9, 13)
        _qr(w, 2, 6, 10, 14); _qr(w, 3, 7, 11, 15)
        _qr(w, 0, 5, 10, 15); _qr(w, 1, 6, 11, 12)
        _qr(w, 2, 7, 8, 13); _qr(w, 3, 4, 9, 14)
    return [(w[i] + st[i]) & M32 for i in range(16)]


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
        ks = struct.pack("<16I", *_block(st))
        take = min(64, len(data) - off)
        for i in range(take):
            out[off + i] = data[off + i] ^ ks[i]
        off += take
        ctr += 1
    return bytes(out)


def subkey(master: bytes, salt: bytes) -> bytes:
    k = struct.unpack("<8I", master)
    s = struct.unpack("<2I", salt)
    st = [0x61707865, 0x3320646e, 0x79622d32, 0x6b206574,
          k[0], k[1], k[2], k[3], k[4], k[5], k[6], k[7],
          s[0], s[1], 0x48434E41, 1]
    return struct.pack("<8I", *_block(st)[:8])


def pack(raw: bytes, lang: int = 0, kind: int = 0, version: int = 1) -> bytes:
    digest = hashlib.sha256(raw).digest()
    salt = digest[:8]
    nonce = digest[8:20]
    body = chacha20(subkey(KEY, salt), nonce, raw)
    head = MAGIC + bytes([VER, ALGO_CHACHA]) + b"\0\0"
    head += struct.pack("<II", version, zlib.crc32(raw) & M32)
    head += struct.pack("<Q", len(raw))
    head += salt + nonce
    head += struct.pack("<HH", lang, kind)
    head += b"\0" * 16
    assert len(head) == HEADER, len(head)
    return head + body


def unpack(blob: bytes, key=KEY) -> bytes:
    if len(blob) < HEADER_V1 or blob[:4] != MAGIC:
        raise ValueError("不是 ANPK 容器")
    ver = blob[4]
    if blob[5] != ALGO_CHACHA:
        raise ValueError("算法不支持")
    if ver == 1:
        nonce = blob[8:20]
        plen, crc = struct.unpack("<II", blob[20:28])
        raw = chacha20(key, nonce, blob[HEADER_V1:])
    elif ver == 2:
        crc = struct.unpack("<I", blob[12:16])[0]
        plen = struct.unpack("<Q", blob[16:24])[0]
        salt = blob[24:32]
        nonce = blob[32:44]
        raw = chacha20(subkey(key, salt), nonce, blob[HEADER:])
    else:
        raise ValueError("版本不支持: %d" % ver)
    if len(raw) != plen or (zlib.crc32(raw) & M32) != crc:
        raise ValueError("长度或校验失败")
    return raw


def info(blob: bytes) -> dict:
    if len(blob) < HEADER or blob[:4] != MAGIC or blob[4] != 2:
        return {}
    version, crc, _ = struct.unpack("<III", blob[8:20])
    plen = struct.unpack("<Q", blob[16:24])[0]
    lang, kind = struct.unpack("<HH", blob[44:48])
    return {"version": version, "size": plen, "crc": crc, "lang": lang, "kind": kind}


def main():
    if len(sys.argv) < 3:
        print("用法: anp.py pack|unpack|info in [out] [lang] [kind] [version]")
        return 1
    mode, src = sys.argv[1], sys.argv[2]
    if mode == "info":
        print(info(open(src, "rb").read()))
        return 0
    if len(sys.argv) < 4:
        print("需要输出路径")
        return 1
    dst = sys.argv[3]
    data = open(src, "rb").read()
    if mode == "pack":
        lang = int(sys.argv[4]) if len(sys.argv) > 4 else 0
        kind = int(sys.argv[5]) if len(sys.argv) > 5 else 0
        ver = int(sys.argv[6]) if len(sys.argv) > 6 else 1
        out = pack(data, lang, kind, ver)
    else:
        out = unpack(data)
    open(dst, "wb").write(out)
    print("%s %s -> %s  %d B" % (mode, src, dst, len(out)))
    return 0


if __name__ == "__main__":
    sys.exit(main())