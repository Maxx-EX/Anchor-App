#!/usr/bin/env python3
# 把常用词的真人读音预先抓下来，塞进 assets，离线也有真人味（不用 espeak 的电子音）。
# 命名用 sha1(词) 的前 20 位，App 端同一套算法，不用额外索引。
import hashlib
import os
import queue
import sys
import threading
import urllib.parse
import urllib.request

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.environ.get("VOICE_OUT") or os.path.join(ROOT, "app", "src", "main", "assets", "voice")

EN_N = 6200
ZH_N = 3000
JA_N5 = 700
JA_N4 = 770
JA_N3 = 800
JA_N2 = 700


def key(word):
    return hashlib.sha1(word.encode("utf-8")).hexdigest()[:20]


def rows(name):
    path = os.path.join(ROOT, "tools", "plain", name)
    with open(path, encoding="utf-8") as f:
        for line in f:
            line = line.rstrip("\n")
            if not line:
                continue
            yield line.split("\t")


def pick_en():
    out, seen = [], set()
    for stage_ok in ("p", "j", "h"):
        for c in rows("words.tsv"):
            if len(c) < 2 or c[0] != stage_ok:
                continue
            w = c[1].strip()
            if not w or w in seen or " " in w or len(w) > 18:
                continue
            if not all(ch.isalpha() or ch in "-'" for ch in w):
                continue
            seen.add(w)
            out.append(w)
            if len(out) >= EN_N:
                return out
    return out


def pick_zh():
    out, seen = [], set()
    for stage_ok in ("h1", "h2", "h3", "h4", "h5"):
        for c in rows("words_zh.tsv"):
            if len(c) < 2 or c[0] != stage_ok:
                continue
            w = c[1].strip()
            if not w or w in seen or len(w) > 8:
                continue
            seen.add(w)
            out.append(w)
            if len(out) >= ZH_N:
                return out
    return out


def pick_ja():
    out, seen = [], set()
    for c in rows("ja-otaku.tsv"):
        if len(c) < 2:
            continue
        w = c[1].strip()
        if w and w not in seen:
            seen.add(w)
            out.append(w)
    n5 = 0
    for c in rows("words_ja.tsv"):
        if len(c) < 2 or c[0] != "n5":
            continue
        w = c[1].strip()
        if w and w not in seen:
            seen.add(w)
            out.append(w)
            n5 += 1
            if n5 >= JA_N5:
                break
    n4 = 0
    for c in rows("words_ja.tsv"):
        if len(c) < 2 or c[0] != "n4":
            continue
        w = c[1].strip()
        if w and w not in seen:
            seen.add(w)
            out.append(w)
            n4 += 1
            if n4 >= JA_N4:
                break
    n3 = 0
    for c in rows("words_ja.tsv"):
        if len(c) < 2 or c[0] != "n3":
            continue
        w = c[1].strip()
        if w and w not in seen:
            seen.add(w)
            out.append(w)
            n3 += 1
            if n3 >= JA_N3:
                break
    n2 = 0
    for c in rows("words_ja.tsv"):
        if len(c) < 2 or c[0] != "n2":
            continue
        w = c[1].strip()
        if w and w not in seen:
            seen.add(w)
            out.append(w)
            n2 += 1
            if n2 >= JA_N2:
                break
    return out


def url_for(lang, word):
    q = urllib.parse.quote(word, safe="")
    if lang == "ja":
        return "https://dict.youdao.com/dictvoice?le=jap&audio=%s&type=2" % q
    if lang == "zh":
        return "https://dict.youdao.com/dictvoice?le=zh&audio=%s&type=2" % q
    return "https://dict.youdao.com/dictvoice?audio=%s&type=2" % q


def fetch(lang, word):
    dest = os.path.join(OUT, lang, key(word) + ".mp3")
    if os.path.exists(dest) and os.path.getsize(dest) > 600:
        return "skip"
    req = urllib.request.Request(url_for(lang, word),
                                 headers={"User-Agent": "Mozilla/5.0 (Linux; Android 13)"})
    for attempt in range(3):
        try:
            with urllib.request.urlopen(req, timeout=12) as r:
                if r.status != 200:
                    continue
                data = r.read()
            if len(data) < 600:
                continue
            os.makedirs(os.path.dirname(dest), exist_ok=True)
            tmp = dest + ".tmp"
            with open(tmp, "wb") as f:
                f.write(data)
            os.replace(tmp, dest)
            return "ok"
        except Exception:
            continue
    return "fail"


def main():
    only = [a for a in sys.argv[1:] if a]
    jobs = []
    if not only or "en" in only:
        jobs += [("en", w) for w in pick_en()]
    if not only or "zh" in only:
        jobs += [("zh", w) for w in pick_zh()]
    if not only or "ja" in only:
        jobs += [("ja", w) for w in pick_ja()]
    print("jobs", len(jobs))
    q = queue.Queue()
    for j in jobs:
        q.put(j)
    stat = {"ok": 0, "skip": 0, "fail": 0}
    lock = threading.Lock()

    def worker():
        while True:
            try:
                lang, word = q.get_nowait()
            except queue.Empty:
                return
            r = fetch(lang, word)
            with lock:
                stat[r] += 1
                done = sum(stat.values())
                if done % 100 == 0:
                    print(done, stat, flush=True)

    threads = [threading.Thread(target=worker) for _ in range(10)]
    for t in threads:
        t.start()
    for t in threads:
        t.join()
    total = 0
    for lang in ("en", "zh", "ja"):
        d = os.path.join(OUT, lang)
        if os.path.isdir(d):
            size = sum(os.path.getsize(os.path.join(d, f)) for f in os.listdir(d))
            n = len(os.listdir(d))
            total += size
            print(lang, n, "%.1f MB" % (size / 1048576))
    print("all %.1f MB" % (total / 1048576), stat)


if __name__ == "__main__":
    sys.exit(main())