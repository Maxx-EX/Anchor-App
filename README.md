# ANCHOR

安卓原生背单词应用。界面 Kotlin，记忆算法、解密、拆包全在 C 里，中间只隔一层 JNI。没有 WebView，没有前端框架，也没引 androidx —— 装上是 14 MB。

![Kotlin](https://img.shields.io/badge/Kotlin-1.9-7F52FF) ![C](https://img.shields.io/badge/C-NDK%2026-A8B9CC) ![minSdk](https://img.shields.io/badge/minSdk-23-3DDC84)

## 词量

| 模式 | 给谁用 | 词数 |
|---|---|---|
| 英语 | 中国人学英语（释义可切中文 / English） | 50000 |
| 日语 | 中国人学日语 | 10640 |
| 中文 | 外国人学中文 | 11470 |

英语五万，按八层排：小学 687 / 初中 1815 / 高中 3439 / 大学 4030 / 考研·留学 7390 / 学术（GRE·GMAT·专八）5566 / 扩展 26862 / 程序员 211。

前 22175 条来自教材与考试词书，带音标、词性、释义、例句、例句中文、搭配；其余 27825 条来自 ECDICT（MIT）按 COCA 词频补进来，带音标、词性、中文释义和英文释义，没有例句。所有条目里 4 万多条有 Webster 1913 的英文释义，可在设置里把释义切成 English。

日语 N5 732 / N4 770 / N3 1887 / N2 3204 / N1 4047，带假名、词性、中文释义、日文例句和例句中文。

中文 HSK1–6 加 HSK7–9，带拼音、词性、英文释义、繁体写法。

## ANPK v2：词库不裸奔

明文表只留在 `tools/plain/`，App 里装的全是容器：

```
0   "ANPK"        4B
4   ver=2         1B
5   algo=1        1B   chacha20
8   version       4B   内容版本号，远程更新比它
12  crc32         4B   明文校验
16  plen          8B
24  salt          8B   每文件独立
32  nonce        12B
44  lang / kind   2B + 2B
48  reserved     16B
64  body         ChaCha20 密文
```

密钥不以明文存在源码里，`anchor.c` 只有一张异或散射过的表；每个文件再用自己的 salt 走一轮 ChaCha20 派生 32 字节子密钥，密文改一个字节就会在 CRC 那步失败。

C 侧一次算 256 字节密钥流（四路并行，四条计数器链互相独立），实测 11 MB 解密 50 ms 上下，约 220 MB/s。解完直接追加进拼装缓冲，一行都不经过 Kotlin 字符串，最后只解析一次。

学习页的「认」通道会双向出题：看词选义（认）和看义选词（写）按 32% 的概率轮换，释义超过 30 字不反过来出。干扰项按长度接近挑、去重、超过 24 字先排除，挑不满再放宽——之前直接全库随机取，才会出现「胃蛋白酶原」这种离谱选项。

索引也不再逐词过 JNI：`indexBlob()` 把 level / word / meaning 三列打成一个 2.3 MB 的字节块，五万词只跨一次边界，Kotlin 侧 `ByteBuffer` 顺着读。

旧版 ANPK v1（28 字节头、单密钥）仍然能解，老词包不用重下。

## 远程更新

`packs/manifest.json` 是清单，每个包带 `version / size / crc / words / fmt / schema`。进「我的 → 拓展词包」会拉一次清单，本地版本从 ANPK 头里读，比远端小就出现「可更新 vN」，更新只覆盖容器文件。

1.5 起词包的**载荷从 TSV 换成 JSON**：解开是一份缩进两格的 JSON，一条词一个对象（`w` 词、`m` 释义、`e` 例句、`ec` 例句中文、`p` 搭配），人能直接读。App 里「拓展词包 → 看一份解出来的包」就能看到真格式，完整的容器头、密钥派生、清单字段写在 [`docs/PACK_FORMAT.md`](docs/PACK_FORMAT.md)。老 TSV 包照旧认，按明文首字符分流。

每个包的明文副本在 `packs/json/<id>.json`，可以直接改、照着做自己的包。

### 手机上直接打包

「我的 → 拓展词包 → 自己做一包」：写阶段名、id、版本，再把词按 `词 | 释义 | 例句 | 例句中文 | 搭配` 一行一条贴进去（竖线和 Tab 都认），点生成就走 `NativeCore.sealPack()`——C 里算 CRC、派生密钥、ChaCha20 加密，出来就是 ANPK v2 容器，和电脑上 `tools/build.py` 打的一模一样，Python 那边也能解开。

生成后可以直接装成本机新阶段，也可以导出到 `Android/data/com.maxx.anchor/files/packs/<id>.anp`，或者复制 JSON 贴进仓库。

### 每日回忆

每次答完一题记一条（词、通道、对错、时间），按语言、按天存在 SharedPreferences 里，跨天自动清零。首页「今日回忆」进去能看到今天碰过多少词、一次答对率、还差哪几个，按最后一次错的时间倒序列出来；点一条就只练那个词，点「只练这 N 个」就把错词设成过滤器重排队列。

| id | 内容 | 条数 |
|---|---|---|
| phr | 短语动词 | 164 |
| biz | 商务邮件 | 60 |
| root | 词根词缀 | 166 |
| confus | 易混词 | 150 |
| adv | 长难词 | 300 |
| otk | 二次元口语 | 59 |
| h3 | HSK3 | 39 |

也可以填任意直链装自己的包，容器或裸 TSV 都认。

## 换版本不丢进度

存档从「按位置」改成「按词」：每条记录带 word 字段的 FNV-1a 64 位指纹，导入时对当前词表二分查找。词库从 15795 涨到 22175、装词包、换包版本，进度都跟着词走，不会错位。

1.2.x 的老存档是 ANC2（纯按位置），首次启动会用 `assets/map_*.anp` 里的旧词序指纹表翻译一遍再写成 ANC3，不会一升级就清零。

## 一道题怎么出

四个通道轮着来：认（四选一）、忆（给首字）、拼（纯默写）、用（例句挖空）。差一两个字母按 0.6 算，用了提示再打对折。

记忆模型在 `anchor.c`：

```
targetR = 0.90 − 0.26 × mastery
I       = −S · ln(targetR)          # 夹在 [0.5, 365] 天
答对    S ← S × (1 + 1.55(1−R)e(1 + 0.03(10−D)))
答错    S ← S × (0.42 + 0.03D)
```

组队时到期词按超期比例排序，新词旧词 3:1 交错，形近词（前三字母 + 词长自动分族）打散，每天的新词配额推到队尾。

## 界面

深色「夜航舱」：深靛底 + 薄荷绿环 + 紫罗兰进度 + 粉点缀，背景是 Canvas 网格和两团辉光。浅色「雾白」白天不刺眼。主题三档，切换即时重建。导航图标、环形进度、进度条都是 Path 和 GradientDrawable 手画的，一张图片都没用。

## 目录

```
app/src/main/
├── cpp/anchor.c            解析、ANPK 解密、结算、组队、ANC3 存档
├── assets/words.anp        英语 50000
├── assets/words_ja.anp     日语 10640
├── assets/words_zh.anp     中文 11470
├── assets/grammar.anp      语法 158 条
├── assets/map_*.anp        1.2.x 存档迁移用的旧词序表
└── java/com/maxx/anchor/
    ├── NativeCore.kt       JNI 门面
    ├── Repo.kt             多语言、阶段、词包、索引、存档迁移
    ├── Remote.kt           HttpURLConnection + 清单解析
    ├── Pal.kt              双主题调色板 + 颜文字 + 偏好
    ├── Ui.kt               卡片/按钮/胶囊/进度条/背景/图标
    ├── MainActivity.kt     路由、底部导航、阶段条
    └── Screen*.kt          首页 / 学习 / 词库 / 语法 / 设置 / 词包
```

`tools/` 是生成侧：`plain/` 放明文表，`anp.py` 打包与解包，`build.py` 一键生成 assets、packs 和清单。

```bash
python3 tools/build.py        # 明文 -> ANPK v2 + manifest.json
JAVA_HOME=/path/to/jdk17 ANDROID_HOME=/path/to/android-sdk ./gradlew assembleRelease
```

## 关于验证

C 内核在 Linux 上用假 JNI 跑过：五万词解析（447 ms，含形近词分族与指纹表）、indexBlob 输出 2261592 B 且逐条自洽、底库拼词包、阶段过滤、ANC3 导出导入往返全命中、ANC2 老存档用映射表迁移后条目与 S 值一致。解密 11 MB 约 50 ms，CRC 全过；ja、zh 两门语言的容器也都单独解过。

界面没在真机或模拟器上跑过（构建机没有 KVM）。逻辑和布局是照着代码写的，视觉只能装上去看。
## 应用内更新（v1.8.0 起）

App 启动会静默读一次 `packs/manifest.json` 的 `app` 段：

```json
"app": {
  "versionCode": 9,
  "versionName": "1.8.0",
  "apk": "https://github.com/Maxx-EX/Anchor-App/releases/download/v1.8.0/Anchor-v1.8.0.apk",
  "notes": "一句话说明这版改了什么"
}
```

- `versionCode` 大于本机的就判定为有新版，`apk` 缺省时按 `releases/download/v{versionName}/Anchor-v{versionName}.apk` 拼。
- 下载走 `cacheDir/update/`，下完直接调系统安装器；APK 由自己的 `ApkProvider`（`content://com.maxx.anchor.apk/…`）喂给安装器，因为整个工程没有 androidx，用不了 FileProvider。
- 首次安装要给「允许安装未知应用」，App 会自己跳设置页。
- 升级是覆盖安装：签名一致，SharedPreferences 与 `files/anchor-*.anc` 都保留，装完接着学。

发新版的顺序：改 `app/build.gradle` 的 versionCode/versionName → 改 `tools/build.py` 里 `manifest["app"]` → `python3 tools/build.py` → `gradle assembleRelease` → 打 tag 传资产 → 最后 push manifest（先传 APK 再改清单，否则老用户会拿到 404）。
