#!/usr/bin/env python3
# 给英语词库补音标：用 espeak 的 IPA 输出，缺的才补，已有的不动。
# 生僻 IPA 字符（ᵻ ɹ ɡ 等）换成常见写法，免得手机上显示成方块。
import subprocess
import sys

SRC = "tools/plain/words.tsv"
IPA_BIN = "/tmp/ipa"

SWAP = {
    "ᵻ": "ɪ", "ɨ": "ɪ", "ɹ": "r", "ɡ": "g", "ɐ": "ə", "ɾ": "t",
    "ʔ": "", "ʲ": "j", "ˑ": "", "‿": "", "̯": "", "̃": "",
}


def clean(s):
    for k, v in SWAP.items():
        s = s.replace(k, v)
    return s.strip()


def main():
    lines = open(SRC, encoding="utf-8").read().split("\n")
    need = []
    for i, l in enumerate(lines):
        f = l.split("\t")
        if len(f) >= 3 and f[1].strip() and not f[2].strip():
            need.append((i, f[1].strip()))
    print("缺音标", len(need))
    if not need:
        return
    out = subprocess.run([IPA_BIN], input="\n".join(w for _, w in need),
                         capture_output=True, text=True).stdout.split("\n")
    got = {}
    for line in out:
        if "\t" not in line:
            continue
        w, ipa = line.split("\t", 1)
        if ipa.strip():
            got[w.strip()] = clean(ipa)
    filled = 0
    for i, w in need:
        ipa = got.get(w)
        if not ipa:
            continue
        f = lines[i].split("\t")
        f[2] = ipa
        lines[i] = "\t".join(f)
        filled += 1
    open(SRC, "w", encoding="utf-8").write("\n".join(lines))
    print("补上", filled, "条")


if __name__ == "__main__":
    sys.exit(main())