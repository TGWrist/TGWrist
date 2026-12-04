# TGWrist 项目速览（写给 AI agent）

> 本文档面向后续 AI agent，目的是在 30 秒内让你掌握仓库布局、技术栈、关键模块入口与改动准则。
> 详细的「消息渲染器」开发流程请参考同目录的 [`MESSAGE_RENDERER_GUIDE.md`](./MESSAGE_RENDERER_GUIDE.md)。

---

## 1. 项目定位

- **TGWrist**：一款独立运行在 **Wear OS** 上的开源第三方 Telegram 客户端。
- 完全脱离手机，可直接收发消息、接收 FCM 通知、查看媒体、拨打/接听 VoIP 通话。
- 国际化：中英日俄、繁体中文 README。
- 包名 `com.tgwrist.app`，Google Play 已上架。

## 2. 技术栈

| 领域 | 选型 |
|---|---|
| 语言 | Kotlin 2.3.x（serialization plugin） |
| 构建 | AGP 9.2.x，Gradle Version Catalog (`gradle/libs.versions.toml`) |
| UI | **Jetpack Compose for Wear OS**（`androidx.wear.compose:compose-material3` 1.6.1） |
| 导航 | `androidx.wear.compose:compose-navigation`（`SwipeDismissableNavHost`） |
| Telegram 协议 | **TDLib** Java 绑定，子模块 `:tdlib`（`org.drinkless.tdlib.TdApi` / `Client`） |
| 媒体 | Media3 (ExoPlayer) 1.10.1、Coil 2.7、Lottie-Compose 6.7、ZoomImage 1.4 |
| 推送 | Firebase BoM 34（Messaging + Crashlytics + Perf + Analytics） |
| 通话 | WebRTC（`thirdparty/WebRTC`、`jni/third_party/webrtc`，原生编译） |
| 存储安全 | `androidx.security:security-crypto` + Android Keystore/TEE |
| 后台任务 | `androidx.work:work-runtime-ktx` |
| 手表互联 | `play-services-wearable`、`wear-remote-interactions` |
| compileSdk / minSdk / target | 36(.1) / **26** / 36 |
| Java 兼容 | 11 |

## 3. 顶层目录

```
TGWrist/
├── app/                       主应用模块
├── tdlib/                     TDLib Java 绑定子模块（不要改）
├── thirdparty/                WebRTC、androidx-media 扩展解码器（不要改）
├── docs/                      ★ AI 文档：项目速览 + 渲染器指南
├── gradle/libs.versions.toml  ★ 版本与依赖统一在此
├── build.gradle.kts / settings.gradle.kts
└── README*.md                 多语言 README
```

`app/build.gradle.kts` 已经把 `thirdparty/` 与 `jni/` 下的若干 Java 源目录通过 `sourceSets` 挂上来，**这些目录禁止修改**。

## 4. `app` 模块源码结构（`app/src/main/java/com/tgwrist/app/`）

```
TGWrist.kt                     Application
MainActivity.kt                单 Activity 入口，承载 SwipeDismissableNavHost
CallForegroundService.kt       通话前台服务
IncomingCallNotificationService.kt 来电通知服务

runtime/                       ★ TDLib 与全局状态层
 ├ TgClient.kt                 TDLib 客户端单例：send / subscribe(LifecycleOwner)
 ├ TdLibInitManage.kt          初始化、登录态、参数下发
 ├ TgCallManager.kt            VoIP 通话状态机
 ├ ChatsRepository.kt          会话列表数据源
 ├ ChatMessagesRepository.kt   单聊消息流
 ├ UserManager.kt              账号本地化（结合 TEE）
 ├ GlobalEventBus.kt           跨页面事件总线（如 OPEN_CALL_PAGE）
 └ Config.kt                   全局可变开关（Activity 存活等）

data/                          UI 数据模型 / DTO
 ├ UserInfo.kt / UserInfoEvent.kt
 ├ ChatFolderInfo.kt
 ├ ReplyMessage.kt / SharedMessageInfo.kt
 ├ AlertDialogItem.kt          统一的对话框模型
 ├ SettingItem.kt
 └ CallUiState.kt

utils/                         通用工具
 ├ MainViewModel.kt            顶层 VM
 ├ GlobalAppState.kt           CompositionLocal 注入的全局状态
 ├ PhoneInteraction.kt / openChatOnPhone.kt   与手机端互动
 ├ WifiNetworkRequester.kt     主动请求 Wi-Fi 通道
 ├ TeeKeyManager.kt            硬件密钥
 ├ DateTimeFormatter.kt、AuxiliaryUnit.kt、loadConfig.kt 等

notification/                  推送
 ├ TGFCM.kt                    FirebaseMessagingService
 ├ Push.kt                     展示通知
 ├ NotificationActionReceiver.kt / NotificationDismissReceiver.kt
 └ NotificationBackgroundWorker.kt

ui/                            UI 层
 ├ Routes.kt                   ★ 所有 route 字符串集中在 Destinations
 ├ Components.kt               复用组件
 ├ theme/                      主题
 ├ login/   page0..3 + SplashLoginScreen
 ├ main/    page0..3 + SplashMainScreen + ThumbnailChatPhoto
 ├ chat/    ChatScreen + MessageView + MessageRouting + page1/2 + DoingOnViewChat
 ├ settings/ SplashSettingsScreen + SettingItems
 ├ message/info/
 │   ├ MessageInfo.kt           单条消息详情外壳
 │   ├ MessageTextView.kt       ★ 唯一允许的 FormattedText 渲染器
 │   ├ BottomExpansionTools.kt  底部工具（翻译、回复、删除…）
 │   └ message/
 │      ├ factory/MessageContentFactory.kt   ★ 消息类型分发表 + MessageRenderContext
 │      └ renderer/             各 TdApi.MessageXxx 对应的 Composable
 │         (Text/Photo/Video/Document/Animation/AnimatedEmoji/
 │          Sticker/VoiceNote/VideoNote/Call/Unknown)
 ├ CallScreen.kt               通话界面
 ├ IMGViewScreen.kt / VideoPlayerScreen.kt / TextViewScreen.kt
 ├ AboutScreen.kt / TestScreen.kt
 └ StatusTimeText.kt           状态栏时间
```

## 5. 导航路由（`ui/Routes.kt → Destinations`）

```
home                              主页
chat/{chatId}                     聊天会话
settings/{index}                  设置
about                             关于
login                             登录
call                              通话
IMGView/{path}                    图片预览（路径需 Uri.encode）
VideoView/{path}                  视频播放
TextView?text=...&textId=...      长文本查看
messageInfo/{chatId}/{key}        单条消息详情（key 索引 SharedMessageInfo）
test                              调试
```

新增页面时：去 `Destinations` 加常量 + 辅助函数，在 `MainActivity.kt` 的 `SwipeDismissableNavHost` 里加 `composable(...)`。

## 6. TDLib 调用范式

```kotlin
TgClient.send(TdApi.SomeFunction(...)) { result ->
    when (result) {
        is TdApi.Ok      -> ...
        is TdApi.Error   -> Log.w(TAG, result.message)
        is TdApi.XxxType -> ...
    }
}

// 订阅 update（务必绑定 LifecycleOwner，自动解绑）
TgClient.subscribe(TdApi.UpdateFile::class.java, lifecycleOwner) { update -> ... }
```

- 切勿绕过 `TgClient` 直接 `Client.create`。
- 文件下载/订阅 update 的标准三板斧见 `MESSAGE_RENDERER_GUIDE.md §3 Step 2`。

## 7. 字符串资源

- 用户可见文本一律放 `app/src/main/res/values/strings.xml`（英）+ `values-zh-rCN/strings.xml`（简中）。
- 通过 `stringResource(R.string.xxx)` 引用，**禁止硬编码**。
- 其它语言（zh-rTW / ja / ru）目前主要靠 README，UI 文案不强制每个新增 key 都翻译，但中英两份必加。

## 8. 依赖新增流程

1. 先在 `gradle/libs.versions.toml` 的 `[versions]` + `[libraries]` 加条目。
2. 在 `app/build.gradle.kts` 的 `dependencies { ... }` 加 `implementation(libs.xxx)`。
3. `gradle_sync` 后再使用。
4. 优先复用已有库（Coil / Media3 / Lottie / ZoomImage），避免引入功能重叠的二套方案。

## 9. 构建与验证

- 渲染器/UI 小改：`./gradlew :app:compileDebugKotlin` 即可验证。
- 不要随意跑全量 `./gradlew build`（含 native，耗时长）。
- IDE 内优先 `gradle_sync` + Diagnostics 检查。
- Release 签名通过 `ALIAS / KEY_PASSWORD / KEYSTORE_PATH / KEY_STORE_PASSWORD` 环境变量注入。

## 10. 改动原则（重要）

1. **禁止改** `tdlib/`、`thirdparty/`、`jni/` 下任何文件。
2. **禁止改** `MessageRenderContext` 现有字段语义（可向后兼容地新增）。
3. UI 层一律 Compose；旧代码若发现 View 写法（极少），保持原状，新代码用 Compose。
4. 长列表用 Wear 专属 `TransformingLazyColumn` + `transformedHeight`（凸透镜变形），不要用普通 `LazyColumn`。
5. 协程作用域：
   - Composable 内：`LaunchedEffect` / `rememberCoroutineScope()`。
   - 业务层单例：`runtime/` 模块自带 `CoroutineScope`，复用之。
6. 释放资源：`ExoPlayer` / `MediaPlayer` 必须 `DisposableEffect.onDispose { release() }`。
7. 通用对话框走 `MessageRenderContext.useDialog(AlertDialogItem(...))`。
8. 新增可见文案先看 `strings.xml` 是否已有可复用 key。
9. 任何涉及 `TdApi.MessageContent` 子类型的工作，直接读 `MESSAGE_RENDERER_GUIDE.md` 按模板执行。

## 11. 常用文件锚点（Cheat-Sheet）

| 想做的事 | 直接打开 |
|---|---|
| 新增消息类型渲染 | `ui/message/info/message/renderer/` + `factory/MessageContentFactory.kt` |
| 新增页面 | `ui/Routes.kt` + `MainActivity.kt` |
| 调 TDLib API | `runtime/TgClient.kt` |
| 改聊天列表逻辑 | `runtime/ChatsRepository.kt` + `ui/main/page*.kt` |
| 改单聊页 | `ui/chat/ChatScreen.kt` + `MessageView.kt` |
| 通话流程 | `runtime/TgCallManager.kt` + `ui/CallScreen.kt` + `CallForegroundService.kt` |
| 推送通知 | `notification/TGFCM.kt` + `Push.kt` |
| 全局状态 | `utils/GlobalAppState.kt`（CompositionLocal） |
| 格式化文本展示 | `ui/message/info/MessageTextView.kt` |

---

**TL;DR for AI**：这是一个 Wear OS Compose 项目，UI 层按「Screen / Renderer + Factory」组织，业务层走 `TgClient` 调 TDLib。改任何消息类型相关的事先看 `MESSAGE_RENDERER_GUIDE.md`；改其它东西先看本表第 11 节锚点。新文案必须 i18n，新依赖必须走 Version Catalog，原生/三方目录别碰。

时间：2026年5月18