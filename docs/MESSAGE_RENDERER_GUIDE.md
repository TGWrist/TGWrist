# TGWrist 消息渲染器适配指南

> 本文档用于指导 AI 为 TGWrist（Wear OS Telegram 客户端）新增 `TdApi.MessageContent` 子类型的渲染器。按此文档操作即可把任意 TdApi 消息类型接入 UI，无需改动其它代码。

---

## 1. 背景快速了解

TGWrist 基于：
- **Jetpack Compose for Wear OS**（`androidx.wear.compose.material3`）
- **TDLib** Java 绑定（`org.drinkless.tdlib.TdApi`，位于 `tdlib/src/main/java/org/drinkless/tdlib/TdApi.java`）
- Coil 2、Media3、Lottie、Firebase

消息渲染走的是 **类型分发工厂模式**：每种 `TdApi.MessageContent` 子类对应一个 `@Composable` 渲染器，在 `MessageContentFactory` 里通过反射表注册。只要新增渲染器 + 在工厂里加一行 `register<T>`，即可完成接入。

---

## 2. 核心文件与路径（务必先读）

| 作用 | 绝对路径 |
|---|---|
| 渲染器目录 | `app/src/main/java/com/tgwrist/app/ui/message/info/message/renderer/` |
| 工厂（分发 + 注册表 + `MessageRenderContext`） | `app/src/main/java/com/tgwrist/app/ui/message/info/message/factory/MessageContentFactory.kt` |
| TdApi 定义 | `tdlib/src/main/java/org/drinkless/tdlib/TdApi.java` |
| TDLib 客户端封装 | `app/src/main/java/com/tgwrist/app/runtime/TgClient.kt` |
| 字符串资源 | `app/src/main/res/values/strings.xml`、`app/src/main/res/values-zh-rCN/strings.xml` |
| 版本 catalog | `gradle/libs.versions.toml` |
| App Gradle | `app/build.gradle.kts` |

### 2.1 `MessageRenderContext` 签名（定义在 `MessageContentFactory.kt:14-23`）

```kotlin
data class MessageRenderContext(
    val navController: NavHostController,
    val chatId: Long,
    val messageId: Long,
    val chat: TdApi.Chat? = null,
    val message: TdApi.Message,
    val properties: TdApi.MessageProperties?,
    val useDialog: (AlertDialogItem) -> Unit
)
```

### 2.2 渲染器函数签名（强约定）

```kotlin
@Composable
fun XxxMessageRenderer(
    content: TdApi.MessageXxx,
    messageRenderContext: MessageRenderContext,
)
```

不得改变参数名或类型，否则工厂里的泛型注册会出错。

### 2.3 注册表（`MessageContentFactory.kt:32-52`）

```kotlin
private val renderers = mapOf(
    register<TdApi.MessageText> { c, ctx -> TextMessageRenderer(c, ctx) },
    register<TdApi.MessagePhoto> { c, ctx -> PhotoMessageRenderer(c, ctx) },
    register<TdApi.MessageVideo> { c, ctx -> VideoMessageRenderer(c, ctx) },
    register<TdApi.MessageDocument> { c, ctx -> DocumentMessageRenderer(c, ctx) },
    register<TdApi.MessageAnimatedEmoji> { c, ctx -> AnimatedEmojiMessageRenderer(c, ctx) }
)
```

未命中的类型会落到 `UnknownMessageRenderer()`。

---

## 3. 标准实现流程（每新增一种都这么做）

### Step 0. 理解目标类型

1. **在 `TdApi.java` 搜 `class MessageXxx extends MessageContent`**。
2. 列出它的所有字段：文件型字段（`TdApi.File`、`TdApi.Thumbnail`）、文本（`TdApi.FormattedText`）、元数据（时长、尺寸、MIME 等）。
3. 查与之相关的子类型（例：`TdApi.Audio` / `TdApi.Voice` / `TdApi.Animation` / `TdApi.Sticker` / `TdApi.VideoNote`）。
4. 注意 `@Nullable` 的字段一定要判空。

### Step 1. 先读同项目里最接近的现有渲染器

| 新消息类型特征 | 推荐抄的基线 |
|---|---|
| 纯文本或 caption | `TextMessageRenderer.kt` |
| 单张静态图（原图 + 缩略图） | `PhotoMessageRenderer.kt` |
| 流媒体/大文件（下载 + 播放 + 保存媒体库） | `VideoMessageRenderer.kt` |
| 普通文件下载（无 inline 预览） | `DocumentMessageRenderer.kt` |
| 循环动画 / 贴纸 / 多格式分支 | `AnimatedEmojiMessageRenderer.kt` |

一定要先 `Read` 再动手。

### Step 2. 下载文件的三板斧

所有 `TdApi.File` 字段的处理都必须遵循此模式，**不要自创**：

```kotlin
// ① 初始化 state
var fileUrl by remember { mutableStateOf("") }
var progress by remember { mutableFloatStateOf(0f) }

// ② LaunchedEffect：已下载则直接用，否则发起 DownloadFile
LaunchedEffect(file?.id) {
    file?.let {
        if (it.local.isDownloadingCompleted) {
            fileUrl = it.local.path
            progress = 1f
        } else {
            // priority: 1..32；32 最高，缩略图常用 30，主文件用 28~32
            TgClient.send(TdApi.DownloadFile(it.id, 30, 0, 0, false)) { result ->
                if (result is TdApi.File) {
                    progress = calcProgress(result.local.downloadedSize, result.size, result.expectedSize)
                    if (result.local.isDownloadingCompleted) fileUrl = result.local.path
                }
            }
        }
    }
}

// ③ 订阅 UpdateFile 拿到后续增量
LaunchedEffect(Unit) {
    TgClient.subscribe(TdApi.UpdateFile::class.java, lifecycleOwner) { update ->
        if (update.file.id == file?.id) {
            progress = calcProgress(update.file.local.downloadedSize, update.file.size, update.file.expectedSize)
            if (update.file.local.isDownloadingCompleted) fileUrl = update.file.local.path
        }
    }
}
```

进度安全计算函数：

```kotlin
private fun calcProgress(downloaded: Long, size: Long, expected: Long): Float {
    val total = size.takeIf { it > 0 } ?: expected.takeIf { it > 0 } ?: 1L
    return (downloaded.toFloat() / total).coerceIn(0f, 1f)
}
```

⚠️ 多个 `TdApi.File` 时，`UpdateFile` 订阅里用 `when (update.file.id) { fileA?.id -> ..., fileB?.id -> ... }`，**不要订阅多次**，否则 lifecycle 绑定会重复。

### Step 3. UI 脚手架二选一

#### A. 短内容（文本、单图、emoji）用 `Column + verticalScroll`

```kotlin
val scrollState = rememberScrollState()
val focusRequester = remember { FocusRequester() }
val isScrollable = scrollState.maxValue > 0

ScreenScaffold(
    scrollState = scrollState,
    scrollIndicator = { if (isScrollable) ScrollIndicator(state = scrollState) },
    modifier = Modifier.fillMaxSize()
) { contentPadding ->
    Column(
        modifier = Modifier
            .fillMaxSize()
            .requestFocusOnHierarchyActive()
            .rotaryScrollable(
                RotaryScrollableDefaults.behavior(scrollableState = scrollState),
                focusRequester
            )
            .verticalScroll(scrollState)
            .padding(horizontal = 10.dp, vertical = 20.dp)
            .padding(contentPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // 内容
    }
}
```

#### B. 长内容（视频/文件含多 item） 用 `TransformingLazyColumn`（Wear 专有，自带凸透镜变形）

```kotlin
val listState = rememberTransformingLazyColumnState()
val overscroll = rememberOverscrollEffect()
val transformationSpec = rememberTransformationSpec()

ScreenScaffold(
    scrollState = listState,
    overscrollEffect = overscroll,
    modifier = Modifier.fillMaxSize()
) { contentPadding ->
    TransformingLazyColumn(
        state = listState,
        overscrollEffect = overscroll,
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        item(key = "xxx") {
            // 每个 item 加上 .transformedHeight(this, transformationSpec)
            // 按钮类多加 transformation = SurfaceTransformation(transformationSpec)
        }
    }
}
```

### Step 4. 必备底部按钮（与其它 renderer 保持一致）

```kotlin
ReplyMessageButton(
    modifier = Modifier.padding(top = 8.dp), // TLC 场景用 .transformedHeight(this, transformationSpec)
    message = messageRenderContext.message
)

if (messageRenderContext.chat != null) {
    DeleteMessageButton(
        modifier = Modifier.padding(top = 8.dp),
        chat = messageRenderContext.chat,
        messageId = messageRenderContext.messageId,
        properties = messageRenderContext.properties,
        useDialog = messageRenderContext.useDialog
    )
}
```

**有 caption/text 字段时**必须加：

```kotlin
MessageTextView(
    text = formattedText.text,
    entities = formattedText.entities,
    modifier = Modifier,
    navController = navController,
)

TranslationButton(
    text = formattedText,
    onDone = { translatedText = it }
)
```

译文展示模板见 `TextMessageRenderer.kt:78-97` 或 `VideoMessageRenderer.kt:419-442`。

### Step 5. 文本解析

任何 `TdApi.FormattedText` 的展示，**一律用** `com.tgwrist.app.ui.message.info.MessageTextView`，不要自己拼 `AnnotatedString`。它已处理 entity、链接点击、导航。

### Step 6. 保存媒体库（若为图/视频/音频等可导出内容）

抄 `PhotoMessageRenderer.kt:180-235`（图）或 `VideoMessageRenderer.kt:280-344`（视频）。关键点：

- SDK ≥ Q 用 `MediaStore` + `ContentValues` + `RELATIVE_PATH = Environment.DIRECTORY_PICTURES/"TGWrist"`
- SDK < Q 走 `Environment.getExternalStoragePublicDirectory` 直接写文件
- 用 `Dispatchers.IO` 线程执行 IO
- 完成/失败都 `Toast` 反馈；成功后把 `isSaved = true` 禁用按钮

### Step 7. 外部应用打开（可选，视频/文档适用）

```kotlin
val uri = FileProvider.getUriForFile(
    context, "${context.packageName}.fileprovider", File(fileUrl)
)
val intent = Intent(Intent.ACTION_VIEW).apply {
    setDataAndType(uri, mimeType)
    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
}
context.startActivity(Intent.createChooser(intent, null))
```

### Step 8. 注册到工厂

编辑 `MessageContentFactory.kt`：

1. 在 `import` 区加 `import com.tgwrist.app.ui.message.info.message.renderer.XxxMessageRenderer`
2. 在 `private val renderers = mapOf(...)` 里尾部加：
   ```kotlin
   ,
   register<TdApi.MessageXxx> { content, messageRenderContext ->
       XxxMessageRenderer(content, messageRenderContext)
   }
   ```
   （注意前一行尾要加逗号。）

### Step 9. 新增字符串资源

**两个文件都要加**：

- `app/src/main/res/values/strings.xml`（英文）
- `app/src/main/res/values-zh-rCN/strings.xml`（简体中文）

示例：

```xml
<string name="play_audio">Play audio</string>
<string name="audio_duration">%1$s</string>
```

用 `stringResource(R.string.xxx)` 引用。**绝不**硬编码用户可见的文案。

### Step 10. 验证

```bash
./gradlew :app:compileDebugKotlin
```

必须 `BUILD SUCCESSFUL`。如有错误，先用 IDE 的 Diagnostics 定位到文件再改。

---

## 4. 现成依赖一览（不要盲目新增依赖）

| 能力 | 现有库 | 用法入口 |
|---|---|---|
| 静态图（JPG/PNG/WEBP） | Coil `io.coil-kt:coil-compose:2.7.0` | `rememberAsyncImagePainter` + `ImageRequest.Builder` |
| GIF / APNG | ❌ 未集成（Coil 不自带） | 需加 `io.coil-kt:coil-gif` 或用 Media3 |
| 视频 / WEBM 循环 | Media3 1.10.0 | `ExoPlayer` + `PlayerView`；参考 `VideoPlayerScreen.kt` 或 `AnimatedEmojiMessageRenderer.WebmStickerPlayer` |
| Lottie (`.tgs` / JSON) | `com.airbnb.android:lottie-compose:6.6.7` | `rememberLottieComposition(LottieCompositionSpec.JsonString(json))`；`.tgs` 需先 `GZIPInputStream` 解压 |
| 音频播放 | Android 原生 `MediaPlayer`（也可 `ExoPlayer`） | 参考 `AnimatedEmojiMessageRenderer.playSound()` |
| 可缩放图 | `io.github.panpf.zoomimage:zoomimage-compose-coil2:1.4.0` | 已在 `PhotoMessageRenderer` 的全屏预览路由中使用 |
| 图标 | `androidx.compose.material:material-icons-extended` | `Icons.Rounded.X` / `Icons.Filled.X` |

**新增依赖必须**：先改 `gradle/libs.versions.toml` 的 `[versions]` + `[libraries]`，再在 `app/build.gradle.kts` 里 `implementation(libs.xxx)`。

---

## 5. 常见消息类型线索（写渲染器前先查一遍 TdApi.java）

| 消息类型 | 关键字段 | 适用基线 |
|---|---|---|
| `MessageAudio` | `audio: Audio`、`caption: FormattedText` | Document + MediaPlayer/ExoPlayer |
| `MessageVoiceNote` | `voiceNote: VoiceNote`（OGG/Opus）、`caption` | Audio 播放 + 可选波形 |
| `MessageVideoNote` | `videoNote: VideoNote`（圆形 MP4）、`isViewed` | Video + 圆形裁切 |
| `MessageSticker` | `sticker: Sticker`（同 AnimatedEmoji 的 sticker）、`isPremium` | 直接抄 AnimatedEmoji 的 sticker 分支 |
| `MessageAnimation` | `animation: Animation`（GIF/MP4）、`caption`、`hasSpoiler` | Video 的 ExoPlayer 循环播放 |
| `MessageLocation` | `location`、`livePeriod`、`heading`、`proximityAlertRadius` | 静态地图预览或外部地图 |
| `MessageVenue` | `venue: Venue` | 同 Location + 名称/地址文字 |
| `MessageContact` | `contact: Contact` | 纯文字卡片 + 复制按钮 |
| `MessagePoll` | `poll: Poll` | Radio/Checkbox 列表 + 投票 API |
| `MessageDice` | `dice: DiceStickersRegular` / `DiceStickersSlotMachine` | Sticker 渲染 |
| `MessageCall` | `call`（discardReason、duration） | 文字卡片 |
| `MessageInvoice` | `invoice`、`productInfo`、`paymentLink` | 商品卡片 |
| `MessageGame` | `game: Game` | Photo + 标题 + 打开按钮 |

查到的字段一律按 **TdApi 文档一字不落** 地实现。绝不要臆测字段语义；`@Nullable` 判空必到。

---

## 6. 禁忌 / 反模式

1. ❌ 不要直接 `content as TdApi.MessageXxx`，工厂会负责类型安全转换。
2. ❌ 不要自己维护下载缓存/去重，`TgClient.send(TdApi.DownloadFile)` + `UpdateFile` 订阅已经够用。
3. ❌ 不要在 `@Composable` 外启线程，用 `rememberCoroutineScope()` 或 `LaunchedEffect`。
4. ❌ 不要在 `Composable` 里 new `ExoPlayer`/`MediaPlayer` 而不在 `DisposableEffect.onDispose` 里 `release()`，会泄漏。
5. ❌ 不要在 TLC（`TransformingLazyColumn`）里把整个页面塞到一个 `item`，应该按语义拆行。
6. ❌ 不要硬编码用户可见文案，用 `stringResource(R.string.xxx)`。
7. ❌ 不要改 `MessageRenderContext` 的现有字段（可以新增，但不要破坏兼容）。
8. ❌ 不要动 `thirdparty/`、`jni/` 下的任何文件。
9. ❌ 不要引入第二套图像库，Coil 优先。
10. ❌ 不要越权（例如跑 `./gradlew build` 全构建），只跑 `:app:compileDebugKotlin` 足以验证渲染器。

---

## 7. 交付清单（结束前自检）

- [ ] 新渲染器文件位于 `app/src/main/java/com/tgwrist/app/ui/message/info/message/renderer/XxxMessageRenderer.kt`
- [ ] 函数签名 `fun XxxMessageRenderer(content: TdApi.MessageXxx, messageRenderContext: MessageRenderContext)`
- [ ] 所有 `TdApi.File` 字段都走 `DownloadFile` + `UpdateFile` 订阅
- [ ] 所有 `@Nullable` 字段都判空
- [ ] 所有 `FormattedText` 用 `MessageTextView` + `TranslationButton`
- [ ] 所有用户可见文案走 `R.string.xxx`（中英两份）
- [ ] 底部有 `ReplyMessageButton`，`chat != null` 时有 `DeleteMessageButton`
- [ ] 如创建了 `MediaPlayer`/`ExoPlayer` 都在 `DisposableEffect.onDispose` 释放
- [ ] 在 `MessageContentFactory.kt` 的 `renderers` 里注册
- [ ] 新增依赖同时改了 `libs.versions.toml` 和 `app/build.gradle.kts`
- [ ] `./gradlew :app:compileDebugKotlin` 通过

---

## 8. AI 自动执行模板（复制到新会话）

```
任务：为 TGWrist 适配 TdApi.Message{XXX} 消息渲染器。

工作目录：H:/Android/AndroidStudioProjects/TGWrist

请严格按照 docs/MESSAGE_RENDERER_GUIDE.md 执行：
1. 读 TdApi.java 找到 TdApi.Message{XXX} 及其相关字段类型的完整定义
2. 读至少一个最相似的现有渲染器作为基线
3. 使用 TodoWrite 列出实现计划
4. 如需新依赖，先改 gradle/libs.versions.toml 和 app/build.gradle.kts
5. 在 app/src/main/java/com/tgwrist/app/ui/message/info/message/renderer/ 下新建 {XXX}MessageRenderer.kt
6. 在 MessageContentFactory.kt 注册
7. 新增的用户可见文字，中英两份 strings.xml 都要加
8. 跑 ./gradlew :app:compileDebugKotlin 直到 BUILD SUCCESSFUL
9. 用 Diagnostics 检查新文件无 error
10. 最后按《交付清单》自检一遍再结束

禁止：
- 修改 thirdparty/、jni/、tdlib/ 下的任何文件
- 自创下载/缓存机制，必须用 TgClient + UpdateFile 订阅
- 硬编码用户可见文案
- 改 MessageRenderContext 现有字段
- 跑全量 build

完成后输出：改动清单 + 编译结果 + 自检勾选表。
```
