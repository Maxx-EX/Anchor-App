#!/usr/bin/env python3
"""把 tools/plain 下的明文表打成 ANPK v2，并生成远程清单 manifest.json。"""
import os
import sys
import json

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import anp

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
PLAIN = os.path.join(ROOT, "tools", "plain")
ASSETS = os.path.join(ROOT, "app", "src", "main", "assets")
PACKS = os.path.join(ROOT, "packs")

LANG = {"en": 1, "ja": 2, "zh": 3}
BASE_VER = 140

# id, 明文文件, 输出文件, 语言, 显示名, 说明, 版本
PACKS_META = [
    ("phr", "phrasal.tsv", "phrasal.anp", "en", "短语动词", "240 条 · 动词 + 介词的老搭配", 2),
    ("biz", "biz.tsv", "biz.anp", "en", "商务邮件", "60 条 · 开会、报价、催进度、道歉", 2),
    ("root", "root.tsv", "root.anp", "en", "词根词缀", "166 条 · 前缀后缀拆开认词", 2),
    ("confus", "confus.tsv", "confus.anp", "en", "易混词", "150 条 · 差一两个字母的坑", 2),
    ("adv", "adv.tsv", "adv.anp", "en", "长难词", "300 条 · 论文与雅思阅读的高阶词", 2),
    ("otk", "ja-otaku.tsv", "ja-otaku.anp", "ja", "二次元口语", "59 条 · 雑魚、ご主人様、草、エモい", 2),
    ("h3", "zh-hsk3.tsv", "zh-hsk3.anp", "zh", "HSK3", "39 条 · 给外国朋友的中文扩展", 2),
]


def lines_of(path):
    try:
        return sum(1 for l in open(path, encoding="utf-8") if l.strip())
    except FileNotFoundError:
        return 0


def main():
    manifest = {"app": {"versionCode": 5, "versionName": "1.4.0"}, "packs": []}

    for name, lang in (("words", "en"), ("words_ja", "ja"), ("words_zh", "zh")):
        src = os.path.join(PLAIN, name + ".tsv")
        raw = open(src, "rb").read()
        blob = anp.pack(raw, LANG[lang], 0, BASE_VER)
        open(os.path.join(ASSETS, name + ".anp"), "wb").write(blob)
        print("base %-9s %8.2f MB -> %8.2f MB  %d 词" % (
            name, len(raw) / 1048576, len(blob) / 1048576, lines_of(src)))

    raw = open(os.path.join(PLAIN, "grammar.tsv"), "rb").read()
    open(os.path.join(ASSETS, "grammar.anp"), "wb").write(anp.pack(raw, 0, 2, BASE_VER))
    print("grammar %d 条" % lines_of(os.path.join(PLAIN, "grammar.tsv")))

    for pid, plain, out, lang, title, note, ver in PACKS_META:
        src = os.path.join(PLAIN, plain)
        if not os.path.exists(src):
            print("跳过", pid)
            continue
        raw = open(src, "rb").read()
        blob = anp.pack(raw, LANG[lang], 1, ver)
        open(os.path.join(PACKS, out), "wb").write(blob)
        manifest["packs"].append({
            "id": pid, "lang": lang, "name": title, "note": note,
            "file": out, "version": ver, "size": len(blob),
            "crc": anp.info(blob)["crc"], "words": lines_of(src),
        })
        print("pack  %-4s %6.1f KB  v%d  %d 条" % (pid, len(blob) / 1024, ver, lines_of(src)))

    with open(os.path.join(PACKS, "manifest.json"), "w", encoding="utf-8") as fh:
        json.dump(manifest, fh, ensure_ascii=False, indent=2)
    print("manifest 写好：%d 个词包" % len(manifest["packs"]))
    return 0


if __name__ == "__main__":
    sys.exit(main())