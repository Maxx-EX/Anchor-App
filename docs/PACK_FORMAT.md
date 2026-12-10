# 词包格式（ANPK v2 + JSON 载荷）

这份文档写的是 **ANCHOR 1.5 起** 词包的完整格式：外壳长什么样、密钥怎么派生、
解开之后的 JSON 有哪些字段、远程清单怎么写、App 怎么判断要不要更新。

一句话：**一个词包 = 64 字节头 + ChaCha20 密文，密文解开是一份人能直接读的 JSON。**

---

## 1. 外层：ANPK v2 容器

固定 64 字节头，全部小端。头是明文的，只放"怎么解"和"要不要更新"，不放词。

| 偏移 | 宽度 | 字段 | 说明 |
| --- | --- | --- | --- |
| 0 | 4 | magic | 固定 `ANPK`（41 50 4E 4B） |
| 4 | 1 | ver | 容器版本，2 = 当前；1 是 1.2 时代的老容器（28 字节头），仍能解 |
| 5 | 1 | algo | 1 = ChaCha20 |
| 6 | 2 | flags | 保留，0 |
| 8 | 4 | version | **内容版本号**，远程更新就比这个数 |
| 12 | 4 | crc | 明文的 CRC32，解完先校验再解析 |
| 16 | 8 | plen | 明文长度（字节） |
| 24 | 8 | salt | 由明文 SHA-256 的前 8 字节派生，用来算子密钥 |
| 32 | 12 | nonce | 明文 SHA-256 的第 8–20 字节 |
| 44 | 2 | lang | 1 = en，2 = ja，3 = zh，0 = 不分语言 |
| 46 | 2 | kind | 0 = 底库，1 = 词包，2 = 语法，3 = 其他 |
| 48 | 16 | reserved | 保留，0 |

密文从 64 字节处开始，长度正好 `plen`，不多不少。

### 密钥

App 里只有一把 32 字节主密钥，以异或散射的形式存在 `anchor.c` 的 `ANP_KEY_OBF`，
不是明文常量。每个文件再用自己的 salt 派生一把子密钥：

```
sub = ChaCha20(key = master, nonce = salt(8B) || "ANCH" || 00 00 00 01, 64 字节)[0..31]
```

也就是拿主密钥加密一段固定串，取前 32 字节当子密钥。salt 和 nonce 都从明文摘要派生，
所以同样内容打出来是同样字节（可复现、方便比对 CRC），改一个字就整包不同。

解密在 C 里做，四路并行（4 条独立的计数器链，每轮出 256 字节），
实测 11 MB 约 50 ms，约 220 MB/s。解完当场算 CRC32，对不上直接丢包，不解析。

---

## 2. 载荷：JSON（1.5 起）

解开之后的明文是一份 UTF-8 JSON，缩进 2 格，就是给人看的。字段：

| 键 | 类型 | 必填 | 含义 |
| --- | --- | --- | --- |
| `format` | string | 是 | 固定 `anchor/pack`，用来认领 |
| `schema` | int | 是 | 载荷结构版本，当前 `1` |
| `id` | string | 是 | 包 id，装进 App 后就是"阶段"的 id，例如 `phr` |
| `lang` | string | 是 | `en` / `ja` / `zh` |
| `title` | string | 否 | 卡片上显示的名字 |
| `note` | string | 否 | 一句说明 |
| `version` | int | 是 | 内容版本，和容器头里的 version 一致 |
| `updated` | string | 否 | `YYYY-MM-DD` |
| `count` | int | 否 | 条数，用于快速校验 |
| `words` | array | 是 | 词条数组，见下 |

每个词条是一个对象，**空的键直接不写**，省得满屏 `""`：

| 键 | 对应列 | 含义 |
| --- | --- | --- |
| `w` | word | 词 / 短语，必填 |
| `ph` | phon | 音标 |
| `pos` | pos | 词性 |
| `m` | mean | 释义（中文；学英语的外国人可在设置里切成英文释义，那是底库的 `x` 列） |
| `e` | ex | 例句 |
| `ec` | excn | 例句中文 |
| `p` | phrase | 搭配 / 用法 |
| `x` | extra | 内部扩展列，一般不用 |

真包长这样（截了前两条）：

```json
{
  "format": "anchor/pack",
  "schema": 1,
  "id": "phr",
  "lang": "en",
  "title": "短语动词",
  "note": "164 条 · 动词 + 介词的老搭配",
  "version": 3,
  "updated": "2026-12-10",
  "count": 164,
  "words": [
    {
      "w": "account for",
      "m": "解释；占（比例）",
      "e": "Women account for half the staff.",
      "ec": "女性占了员工的一半。"
    },
    {
      "w": "act up",
      "m": "出毛病；耍脾气",
      "e": "My laptop keeps acting up.",
      "ec": "我笔记本老出毛病。"
    }
  ]
}
```

App 侧的处理：`PackJson.toTsv()` 把 JSON 摊回老的 9 列 TSV，交给 C 的 `parse_tsv`，
所以词条还是走同一条解析路径，速度不变、学习进度也跟着同一个指纹走。
一个格子里如果有制表符或换行，会被替换成空格，免得把行拆歪。

### 老格式：TSV 载荷（仍然认）

1.2–1.4 的包解开是纯文本 TSV，一行一条，9 列，用 `\t` 分隔、`\n` 换行：

```
level  word  phon  pos  mean  ex  excn  phrase  extra
```

App 的做法是看明文第一个非空白字符：`{` 走 JSON，否则按 TSV 原样交给 C。
所以老包不用重打，新包也不影响老版本读不到——老版本会在校验后按 TSV 解析失败，
表现为"这个包装不上"，不会崩。

---

## 3. 远程清单 `packs/manifest.json`

清单本身不加密，谁都能看，方便做镜像。

```json
{
  "app": { "versionCode": 6, "versionName": "1.5.0", "updated": "2026-12-10" },
  "schema": 1,
  "packs": [
    {
      "id": "phr", "lang": "en", "name": "短语动词",
      "note": "164 条 · 动词 + 介词的老搭配",
      "file": "phrasal.anp", "version": 3, "size": 23310,
      "crc": 4084578174, "words": 164,
      "fmt": "json", "schema": 1, "sha256": "9c1f2a…"
    }
  ]
}
```

字段含义：

- `app.versionCode` / `app.versionName`：配套的 App 版本，App 只显示，不强制。
- `packs[].file`：相对清单所在目录的文件名。
- `packs[].version`：和容器头里的 version 比对，大于本地就是"可更新"。
- `packs[].size` / `crc` / `sha256`：下载后校验，`sha256` 是**明文 JSON** 的摘要前 16 位。
- `packs[].fmt`：`json` 或 `tsv`，决定解析分支（App 其实也会自己嗅，字段只是明示）。

清单地址（App 内置）：

```
https://raw.githubusercontent.com/Maxx-EX/Anchor-App/main/packs/manifest.json
```

---

## 4. 更新流程

1. 进「我的 → 拓展词包」，右上角「检查更新」拉清单。
2. 每个包拿远程 `version` 和本地已装版本（从容器头读的）比。
3. 远程大 → 显示「可更新 vN」；点下去下载 `.anp`。
4. 下载完先 `packInfo()` 读头（版本 / 语言 / 类型 / 明文长度 / CRC），再走 C 解密 + CRC 校验，
   再 `PackJson.toTsv()`，任何一步失败就整包丢弃，不写文件。
5. 文件落到 `files/packs/<lang>/<id>.anp`，立刻重建索引，并自动切到新阶段。
6. 删包只删文件，不动进度；进度是按**词指纹**（FNV-1a 64 小写词形）存的，换包、换词序都对得上。

跨版本：存档是 ANC3，按指纹命中；1.2 的 ANC2 老存档靠 `assets/map_*.anp` 里的旧词序迁移，
迁移后条目数和 S 值一一对上（这条在 C 侧跑过 22415 条全命中的回归）。

---

## 5. 当前仓库里的包

| id | 语言 | 名字 | 条数 | 版本 | 文件 |
| --- | --- | --- | --- | --- | --- |
| `phr` | en | 短语动词 | 164 | 3 | `phrasal.anp` |
| `biz` | en | 商务邮件 | 60 | 3 | `biz.anp` |
| `root` | en | 词根词缀 | 166 | 3 | `root.anp` |
| `confus` | en | 易混词 | 150 | 3 | `confus.anp` |
| `adv` | en | 长难词 | 300 | 3 | `adv.anp` |
| `otk` | ja | 二次元口语 | 59 | 3 | `ja-otaku.anp` |
| `h3` | zh | HSK3 | 39 | 3 | `zh-hsk3.anp` |

每个包的**明文 JSON** 都放在 `packs/json/<id>.json`，可以直接打开对照，
也可以当作模板改。App 内「拓展词包 → 看一份解出来的包」看的是
`assets/pack_sample.json`（同一个格式，只截 4 条）。

---

## 6. 自己做一包

```python
import sys, json
sys.path.insert(0, "tools")
import anp

words = [
    {"w": "pull off", "m": "办成", "e": "They pulled it off.", "ec": "他们真办成了。"},
]
payload = {
    "format": "anchor/pack", "schema": 1, "id": "mine", "lang": "en",
    "title": "我的词", "note": "自己攒的", "version": 1,
    "updated": "2026-12-10", "count": len(words), "words": words,
}
raw = json.dumps(payload, ensure_ascii=False, indent=2).encode("utf-8")
blob = anp.pack(raw, lang=1, kind=1, version=1)   # 1=en 2=ja 3=zh
open("mine.anp", "wb").write(blob)
```

把这个 `.anp` 丢到任意 https 直链，在 App 的「自定义地址」里填上去就能装；
或者放进 `packs/` 并在 `manifest.json` 里登记，别人也能远程更新到。

打包器是 `tools/anp.py`，一键重打全部资源和清单是 `tools/build.py`。

不想开电脑也行：App 里「我的 → 拓展词包 → 自己做一包」是同一个格式，界面是 Kotlin，
加密走 `NativeCore.sealPack()`（C 里算 CRC32、随机 salt/nonce、派生子密钥、ChaCha20），
出来的字节和上面这段 Python 完全互通，导出的 `.anp` 也能被 `anp.unpack()` 解开。