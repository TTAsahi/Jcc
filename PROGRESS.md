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

**验证状态（务必先读）**
- 开发沙盒没有 Android SDK，也无法访问 Google Maven，因此 **`./gradlew assembleDebug` 与 `./gradlew testDebugUnitTest` 尚未在 Gradle 下执行**，Compose / Room 注解处理部分未经编译。
- 已做的验证：用独立 kotlinc 2.0.20 编译 `core/settings` 与 `data` 的纯逻辑代码，配合 Room / JUnit / runTest 的最小桩，运行了全部 14 个测试，均通过；去掉互斥锁后并发测试会失败（250 ≠ 1200），说明测试有效。
- 本机需自行运行上述两条命令，再提交 git commit（`M0: 工程骨架 + Room + 设置页`）。
- 没有本地环境时：把仓库推到 GitHub，`.github/workflows/android.yml` 会在 GitHub 的机器上跑同样两条命令，并上传测试报告与 debug APK（Actions 页面 → 对应运行 → Artifacts）。

**已知问题**
- 测试方法名使用中文。若在非 UTF-8 的 locale（如部分 Docker / CI）下运行，可能出现 `NoClassDefFoundError` 且类名乱码；设置 `LC_ALL=C.UTF-8` 即可。`gradle.properties` 已设 `-Dfile.encoding=UTF-8`。
- 依赖版本（AGP 8.5.2 / Kotlin 2.0.20 / KSP 2.0.20-1.0.25 / Compose BOM 2024.09.00 / Room 2.6.1 等）为按记忆选定的组合，尚未经 Gradle 解析验证。需要 JDK 17 及以上、Android SDK Platform 34。

**下一步**
- 用户在真机完成 M0 验收后，开始 M1（授权流 + FrameSource）。
