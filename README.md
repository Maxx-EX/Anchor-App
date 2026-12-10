# 锚点单词 · Anchor App

安卓原生背单词应用。**只有两种语言：Kotlin 负责界面，C 负责记忆算法。** 没有 WebView、没有 JavaScript、没有第三方 UI 框架（连 androidx 都没引），装上是 1.3 MB。

![Kotlin](https://img.shields.io/badge/Kotlin-1.9-7F52FF) ![C](https://img.shields.io/badge/C-NDK%2026-A8B9CC) ![minSdk](https://img.shields.io/badge/minSdk-23-3DDC84)

## 词库：9369 词 + 55 个语法点

| 层级 | 内容 | 词数 |
|---|---|---|
| 小学 | 人教版 PEP 3–6 年级 | 811 |
| 初中 | 人教版 PEP 7–9 年级 + 通用初中词表 | 1767 |
| 高中 | 人教版高中必修/选修 + 高考 3500 高频 | 3403 |
| 大学 | CET-4 / CET-6 | 3161 |
| 程序员 | 工程与算法语境，技术义单独成条 | 227 |

每个词带**音标、词性、释义、英文例句、例句中文**。程序员层允许与通用层同词并存（`process` 既是"过程"也是"进程"）。

语法库 55 条，按小学 / 初中 / 高中 / 大学分组，每条给结构公式、讲解、两三条例句。

## 记忆算法：ANCHOR v2（原创）

不是 SM-2，不是 Leitner 盒子，也不是把 FSRS 改个名。核心四点：

1. **四通道独立**：认（选义）、忆（看中文回忆）、拼（默写）、用（例句填空）各自积累能力值，掌握度按通道加权，越熟越往"拼""用"倾斜。
2. **合意困难**：答对且想得久，稳定度增益更大；靠提示答对打 55 折。
3. **干扰抑制**：形近音近（`quiet/quite`、`advice/advise`）按"首三字母 + 词长"自动分族，同族不进同一批，同族当天第二次出错额外压稳定度。
4. **负荷自适应**：到期队列超过每日容量时，间隔按超出比例拉伸，避免"永远追不完的积压"把保持率拖垮。

公式（C 实现见 `app/src/main/cpp/anchor.c`）：

\[
R(\Delta t)=e^{-\Delta t/S},\qquad R^{*}=0.90-0.26M,\qquad I=-S\ln R^{*}
\]

答对时 \(S \leftarrow S\,[1+1.55(1-R)\,e\,(1+0.03(10-D))]\)，答错时 \(S \leftarrow S(0.42+0.03D)\)，用提示时 \(e \times 0.55\)。

Web 版（同一套模型的 JS 实现 + 120 天对照实验）在 [Anchor-Vocab](https://github.com/Maxx-EX/Anchor-Vocab)：600 词 120 天仿真，第 120 天无预告抽查留存 90.5%，SM-2 62.0%，Leitner 65.2%。

## 界面

- 五个底部页签：今日、语法、学习、词库、我的。
- **深色 / 浅色 / 跟随系统**三档，配色是手调的两套调色板（深：墨蓝夜 + 薄荷绿；浅：米白纸 + 青绿），不是简单反色。
- 今日页：环形进度、待复习数、连续天数、五层进度条。
- 学习页：四通道出题，选项题 + 手输拼写题，答错立刻给音标、释义、例句。
- 词库页：五层筛选 + 中英文搜索 + 单词详情（掌握度、保持率、单独练这个词）。
- 语法页：按学段分组，点开给结构公式和例句。
- 朗读用系统 TTS，离线可用。

## 构建

```bash
# 需要 JDK 17 + Android SDK(34) + NDK 26.1
export JAVA_HOME=/path/to/jdk17
export ANDROID_HOME=/path/to/android-sdk
gradle assembleRelease        # → app/build/outputs/apk/release/app-release.apk
```

`app/src/main/assets/words.tsv` 的格式是 7 列制表符分隔：

```
level  word  phonetic  pos  meaning  example  exampleCn
```

改完词库不用动 C 代码，重启应用即生效；C 端解析后建立索引，9369 词解析在 40 ms 量级。

## 结构

```
app/src/main/
  cpp/anchor.c             记忆内核 + TSV 解析 + 二进制状态持久化 + JNI
  java/com/maxx/anchor/
    NativeCore.kt          JNI 门面
    Repo.kt                词库索引、今日统计、连续天数
    Pal.kt                 两套调色板 + 偏好
    Ui.kt                  卡片/按钮/胶囊/进度条（全手写 Drawable）
    MainActivity.kt        路由 + 底部导航 + 崩溃兜底
    ScreenHome.kt          今日页 + 环形进度
    ScreenStudy.kt         四通道出题与结算
    ScreenDeck.kt          词库列表与详情
    ScreenGrammar.kt       语法列表与详情
    ScreenSettings.kt      主题、节奏、备份、关于
  assets/words.tsv         9369 词
  assets/grammar.tsv       55 条语法
```

状态存成 `filesDir/anchor.state`（C 导出的二进制，`ANC2` 魔数 + 每词 40 字节），换设备可手动"备份 / 恢复"。

## 已知限制

- 没有云同步，进度只在本机。
- 音标沿用词书原始格式，个别词是 ASCII 近似。
- 例句来自词书，少数长句被截断到 120 字。
- 无法在没有真机/模拟器的环境里做视觉验收，界面是按代码布局搭的。

MIT License.