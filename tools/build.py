#!/usr/bin/env python3
"""把 tools/plain 下的明文表打成 ANPK v2，并生成远程清单 manifest.json。

词包（packs/*.anp）的载荷是 **JSON 文本**，解密出来直接人能读，
格式见 docs/PACK_FORMAT.md；同时抄一份明文到 packs/json/ 方便对内容。
底库和语法表仍然用 TSV，图的是 C 侧解析快。
"""
import os
import sys
import json
import hashlib

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import anp

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
PLAIN = os.path.join(ROOT, "tools", "plain")
ASSETS = os.path.join(ROOT, "app", "src", "main", "assets")
PACKS = os.path.join(ROOT, "packs")
PACK_JSON = os.path.join(PACKS, "json")

LANG = {"en": 1, "ja": 2, "zh": 3}
BASE_VER = 150
SCHEMA = 1
UPDATED = "2026-12-10"

# id, 明文文件, 输出文件, 语言, 显示名, 说明, 版本
PACKS_META = [
    ("phr", "phrasal.tsv", "phrasal.anp", "en", "短语动词", "164 条 · 动词 + 介词的老搭配", 3),
    ("biz", "biz.tsv", "biz.anp", "en", "商务邮件", "60 条 · 开会、报价、催进度、道歉", 3),
    ("root", "root.tsv", "root.anp", "en", "词根词缀", "166 条 · 前缀后缀拆开认词", 3),
    ("confus", "confus.tsv", "confus.anp", "en", "易混词", "150 条 · 差一两个字母的坑", 3),
    ("adv", "adv.tsv", "adv.anp", "en", "长难词", "300 条 · 论文与雅思阅读的高阶词", 3),
    ("otk", "ja-otaku.tsv", "ja-otaku.anp", "ja", "二次元口语", "738 条 · 敬称、弹幕、手游、中二、口癖、恋爱", 5),
    ("h3", "zh-hsk3.tsv", "zh-hsk3.anp", "zh", "HSK3", "39 条 · 给外国朋友的中文扩展", 3),
]

# tsv 列序 → JSON 键（x 是内部扩展列，一般不出现）
COLS = ["level", "w", "ph", "pos", "m", "e", "ec", "p", "x"]


def lines_of(path):
    try:
        return sum(1 for l in open(path, encoding="utf-8") if l.strip())
    except FileNotFoundError:
        return 0


def tsv_to_words(path):
    """tsv → [dict]；空列不写进 JSON，省得满屏空字符串。"""
    out = []
    for line in open(path, encoding="utf-8"):
        line = line.rstrip("\n").rstrip("\r")
        if not line.strip():
            continue
        f = line.split("\t")
        f += [""] * (9 - len(f))
        item = {}
        for key, val in zip(COLS, f):
            if key == "level":
                continue
            val = val.strip()
            if val:
                item[key] = val
        if "w" not in item:
            continue
        if "m" not in item:
            item["m"] = ""
        out.append(item)
    return out


def pack_payload(pid, lang, title, note, ver, words):
    payload = {
        "format": "anchor/pack",
        "schema": SCHEMA,
        "id": pid,
        "lang": lang,
        "title": title,
        "note": note,
        "version": ver,
        "updated": UPDATED,
        "count": len(words),
        "words": words,
    }
    return json.dumps(payload, ensure_ascii=False, indent=2) + "\n"


def main():
    os.makedirs(PACK_JSON, exist_ok=True)
    manifest = {
        "app": {
            "versionCode": 13,
            "versionName": "1.9.3",
            "updated": UPDATED,
            "apk": "https://github.com/Maxx-EX/Anchor-App/releases/download/v1.9.3/Anchor-v1.9.3.apk",
            "mirrors": [
                "https://cdn.jsdelivr.net/gh/Maxx-EX/Anchor-App@v1.9.3/release/Anchor-v1.9.3.apk",
                "https://ghfast.top/https://github.com/Maxx-EX/Anchor-App/releases/download/v1.9.3/Anchor-v1.9.3.apk",
                "https://gh-proxy.com/https://github.com/Maxx-EX/Anchor-App/releases/download/v1.9.3/Anchor-v1.9.3.apk",
                "https://ghproxy.net/https://github.com/Maxx-EX/Anchor-App/releases/download/v1.9.3/Anchor-v1.9.3.apk"
            ],
            "notes": "女声朗读更自然、更新走镜像并支持续传、界面细节重做",
        },
        "schema": SCHEMA,
        "packs": [],
    }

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

    sample = None
    for pid, plain, out, lang, title, note, ver in PACKS_META:
        src = os.path.join(PLAIN, plain)
        if not os.path.exists(src):
            print("跳过", pid)
            continue
        words = tsv_to_words(src)
        text = pack_payload(pid, lang, title, note, ver, words)
        raw = text.encode("utf-8")

        # 1) 明文 JSON：给人看，也方便别人照着做自己的包
        open(os.path.join(PACK_JSON, pid + ".json"), "w", encoding="utf-8").write(text)
        # 2) 同一份 payload 进 ANPK 容器，扩展名保持 .anp
        blob = anp.pack(raw, LANG[lang], 1, ver)
        open(os.path.join(PACKS, out), "wb").write(blob)

        manifest["packs"].append({
            "id": pid, "lang": lang, "name": title, "note": note,
            "file": out, "version": ver, "size": len(blob),
            "crc": anp.info(blob)["crc"], "words": len(words),
            "fmt": "json", "schema": SCHEMA,
            "sha256": hashlib.sha256(raw).hexdigest()[:16],
        })
        print("pack  %-4s %6.1f KB  v%d  %d 条  json %d B" % (
            pid, len(blob) / 1024, ver, len(words), len(raw)))
        if sample is None:
            sample = text

    # App 里“看词包长什么样”用的小样：真格式，只留前 4 条
    if sample:
        obj = json.loads(sample)
        obj["words"] = obj["words"][:4]
        obj["count"] = 4
        obj["note"] = "示例：只截了前 4 条，真包是完整词表"
        open(os.path.join(ASSETS, "pack_sample.json"), "w", encoding="utf-8").write(
            json.dumps(obj, ensure_ascii=False, indent=2) + "\n")

    with open(os.path.join(PACKS, "manifest.json"), "w", encoding="utf-8") as fh:
        json.dump(manifest, fh, ensure_ascii=False, indent=2)
    print("manifest 写好：%d 个词包 · app %s" % (
        len(manifest["packs"]), manifest["app"]["versionName"]))
    return 0


if __name__ == "__main__":
    sys.exit(main())