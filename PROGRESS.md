# PROGRESS

## M0 工程骨架 + Room + 设置页

**完成项**
- Gradle 工程（单 module `app`，包名 `com.example.phoneagent`，minSdk 30 / targetSdk 34，Kotlin + Compose Material3），版本目录 `gradle/libs.versions.toml`，Gradle Wrapper 8.9。
- 仅引入 M0 用到的依赖：Compose BOM、Material3、Activity/Navigation/Lifecycle、Room（KSP）、coroutines。其余依赖在各自里程碑再加。
- Room v1：`app_setting` 键值表（`SettingEntry` / `SettingDao` / `AppDatabase`）。
- `core/settings`：`AppSettings`（纯 Kotlin，默认值全部取自 SPEC）+ `SettingsCodec`（非法值回落默认、越界收敛）。
- `SettingsRepository`：只写变化的键，互斥锁串行化更新。
- UI：首页外壳（当前配置摘要 + 一次性风险提示，确认前不可关闭）、设置页（采集后端、发送图长边、动作间隔、批后等待、安全边距、拖拽回退、每阶段最大调用次数、并发上限、允许 http、恢复默认）。读取/保存失败在界面可见并写日志。
- 单元测试 14 个：`SettingsCodecTest`（8）、`SettingsRepositoryTest`（6，含并发不丢更新）。
- `SPEC.md` 与 `data/gamedata.s19.v0.json` 已放入仓库根目录（种子文件与用户提供的字节一致，未改动）。

**未完成项 / 与 SPEC 的取舍**
- 保活、最大步数、费用上限、阶段预算、读屏来源与阈值、RuleConfig 等设置项：SPEC 未给出默认值或依赖后续里程碑，留到使用它们的里程碑（M5 / M7 / M8 / M10）再加。
- 清单权限（INTERNET 等）、`assets/gamedata` 种子复制：按 SPEC 分别属于 M2 / M5，M0 未做。
- 未建立启动图标，使用系统默认图标。

**验证状态**
- GitHub Actions（仓库 TTAsahi/Jcc，提交 bdcdef8，Run #1）：`./gradlew assembleDebug testDebugUnitTest` 一次通过，用时 2 分 26 秒，产出 `app-debug-apk`（7.86 MB）与 `test-reports`。依赖版本组合在 Actions 上解析和编译成功。
- 开发沙盒本身没有 Android SDK，也无法访问 Google Maven；纯逻辑部分另用独立 kotlinc 配桩跑过 14 个测试，去掉互斥锁后并发测试会失败（250 ≠ 1200），说明测试有效。
- 尚未完成：真机验收（见验收清单）；`testDebugUnitTest` 的具体通过数需在 Actions 的 `test-reports` 里确认。
- Actions 页面有两条 Node.js 20 弃用警告（actions/checkout@v4 等），不影响结果，M10 打磨时再升级。

**已知问题**
- 测试方法名使用中文。若在非 UTF-8 的 locale（如部分 Docker / CI）下运行，可能出现 `NoClassDefFoundError` 且类名乱码；设置 `LC_ALL=C.UTF-8` 即可。`gradle.properties` 已设 `-Dfile.encoding=UTF-8`。
- 依赖版本（AGP 8.5.2 / Kotlin 2.0.20 / KSP 2.0.20-1.0.25 / Compose BOM 2024.09.00 / Room 2.6.1 等）为选定的组合，已在 Actions 上解析通过。需要 JDK 17 及以上、Android SDK Platform 34。

**下一步**
- 用户在真机完成 M0 验收后，开始 M1（授权流 + FrameSource）。

## M1 授权流 + FrameSource + 实时预览

**完成项**
- 授权体检：首页顶部状态条（无障碍 / 悬浮窗 / 录屏），点击进入「授权体检与预览」页；该页可一键跳转无障碍设置、悬浮窗设置、通知授权，并可发起 / 停止录屏授权。悬浮窗与通知权限在从系统页返回（ON_RESUME）时刷新。
- `FrameSource` 抽象（`Flow<Frame>` + `captureOnce()`），两个后端：
  - `AccessibilityScreenshotSource`（默认）：`takeScreenshot` → 拷贝为 ARGB_8888 软件位图，立即 close HardwareBuffer 并 recycle 硬件位图；≥500ms 节流；`INTERVAL_TIME_SHORT` 退避 500ms 重试最多 2 次；错误码映射为中文提示；受保护窗口提示「该应用禁止截屏，两个采集后端都无法获取画面」且不建议切换后端。
  - `MediaProjectionSource`（备选）：`ProjectionService` 前台服务（先 startForeground 再取 MediaProjection，注册 Callback，onStop 通知上层重新授权）+ VirtualDisplay + ImageReader（RGBA_8888，maxImages=2，Image 用完 close），处理 rowStride padding；Android 14 同一 MediaProjection 只能建一次 VirtualDisplay，旋转时用 `resize` + 换 Surface。
- `FramePipeline`：黑屏检测 → 保存原图 → 涂黑矩形 → 按设置长边降采样 → 保存发送图（JPEG 质量 80）；`FrameMeta` 记录时间戳、屏幕尺寸、原始截屏尺寸、发送图尺寸、涂黑矩形、两个文件路径、黑屏标记。
- 实时预览（1 秒/帧）与「延时抓拍」（5 / 10 秒，倒计时期间可切到游戏；运行在应用级协程作用域，App 退到后台后仍会截图）。预览帧只保留最近 30 帧，抓拍帧不自动清理。
- 清单：SYSTEM_ALERT_WINDOW、POST_NOTIFICATIONS、FOREGROUND_SERVICE、FOREGROUND_SERVICE_MEDIA_PROJECTION、无障碍服务声明（仅 `canTakeScreenshot`）、`ProjectionService`（`foregroundServiceType=mediaProjection`）。
- 单元测试新增 4 组（节流 / 保留策略 / 行填充 / 降采样 / 涂黑换算 / 黑屏判定 / 错误提示 / 授权快照），均为与 Android 无关的纯逻辑。

**未完成项 / 与 SPEC 的取舍**
- 悬浮球要到 M4 才有：M1 完成了涂黑机制与元数据记录（`MaskProvider`，默认不涂任何区域），M4 接入真实矩形。
- INTERNET / ACCESS_NETWORK_STATE 按 SPEC 属于 M2；手势能力（`canPerformGestures`）属于 M4，M1 没声明。
- 「本地识别 / 发送图不送模型」的下游拦截属于后续里程碑；M1 只负责把 `suspectedBlack` 标出来并在预览页提示。

**我自行取的数值（SPEC 没给，真机上不合适再调）**
- 黑屏判定：采样 48×48 个点，平均亮度 < 8 且方差 < 4。
- 预览间隔 1000ms；录屏后端等新帧上限 2000ms，超时用上一帧的拷贝（屏幕静止时 VirtualDisplay 不产生新帧）。
- 原图用 JPEG 质量 95 保存（SPEC 只规定发送图质量 80；PNG 对每秒一帧的预览太慢）。

**验证状态**
- 本次开发沙盒没有 Android SDK、kotlinc，也无法联网，**没有在本地编译或运行任何测试**；括号配平做过脚本检查。需要在 GitHub Actions 上跑 `./gradlew assembleDebug testDebugUnitTest`，首次构建可能有编译错误，贴日志给我修。
- 真机验收见验收清单（金铲铲能被截到画面是本里程碑的必过项）。

**已知问题**
- 无障碍截图 API 在部分国产 ROM 上可能返回内部错误；此时切换到录屏后端对照。
- 录屏后端在 Android 14 上，授权失效后必须重新走授权弹窗，这是系统限制。

**下一步**
- 用户完成真机验收后进入 M2（模型层）。

## M2-A 模型层（网络、协议适配、解析、记账；界面放在 M2-B）

**完成项**
- 四种协议适配（`RequestBuilders` / `ResponseParsers` / `StreamDecoders`）：OpenAI 兼容、Anthropic、Gemini、Ollama。纯函数、无 Android 依赖，可 JVM 单测；代码里没有任何厂商判断，差异只通过 `ProviderConfig` 与 `extraBodyJson` 表达。
- `UrlResolver`（唯一实现）：去空白与末尾 `/`、完整 URL 直通、路径段重叠去重、Gemini `{modelId}` 替换与流式地址、404/405 备选 baseUrl 探测。
- `ExtraBodyMerger`：extraBodyJson 深合并，保留字段（含 `generationConfig.temperature` 这类嵌套路径）不可覆盖，被忽略的键路径回报给 UI；extraHeaders 解析。
- `ModelClient`：`decide` / `complete` / `stream` / `testConnection`（含 404 探测与已尝试地址列表）/ `fetchModels`。429 与 5xx 指数退避重试最多 2 次；解析失败重试 1 次。
- 解析层：`ActionParser`（容错提取第一个完整 JSON 对象、字段与坐标越界校验、布局动作顺序截断、数量上限 5）、`CoordinateMapper`、`PromptBuilder`（按坐标模式注入坐标说明与黑色矩形说明）。
- 错误翻译：EPERM / 域名解析 / TLS / cleartext / 401·403 / 404 / 405 / 429 / 超时 / 400 图片相关 / HTML 响应，全部中文，附脱敏后的请求地址、状态码与响应前 200 字；`Redactor` 脱敏密钥、Bearer、`key=` 查询参数。
- 用量记账：`UsageRecord` 每次调用一条，token 缺失为 null；Gemini 的思考 token 计入输出；成本按单价估算，缺 usage 或缺单价为 null。
- 存储：`ModelDatabase`（独立的 `models.db`，含 Provider、角色绑定、用量记录）；API Key 放 `EncryptedSharedPreferences`，不进 Room 与日志；`ModelRepository` 统一入口并负责角色参数覆盖。
- http 放行：manifest 声明 INTERNET / ACCESS_NETWORK_STATE 与 `usesCleartextTraffic`；应用层 `CleartextPolicy`：https 放行，http 仅限 Ollama、内网地址、或设置里打开了「允许 http」。
- 依赖新增：OkHttp 4.12.0、kotlinx-serialization-json 1.6.3、security-crypto 1.1.0-alpha06。

**我自行取的取舍（SPEC 没写，需要你知道）**
- 模型层用**独立数据库文件** `models.db`，不动 M0 的设置库，避免手写迁移出错；M2-B 的对话库同样单独建。
- `DecisionRequest` 里的图片是已落盘的发送图 **JPEG 字节**（不是 Bitmap），与实际发送的内容完全一致，并附原图尺寸用于坐标映射。
- 解析失败的处理：**任何一个动作非法，整步按 parse_error 处理**，重试 1 次，仍失败则跳过该步（不执行半截计划）。
- 布局动作的判定需要 M8 的热区配置，所以 `ActionParser` 接受注入的判定函数，默认全部视为稳定动作；截断逻辑已单测。
- 默认值：coordinateMode = NORM_1000，超时 60 秒，maxTokens 800，maxTokensField = max_tokens，streaming 开启。
- 工具调用转换（tools / ToolCall）与「测试工具调用」按钮按 SPEC 属于 M5B，不在 M2。
- 角色绑定里的「是否允许思考」目前只存储，评测分组在 M9 使用。

**未完成项（M2-B）**
- 模型管理页（含实际请求地址预览、测试连通与一键写回、拉取模型列表、坐标自检）、首页基础对话（流式、会话存储）、单帧问答页、角色绑定界面。

**验证状态**
- 本次沙盒没有 Android SDK、kotlinc，也无法联网，**没有编译或运行任何测试**，只做了括号配平检查。需要在 GitHub Actions 跑 `assembleDebug testDebugUnitTest`，首次构建可能有编译错误，贴日志给我修。
- 新增单测 9 组：UrlResolver、RequestBuilders、响应解析、流式解码、ActionParser / CoordinateMapper / PromptBuilder、错误翻译 / 脱敏 / 明文策略 / 重试 / 成本、ModelClient（假传输层）。
- 真机上没有新的界面可测；M2-A 构建通过且 M0、M1 功能不回退（首页状态条、抓拍）即视为通过。

**下一步**
- 构建通过后进入 M2-B。
