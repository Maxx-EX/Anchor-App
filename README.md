# ANCHOR

安卓原生背单词应用。界面是 Kotlin，记忆算法是 C，中间只隔一层 JNI。没有 WebView，没有前端框架，也没引 androidx —— 装上是 2 MB。

![Kotlin](https://img.shields.io/badge/Kotlin-1.9-7F52FF) ![C](https://img.shields.io/badge/C-NDK%2026-A8B9CC) ![minSdk](https://img.shields.io/badge/minSdk-23-3DDC84)

## 三种语言模式

| 模式 | 给谁用 | 底库 |
|---|---|---|
| 英语 English | 中国人学英语 | 15795 词 |
| 日语 日本語 | 中国人学日语 | 354 词（N5→N3） |
| 中文 | 外国人学中文 | 172 词（HSK1→2） |

每种语言的进度各存各的，切过去不会串。数据都在 `assets/`：`words.tsv`、`words_ja.tsv`、`words_zh.tsv`。

## 英语词库按阶段分

| 阶段 | 内容 | 词数 |
|---|---|---|
| 小学 | PEP 3–6 | 695 |
| 初中 | PEP 7–9 | 1732 |
| 高中 | PEP 必修 + 选修 | 2717 |
| 大学 | CET4 / CET6 | 3114 |
| 考研·留学 | 考研 / 雅思 / 托福 / SAT | 7326 |
| 程序员 | 工程语境，技术义单独成条 | 211 |

每个词带音标、词性、释义、英文例句、例句中文、常见搭配。程序员层允许和通用层同词并存，`process` 既考"过程"也考"进程"。

阶段是能切的：今日、学习、词库三页顶部都有一条胶囊，点一下换阶段，队列按新阶段重建。

## 远程词包

`packs/` 里是能直接下载的拓展包，装完会多一个阶段：

- `phrasal.tsv` 短语动词 240
- `biz.tsv` 商务与邮件 60
- `ja-otaku.tsv` 二次元口语 59
- `zh-hsk3.tsv` 中文 HSK3 39

App 里「我的 → 拓展词包」按当前语言列出对应的包，点下载从 `raw.githubusercontent.com` 拉，写进应用私有目录后立刻重建索引。也可以填任意 .tsv 直链，只要八列、第一列是层级，装进来会被自动改写成包名。

## 语法

158 条，跟着语言走：

| 语言 | 条数 | 覆盖 |
|---|---|---|
| 英语 | 102 | 时态体系、被动、三大从句、非谓语全家（to do / doing / done / having done）、虚拟、倒装、强调、省略、平行、学术写作 |
| 日语 | 35 | は/が、を/に/で、て形、可能形、受身、使役、条件四型、敬语、授受、形式名词 |
| 中文 | 21 | 是/有、的得地、了过著、把/被/比、量词、补语四类、连动兼语存现 |

## 一道题怎么出

四个通道轮着来：认（四选一）、忆（给首字）、拼（纯默写）、用（例句挖空）。判分不是非黑即白——差一两个字母按 0.6 分，用了提示再打对折。

记忆模型在 `anchor.c`：

```
targetR = 0.90 − 0.26 × mastery
I       = −S · ln(targetR)          # 间隔，夹在 [0.5, 365] 天
答对    S ← S × (1 + 1.55(1−R)e(1 + 0.03(10−D)))
答错    S ← S × (0.42 + 0.03D)
```

组队时到期词按超期比例排序，新词旧词 3:1 交错，形近词（前三字母 + 词长自动分族）打散，每天的新词配额推到队尾。4 通道的 cap 分开记账，mastery 按答题次数动态调权重。

## 界面

深色叫夜航舱：深靛底 + 薄荷绿环 + 紫罗兰进度 + 粉点缀，背景是 Canvas 画的网格和两团辉光。浅色是雾白，白天不刺眼。主题三档（跟随系统 / 浅 / 深），切换即时重建。

导航图标、环形进度、进度条都是 Path 和 GradientDrawable 手画的，一张图片都没用。字里行间塞了点颜文字，只有答对答错的时候冒一句。

## 目录

```
app/src/main/
├── cpp/anchor.c            ANCHOR v2.1：解析、结算、组队、阶段过滤、ANC2 存档
├── assets/words.tsv        15795 词（英语）
├── assets/words_ja.tsv     354 词（日语）
├── assets/words_zh.tsv     172 词（中文）
├── assets/grammar.tsv      158 条语法，六列：lang/level/title/formula/detail/examples
└── java/com/maxx/anchor/
    ├── NativeCore.kt       JNI 门面
    ├── Repo.kt             多语言、阶段、词包、索引、每日统计
    ├── Remote.kt           HttpURLConnection 拉词包
    ├── Pal.kt              双主题调色板 + 颜文字
    ├── Ui.kt               卡片/按钮/胶囊/进度条/背景/图标
    ├── MainActivity.kt     路由、底部导航、阶段条
    ├── ScreenHome.kt       环形进度
    ├── ScreenStudy.kt      四通道出题与判定
    ├── ScreenDeck.kt       词库列表与搜索
    ├── ScreenGrammar.kt    语法卡片
    ├── ScreenSettings.kt   语言/主题/节奏/数据
    └── ScreenPacks.kt      远程词包
```

## 构建

```bash
JAVA_HOME=/path/to/jdk17 ANDROID_HOME=/path/to/android-sdk \
  ./gradlew assembleRelease
```

NDK 26.1，ABI：arm64-v8a / armeabi-v7a / x86_64。

## 关于验证

C 内核在 Linux 上用假 JNI 环境跑过：15795 词解析 25 ms，阶段过滤后队列里没有别的层级的词，导出导入往返一致，词库变大后旧存档仍然能读。

界面没有在真机或模拟器上跑过（构建机没有 KVM）。逻辑和布局是照着代码写的，视觉只能装上去看。