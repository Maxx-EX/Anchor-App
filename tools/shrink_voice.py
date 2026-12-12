#!/usr/bin/env python3
# 把随包真人读音统一压一遍：掐掉头尾静音、响度拉齐（-16 LUFS）、24kHz 单声道 32kbps。
# 体积能砍一半，听感反而更整齐——原来各词音量忽大忽小，像机械音的一大半原因在这。
import os
import subprocess
import sys
from concurrent.futures import ThreadPoolExecutor

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.environ.get("VOICE_DIR") or os.path.join(ROOT, "app", "src", "main", "assets", "voice")

AF = (
    "silenceremove=start_periods=1:start_threshold=-50dB:start_silence=0.06,"
    "areverse,"
    "silenceremove=start_periods=1:start_threshold=-50dB:start_silence=0.06,"
    "areverse,"
    "loudnorm=I=-16:TP=-1.5:LRA=11"
)


def already(path):
    """已经是 24kHz 单声道就别再压一遍，二次编码只会更糊"""
    try:
        out = subprocess.run(
            ["ffprobe", "-v", "error", "-select_streams", "a:0",
             "-show_entries", "stream=sample_rate,channels,bit_rate", "-of", "csv=p=0", path],
            capture_output=True, text=True, timeout=20).stdout.strip()
        parts = out.replace(" ", "").split(",")
        if len(parts) < 3:
            return False
        try:
            rate, ch, br = int(parts[0]), int(parts[1]), int(parts[2])
        except Exception:
            return False
        return rate == 24000 and ch == 1 and br <= 34000
    except Exception:
        return False


def one(path):
    if already(path):
        return (path, 0, 0)
    tmp = path + ".new.mp3"
    cmd = [
        "ffmpeg", "-hide_banner", "-loglevel", "error", "-y", "-i", path,
        "-ac", "1", "-ar", "24000", "-b:a", "32k",
        "-af", AF, "-f", "mp3", tmp,
    ]
    try:
        subprocess.run(cmd, check=True, timeout=60,
                       stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        if os.path.getsize(tmp) < 600:
            os.remove(tmp)
            return (path, 0, 0)
        before = os.path.getsize(path)
        after = os.path.getsize(tmp)
        os.replace(tmp, path)
        return (path, before, after)
    except Exception:
        if os.path.exists(tmp):
            os.remove(tmp)
        return (path, 0, 0)


def main():
    files = []
    for lang in ("en", "zh", "ja"):
        d = os.path.join(OUT, lang)
        if not os.path.isdir(d):
            continue
        for f in sorted(os.listdir(d)):
            if f.endswith(".mp3"):
                files.append(os.path.join(d, f))
    print("files", len(files), flush=True)
    tb = ta = 0
    done = 0
    with ThreadPoolExecutor(max_workers=8) as ex:
        for _, b, a in ex.map(one, files):
            tb += b
            ta += a
            done += 1
            if done % 500 == 0:
                print(done, "%.1f -> %.1f MB" % (tb / 1048576, ta / 1048576), flush=True)
    print("total %d files: %.1f MB -> %.1f MB (%.0f%%)" %
          (len(files), tb / 1048576, ta / 1048576, 100.0 * ta / max(1, tb)))
    return 0


if __name__ == "__main__":
    sys.exit(main())