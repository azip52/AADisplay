# AADisplay 开发交接

## 当前版本与接手顺序

**当前版本为 v18.2-2（versionCode 3026），适配基线为 Android Auto 18.2.664664-release。** 本版为手机桌面和 Android Auto 入口换用 Pixel 风格的白底蓝色图标。上一版 v18.2-1 的车机显示与按键修复已由用户实车验证通过。

[已知问题](#已知问题与验证边界) · [代码入口](#代码入口) · [实现约束](#关键流程与修复依据) · [构建和联调](#构建与联调) · [回归清单](#后续回归清单) · [版本历史](#版本与验收证据) · [上游同步](#上游同步与许可)

1. 先读本文件和面向用户的 [README](README.md)。核对 [azip52/AADisplay](https://github.com/azip52/AADisplay) 的远端 `master`、本地工作区、相关源码和对应的 [Actions](https://github.com/azip52/AADisplay/actions/workflows/build.yml?query=branch%3Amaster)。用户最新要求优先，保留其未提交的工作。只要求审查时先给出结论。
2. 用户于 2026-11-02 授权日常维护直接提交到 **`master`**，无需另开分支、PR 或重复申请常规提交权限。使用已授权的 GitHub 连接器，更新前复核远端 SHA，按预期旧 SHA 快进。若远端已变化，先审阅并整合，禁止强推。不要自行删除以后出现的未合入分支。
3. 本仓库只维护两份 Markdown。README 保留 **由 GPT-6.3-Astra 重构开发**、下载、设置、操作和致谢。开发约定、版本变更、诊断与验收统一写在本文件。只通过 Actions 分发，不单独发布 GitHub Releases。
4. 版本名沿用 Android Auto 主次版本，修订版加后缀，例如 `v18.2-1`。应用的 `versionCode` 递增。纯文档变更无需改版本。等对应的工作流结束，核对产物后同步两份文档。交付时分别说明构建、真机联调和实车结果。

## 已知问题与验证边界

| 范围 | 现有证据 | 后续优先检查 |
| --- | --- | --- |
| Pixel 系统设置任务残留 | r13.4 的两次会话进入系统设置后断开，显示设备和镜像均已释放，WindowManager 仍有两个不可见的设置任务，状态为 `isRemovalRequested=true`。单独请求移除后仍在，重启后清零。只启动 VLC 时未见。 | 根因待查。分别复现纯 VLC、VLC 切系统设置、设置中打开键盘，按 displayId 和 taskId 对照任务、窗口及显示设备的释放时间。 |
| Android Auto 仪表盘 | OnePlus 在 720p 模式进入模块前，AA 地图卡片曾提示加载失败。AADisplay 内可以打开高德。 | 分开记录 AA 仪表盘和虚拟屏，尚无证据确定关联。 |
| 实车及负载 | 用户已在非触屏车机上完成 v18.2-1 实车复测，结果见下方版本记录。r13.3 和 r13.4 曾用真机连接 Desktop Head Unit（DHU）测试。 | 长时间视频播放、全屏退出和温升可单独记录。 |
| 系统兼容 | 最低安装要求为 Android 12（API 31）。近期设备覆盖 Android 16 和 17，同一 AA 版本。 | 其他 ROM、AA 版本和车型分别验证。更新 AA 后先检查类解析、方法签名和配置读取。 |

## 代码入口

模块包名和命名空间为 `io.github.nitsuya.aa.display`。最低、目标和编译 SDK 分别为 31、36、36。[Manifest](aa-display/src/main/AndroidManifest.xml) 声明传统 Xposed 模块，最低框架版本为 93。[入口](aa-display/src/main/assets/xposed_init) 指向 `XposedInit`。

[作用域配置](aa-display/src/main/res/values/arrays.xml) 中，核心作用域是系统框架 `android` 和 Android Auto `com.google.android.projection.gearhead`。另列的 `com.autonavi.amapauto`、`com.ss.squarehome2` 会经过 `OtherHook` 的状态栏高度兼容处理。调整前核实相关应用的布局，不把这两项写成通用安装要求。

以下路径相对于 [应用源码目录](aa-display/src/main/java/io/github/nitsuya/aa/display/)。

| 从哪里查 | 主要入口 |
| --- | --- |
| 设置、保存、旧版迁移 | `ui/main/MainActivity.kt`、`util/AADisplayConfig.kt`、`util/SharedPreferencesAccess.kt`，界面见 [布局](aa-display/src/main/res/layout/activity_main.xml)和[中文文案](aa-display/src/main/res/values/strings.xml) |
| 进程入口、服务和跨进程协议 | `xposed/XposedInit.kt`、`xposed/hook/AndroidHook.kt`、`xposed/BridgeService.kt`、`xposed/CoreManagerService.kt`、[AIDL](aa-display/src/main/aidl/io/github/nitsuya/aa/display/xposed/) |
| AA 进程、自动打开、布局和密度 | `xposed/hook/AndroidAuoHook.kt`、`xposed/hook/aa/AaUiHook.kt`、`xposed/hook/aa/AaDpiHook.kt`、`util/AACarUtil.kt` |
| 车机画面、按键和最近任务 | `ui/aa/fragment/AaMainFragment.kt`、`ui/aa/AaDisplayActivity.java`、`ui/aa/fragment/AaRecentTaskFragment.kt`、`xposed/hook/aa/AaBtnEventHook.kt`、`display/DisplayPolicy.kt` |
| 虚拟屏、应用启动、显示策略和释放 | `ui/aa/AaVirtualDisplayAdapter.kt`、`service/ShellManagerService.kt` |
| 手机侧栏、镜像和手势 | `ui/window/DisplayWindow.kt`、`ui/window/MirrorPreview.kt`、[预览布局](aa-display/src/main/res/layout/window_mirror.xml) |
| 渲染尺寸、坐标、会话和倒计时 | `display/DisplayModel.kt`、`display/Touch.kt`、[显示模型测试](aa-display/src/test/java/io/github/nitsuya/aa/display/display/DisplayModelTest.kt) |

## 关键流程与修复依据

### 从 AA 进入默认应用

- 手机主页保持中文、日夜状态可读。设置使用 `aadisplay_config`，保存后检查 Hook 能否读取。包名或组件只做语法校验，避免被应用进程的包可见性过滤。系统服务在连接时重新读取配置。AA 进程初始化时加载的开关可能要重启进程才生效。
- 「自动打开」默认关闭，独立于侧栏和默认应用。开启时在 `LayoutInfo` 构造后延迟约 1 秒，10 秒内去重。通过 `Car.createCar` 连接车载 SDK，使用 `CarFirstPartyManager.startCarActivity` 打开模块的 `AaActivityService`。异常路径记录失败并重置去重时间。检查混淆变化时留意 `LayoutInfo`、`DisplayParams` 和车载 SDK 包装对象的反射字段 `a`。每个 Hook 分别解析和安装，跳过解析失败的项。
- 新建虚拟屏和点击独立主页键均进入 `startLauncher()`。只填包名时，保留 `getLaunchIntentForPackage` 提供的动作、类别、组件和标志。显式组件先用 `getActivityInfo` 检查，再指定 `ACTION_MAIN`。在副本上加 `NEW_TASK` 和 `displayId`，通过 `ActivityOptions` 指定目标屏。默认入口用用户 0，其他启动调用可传用户 ID。解析失败只记录日志，不回退到手机桌面。
- 查找任务只看当前虚拟屏且有顶部 Activity 的任务。匹配顶部、根页面或初始 Intent 的入口。仅填包名时也接受根页面和顶部都属于该包的任务。找不到或置前失败才重新启动。快速重连时更新启动配置并接续当前任务，不主动跳回默认应用。
- **VLC 故障依据**　r13.3 提取组件后重建了不带媒体地址的 `ACTION_VIEW`，VLC 入口立即结束。相同组件和显示器改用 `MAIN` 即可进主页。回归使用 `org.videolan.vlc` 或 `org.videolan.vlc/.StartActivity`。内部的 `.gui.MainActivity` 未导出，不应填作入口。

### 显示会话和释放顺序

1. `AaMainFragment` 从父容器读取车机区域。`TextureView` 的布局尺寸和默认缓冲都取源尺寸，以左上角为原点缩放整层。这样 Android 重建硬件层时写入的尺寸仍与虚拟屏一致。避免用放大后的子视图反算下一轮源尺寸。每个视图有自己的 `owner`，每次输出请求有递增的 `revision`。复用时同时检查尺寸、纹理身份和 Surface 有效性。回调须匹配当前请求、纹理和实际布局。收到无效显示器时关闭本次增强，间隔 750 ms 最多重试两次。
2. `CoreManagerService` 在主线程串行处理请求。`OutputLease` 拒绝旧视图和过期回调。准备期间保留最新请求，释放被替代的 Surface。新建前等待上次关闭任务结束，准备阶段限时 15 秒。已存在的显示器通过 `attach` 更新尺寸和 Surface。
3. 临时丢失 Surface 只解绑匹配的输出。当前视图销毁或客户端死亡后结束该连接，按单调时钟计算销毁期限。「延迟销毁时间」接受非负整数秒，默认 180 秒，0 为立即释放。倒计时内重连会取消计时，点倒计时可提前结束。
4. 两个可选 Shell 字段每行一条命令。首次创建前绑定 `ShellManagerService`，在后台执行创建前命令。关闭时解绑输出、关闭窗口、释放镜像和虚拟屏、重置显示 ID 与密度。仅在已创建且成功释放后执行销毁后命令，最后解绑服务。普通重连不重复执行。保留 `DESTROY_CONTENT_ON_REMOVAL`，不按包全局强停，也不在返回或主页操作后主动清理画中画。

### 清晰度、镜像和输入

- **源分辨率**　基础尺寸取车机应用可用区域 `w × h`。历史配置 `VirtualDisplayDpi > 50` 时优先用它，否则取 `max(1, min(w, h) × 160 / 600)`，整数除法。当前主页没有手动 DPI 输入框。`AndroidAutoDpi` 影响 AA 自身，须与虚拟屏密度分开排查。
- **高清手机预览**　`EnhancePreview` 默认开启。`w >= h` 时取 `max(w, min(手机短边像素, w + floor(w / 2)))` 为渲染宽度，高度和基础 DPI 按同一比例四舍五入。竖屏和关闭增强时保持基础尺寸。提高源分辨率让应用重新绘制文字，手机端捏合只改变预览大小。车机仍按原区域显示。
- **镜像隔离**　手机预览用 `mirrorDisplay` 把源图层挂到手机 `SurfaceView`。r13.2 跨分辨率重连时预览误用虚拟屏尺寸，SurfaceFlinger 报 `Cycle detected in LayerHierarchy::traverse`，随后系统界面重启。手机悬浮窗和虚拟屏方向视图各用独立的 `createWindowContext`，每个 View 与对应的 WindowManager 共用本窗口上下文。只在 View 已挂载、源屏 ID 大于 0 且 `host=0 context=0` 时创建镜像。旧跨进程镜像接口已删除，进程内的挂载和释放方法仍需保留。
- **触控**　车机的 ViewGroup 已将触点逆变换到子视图的源坐标，不再乘一次高清倍率。暂停或换输出前取消未结束的手势。r13 曾在 Binder 回调线程触发 `INJECT_EVENTS` 拒绝。现在车机输入入队前检查调用 UID 和代次，执行前复查 UID、代次和输出。触摸事件复制后交给主队列，完成后回收。手机端关闭多指事件拆分，按起手位置决定整段手势归属。
- **方控与窗口焦点**　默认不安装按键接收器 Hook。旧配置有自定义语音命令时仅处理搜索键。媒体键及长按交由 AA 处理，删除原长按快退、快进的主页和任务映射。系统服务仅接受返回和方向板键。发送前在 WindowManager 锁内核对目标屏的可见焦点窗口，在锁外发送。没有焦点时丢弃，反射不兼容时每个虚拟屏只记录一次 `Cannot verify key focus` 并停止本次发送。此时要检查 ROM 的 WindowManager 接口。
- **手机交互**　暗色背景单指移动、双指缩放、长按复位、轻点收起。画面内操作交给应用。侧栏提供预览入口，手机端已移除返回、多任务键和任务面板。画面下方只有一个 48 dp 主页键，间距 10 dp，按可见部分水平居中。重新打开时恢复初始布局。键盘弹出保持固定布局，必要时上移画面。
- **键盘和系统策略**　不设置 `PRESENTATION`。请求 `DISPLAY_IME_POLICY_FALLBACK_DISPLAY`，记录请求值和回读值。输入目标在虚拟屏，键盘在主屏。Android 17 移除了 `setShouldShowSystemDecors`，仅在 API 36 及以下调用。IME、锁屏、系统装饰和回读分别捕获异常。
- **车机交互**　保留原生操作栏、焦点图和车机最近任务。方向键交给系统处理，确认或 Enter 映射为 `DPAD_CENTER`。返回键用 `SOURCE_KEYBOARD` 普通按下和抬起事件，曾导致实车失效的 `FLAG_FROM_SYSTEM | FLAG_VIRTUAL_HARD_KEY` 组合不要恢复。旋钮优先取 `AXIS_SCROLL`，兼容 `AXIS_VSCROLL`，正值向下、负值向上，每次最多 20 步。不同车型的方向差异需单独验证。

## 构建与联调

[构建工作流](.github/workflows/build.yml) 使用 JDK 17、Android SDK 36、Build Tools 35.0.0。保留 `setup-android` 的 `packages: platform-tools`，旧版默认请求的 SDK tools 包曾导致安装失败。Windows 下在仓库根目录执行以下检查，Linux 用 `./gradlew`。

```powershell
git status -sb
git fetch origin
git log -5 --oneline --decorate origin/master
git diff --check
.\gradlew.bat :aa-display:testDebugUnitTest :aa-display:assembleDebug :aa-display:assembleRelease --stacktrace
```

- Windows Git 使用 Schannel 出现 `SEC_E_NO_CREDENTIALS` 时，可对单次命令使用 `git -c http.sslBackend=openssl fetch origin`，保留 TLS 校验。不要把本机代理配置写进仓库。
- Debug 和 Release 分别输出到 `aa-display/build/outputs/apk/debug/`、`release/`。Actions 产物名为 `aa-display-debug` 和 `aa-display-release`，两份 ZIP 内 APK 同名。Release 开启 R8。记录构建提交、运行编号、变体和 APK 的 SHA-256，下载 ZIP 的摘要另行核对。
- Gradle 在环境中有 `KEY_ANDROID` 时选择项目签名配置，缺省使用 Debug 签名。当前工作流未传入这个变量。不同构建的证书可能变化，不能依赖版本号判断覆盖安装是否可行。安装前核对签名，遇到不一致按 [README](README.md) 处理。不要提交密钥、设备日志或含个人信息的截图。
- 安装并确认作用域后重启。设置页用 `BUILD_TIME` 判断加载状态，车机会话还会检查 `versionCode`。应用单独取得 Root 权限与模块激活分开显示。需要特权的 Shell 命令要另行授权。配置读取失败时检查 `config unreadable`、`configPreferences unreadable` 和进程缓存。

### 用 DHU 复现

在已获授权的测试机上开启 Android Auto 开发者模式和车机服务器。用 `adb devices -l` 确认设备，在 DHU 所在目录执行以下 PowerShell 示例。先核对已有转发，避免覆盖其他设备的 5277 端口。

```powershell
$serial = '替换为测试机序列号'
adb forward --list
adb -s $serial forward --no-rebind tcp:5277 tcp:5277
.\desktop-head-unit.exe -c .\config\default.ini
```

默认配置为 800 × 480。退出 DHU 后改用 `config\default_720p.ini`（1280 × 720）重连。AA 可能分屏，实际应用区域从 `requestDisplay car=` 读取。重启手机后检查服务端口和转发。结束时只移除本轮新建的转发，恢复测试前设置。

| 排查目标 | 建议证据 |
| --- | --- |
| 加载、尺寸、重连 | 对照 `adb -s $serial logcat -d` 中的 `requestDisplay`、`displayProfile`、`attached display`、`create` 和 `revision`，再查 `adb -s $serial shell dumpsys display`。 |
| 启动和任务 | 对照 `startActivity`、`Reused task`、`Cannot resolve launch target`、`wm_activity_launch_time`，结合 `dumpsys activity activities` 与 `dumpsys window`，区分任务残留和显示器未释放。 |
| 镜像和输入 | 查看 `Phone mirror`、`Rejected mirror`、`virtual display IME policy`，结合 `dumpsys SurfaceFlinger --list` 和 `dumpsys input_method` 核对镜像、焦点和键盘所在屏。 |
| 断开和销毁 | 记录断开时间、倒计时和 `display released`，用 `dumpsys display`、`dumpsys power` 检查显示设备和监控锁。 |

## 后续回归清单

每轮写明模块版本与提交、构建变体、手机和系统 API、框架版本、AA 完整版本、目标应用，以及 DHU 配置或实车车型。下表是复测方法，已完成的结果见[版本与验收证据](#版本与验收证据)。

| 场景 | 复测要点 |
| --- | --- |
| 高清导航 | 在停车状态冷启动高德并开始导航，再从 AA 切到 Spotify 后切回至少两次。每次对照手机预览的四角、车标和底部行程栏。800 × 400 区域应能看到完整 1080 × 540 源图，测试边缘点击及双指操作。 |
| 媒体与焦点 | 分别在 AADisplay、AA 的 Spotify 以及手机主屏接手导航时测试上/下一曲、播放和暂停。用可连续切歌的队列连按五次下一曲并核对播放器。手机接手后车机地图区允许变黑，底栏应保留。等待超过 5 秒，核对 `dumpsys input` 和高德的 `exit-info`。 |
| 配置与启动 | 核对激活状态、日夜主题、配置保存和重启。分别测试自动打开开关、包名、显式入口和无效组件。切到其他应用后点主页，核对任务复用。 |
| 画质与操作 | 高清关、开各完整重建一次，记录实际区域、源尺寸和密度。在同一静止页比较虚拟屏与手机等尺寸裁片。再测裁切后点击、多指归属、背景手势、主页键和中文输入。 |
| 连接与窗口 | 保持预览放大，倒计时内做两轮 480p → 720p 分屏 → 480p，重开预览并越过原倒计时期满时间。检查会话、镜像归属、触控和系统进程稳定性。另测亮灭屏和反复开关预览。 |
| 销毁与配置命令 | 测 0 秒、非零延迟和点倒计时提前结束。用无害日志标记核对两条命令运行的先后与次数。确认主屏应用未被强停。 |
| 实车 | 在停车状态测试连接、自动进入、原生导航与焦点、返回、方向、确认和双向旋钮。记录实车显示区域、输入与长时间表现。 |

## 版本与验收证据

### v18.2-1 车机显示与按键

2026-12-27 · [1deb6a4](https://github.com/azip52/AADisplay/commit/1deb6a4c108df583e961e31602ea843765504504) · [Actions #23](https://github.com/azip52/AADisplay/actions/runs/52121829425) · 3025。依据 OnePlus NE2213、Android 16、AA 18.2.664664-release 上 v18.2 的实车记录。

- 两次裁切分别发生在首次开始导航后、从 Spotify 切回后。晚间截图比对显示车机应用区呈现约 800 × 400 的左上部分，约占源画面 55%。当次只有一个成功绑定记录。Android 16 的 [TextureView](https://github.com/aosp-mirror/platform_frameworks_base/blob/android-16.0.0_r1/core/java/android/view/TextureView.java#L466-L496) 可在重建硬件层时按视图尺寸重设默认缓冲。已消除这两种尺寸的差异。下午没有同步截图，两次触发顺序仍需分别核对。
- 旧版在 AA 接收器中提前截断媒体事件，页面退到后台仍可转发给虚拟屏。连续五次下一曲均有转发记录，无法由此确认播放器收到了命令。高德在这五次之前因无焦点窗口发生输入超时并退出。日志未保留触发该次超时的键码，不能认定具体按键为直接原因。保留用户在手机主屏继续导航的行为。
- 复查补充了恢复页面去重、手势取消、旧请求按键丢弃和焦点检查。AA 18.2 的 `DisplayParams` 仅有无参和 19 参数合成构造器。优先用普通构造器，合成形式要求完整类型匹配，仅在配置 AA DPI 时清除第 9 个参数的默认值掩码位。虚拟屏 DPI 独立计算。
- 本地 JVM 通过 16 项单元测试，覆盖完整画面缩放、分屏回退、按键白名单、焦点、AA 构造器和 DPI 掩码等。Actions 通过单元测试、Debug 和 Release / R8 构建。两个 ZIP 均与 Actions 的 SHA-256 一致。两份 APK 均通过 apksig 验证，包名一致，均为 v18.2-1（3025），签名证书与 v18.2 不同。
- 2027-01-02 用户反馈，v18.2-1 在其非触屏车机上实车复测通过。首次开始高德导航及从 Spotify 切回后，地图显示完整。方向盘媒体键、返回键和旋钮工作正常，手机接手高德导航后也通过了无焦点输入场景的复测。
- Release APK SHA-256 为 `8a7396f36aabd7f3cae333b9883b2d53ebede877eaefc8f8e179b3a12df833f6`。

### v18.2 构建

[构建提交 ec0c6ec](https://github.com/azip52/AADisplay/commit/ec0c6ec5a7bca008d4148094357390a69d90e53a) 相对 [r13.4 的 90b785a](https://github.com/azip52/AADisplay/commit/90b785a6aab9b9ce9ca0fa3ffd715212b4aa44b8) 只改了[版本字段](aa-display/build.gradle.kts)。2026-12-27 在 OnePlus 上核对已安装的 Release APK，摘要与下方一致。

2026-12-26 起使用 `v主版本.次版本`，结束旧的 `0.23#AA版本-r修订号` 命名。以下为 [Actions #22](https://github.com/azip52/AADisplay/actions/runs/51937056710) 的交付记录。

- `:aa-display:testDebugUnitTest` 通过，覆盖显示模型的 10 个测试。Debug、Release / R8 均构建并上传成功。两个构建产物的 ZIP 均通过 Actions 提供的 SHA-256 核对。
- 两份 `aa-display-v18.2.apk` 的 Manifest 均确认为 `v18.2`、3024，包名和 SDK 与[代码入口](#代码入口)一致。两个变体使用同一张 Android Debug 证书，与 r13.4 Release 的证书不同。
- Release APK SHA-256 为 `c9f218030fe85fd6b7dffef4d7d1f4986dcbbdc210dedd0b6b75cdf0e6ecdafd`。

### r13.4 启动与系统策略

2026-12-26 · [90b785a](https://github.com/azip52/AADisplay/commit/90b785a6aab9b9ce9ca0fa3ffd715212b4aa44b8) · [Actions 51934582109](https://github.com/azip52/AADisplay/actions/runs/51934582109) · 3023。Google Pixel 11 Pro XL，Android 17（API 37），AA 18.2.664664-release，VLC 3.7.2，DHU 800 × 480。覆盖安装 Release 并重启，模块已激活，应用未单独取得 Root 权限。

- 包名启动保留 `MAIN + LAUNCHER`，VLC 从入口跳转到主页用时 179 ms。显式 `.StartActivity` 使用 `MAIN`，记录 200 ms。恢复包名并重建后为 172 ms。取自 `wm_activity_launch_time` 的单次记录，不含连接和建屏时间。
- 从系统设置点主页键，分别复用任务 388 和 392。不存在的 `.MissingActivity` 只记录解析失败，未打开其他应用。
- 四次创建均为 `IME requested=1 effective=1`，未再出现系统装饰接口异常。搜索框在屏 21，键盘在屏 0。最终纯 VLC 会话断开约 5 秒后释放显示器。系统设置任务残留见[已知问题](#已知问题与验证边界)。
- Release APK SHA-256 为 `835e2d75d65c09258d1348d86570ddfda68e8c178dae438912d5eee1971b42c7`。

### r13.3 清晰度与重连

2026-12-26 · [2f075c2](https://github.com/azip52/AADisplay/commit/2f075c2455e45b38f1e945a15331e291827794ec) · [Actions 51931117910](https://github.com/azip52/AADisplay/actions/runs/51931117910) · 3022。OnePlus NE2213，Android 16（API 36），1080 × 2412，480 dpi，AA 18.2.664664-release。覆盖安装 Release 并重启。480p 场景参考此前实车投屏记录，800 × 480 减去 80 像素原生栏。106 dpi 是虚拟屏逻辑密度，无法据此推断车机面板的物理密度。

| DHU 和高清设置 | 车机应用区域 | 虚拟屏渲染 | 手机适宽预览和静止设置页对照 |
| --- | --- | --- | --- |
| 480p 关 | 800 × 400 | 800 × 400，106 dpi | 放大 1.35 倍到 1080 × 540，文字边缘模糊 |
| 480p 开 | 800 × 400 | 1080 × 540，143 dpi | 1080 × 540，583,200 个像素的 RGB 全部一致 |
| 720p 分屏开 | 770 × 700 | 1080 × 982，261 dpi | 1080 × 982，1,060,560 个像素的 RGB 全部一致 |

- 对照对象为虚拟屏截图和手机截图中同尺寸的预览区域。两次抓图间亮度条发生变化时曾测得 99.964%。静止结果不能外推到车机编码、任意缩放或视频。480p 样例开启高清后源像素数增加约 82%。
- 两种分辨率均通过车机触控和独立主页键，480p 还验证了车机返回键。背景双指放大到 1728 × 864 后裁切点击正确，拖动、长按复位、轻点收起正常。画面内双指不会缩放窗口。虚拟屏搜索框收到手机主屏键盘输入的中文。
- 连续开关预览 5 次，镜像图层数每次从 1 回到 0。两轮 480p → 720p 分屏 → 480p，重连间隔约 6.5 秒，每轮保留各自的显示器，重开均为 `host=0 context=0`。SurfaceFlinger 和 system_server 进程号保持不变，未再发现图层循环。
- 延迟设为 10 秒，从监控锁释放算起，两轮分别约 10.023 秒、10.018 秒后释放，最终无模块虚拟屏、镜像或活动监控锁。
- Release APK SHA-256 为 `d14a859ec6e21af500a1f624c175b2332db74de020b9f34d77331b48d82af81e`。

### 更早版本

旧版名中的 AA 版本记录当时的适配基线，实际测试环境以各次记录为准。**不要回装 r13 至 r13.2 排查普通使用问题**，这些中间版本曾出现触控拒绝或跨屏合成风险。

| 旧版 / versionCode | 关键提交与构建 | 当时的改动和证据 |
| --- | --- | --- |
| r13.2 / 3021 | `4ae2417` · [51929775646](https://github.com/azip52/AADisplay/actions/runs/51929775646) | 恢复画面下方独立主页键，移除手机端导航键和任务面板。480p 验收后发现跨分辨率重连的图层循环，r13.3 修复。 |
| r13.1 / 3020 | `d25aa86` · [51928114545](https://github.com/azip52/AADisplay/actions/runs/51928114545) | 车机触摸改为主队列串行处理。OnePlus DHU 验证触控、返回、清晰度、手势、中文输入、重连和延迟释放。 |
| r13 / 3019 | `c3273dc` · [51926807842](https://github.com/azip52/AADisplay/actions/runs/51926807842) | 重构高清源、镜像、手势和显示会话，移除全局按包强停。DHU 发现车机触摸被拒绝。 |
| r12 / 3018 | `238f864` · [51537269752](https://github.com/azip52/AADisplay/actions/runs/51537269752) | 2026-12-24 用户确认 AA 18.2 实车顶栏拖动和缩放通过，记录于 `546bfba`。顶栏交互已由背景手势取代。 |
| r11 / 3017 | `ad23bb7` · [51534557849](https://github.com/azip52/AADisplay/actions/runs/51534557849) | 预览改为固定位置策略，增加缩放和移动按钮，用户确认通过。 |
| r10 / 3016 | `08659f1` · [51531558966](https://github.com/azip52/AADisplay/actions/runs/51531558966) | 用户验证键盘弹出时预览自动避让。该行为在 r11 被替换。 |
| r9 / 3015 | `52b8284` · [51526861669](https://github.com/azip52/AADisplay/actions/runs/51526861669) | 选择性适配 AA 18.1，用户确认键盘回退手机主屏。r9 至 r13.4 的旧版名前缀均为 `0.23#18.1`。 |
| r8 / 3014 | `51cb254`、`b3eb97b` · [41400925466](https://github.com/azip52/AADisplay/actions/runs/41400925466) | 选择性适配 AA 17.8 并修复 CI 的 SDK 安装。该构建对应记录协作约定的 `d6e879d`。 |
| r7 / 3013 | `95189f1` · [30700606271](https://github.com/azip52/AADisplay/actions/runs/30700606271) | 恢复独立自动打开，设置中文化，修复状态配色。 |
| r6 / 3012 | `0a23703` | 恢复原生 AA 导航、方向焦点和返回键。早期 AA 17.2 实车按键反馈只覆盖用户自己的车机。 |
| r5 / 3011 | `a68bc47`、`eab7dfe` | 建立定制版，支持自由启动目标、销毁延迟和前后命令，处理旋钮与旧状态迁移。 |

## 上游同步与许可

- 原项目为 [Nitsuya/AADisplay](https://github.com/Nitsuya/AADisplay)。主要兼容性来源 [Stashboy/AAPwned](https://github.com/Stashboy/AAPwned) 原名 Stashboy/AADisplay。原生操作栏、焦点和实体键参考 [ankittand0n/AADisplay](https://github.com/ankittand0n/AADisplay)。保留 AADisplay 名称、原包名、项目致谢和 [GNU GPL v3.0](LICENSE)。
- **最后完整继承的上游基线** 为 [c770d65](https://github.com/Stashboy/AAPwned/commit/c770d65c1338245dbd6ce1349d1a5243f802cfc1)（v0.23.6）。之后仅手工移植下表所列片段。后续比较从完整基线开始，核对上游最新 `main` 的实际差异并排除已移植片段。上游更名造成大量路径变化，不能按提交标题或版本号推断已合入范围。

| 上游提交 | 本仓库落点 | 已吸收的内容 |
| --- | --- | --- |
| [6a2817d4](https://github.com/Stashboy/AAPwned/commit/6a2817d4e7eb1e75cc658820ea863056ac4cb419) | `51cb254` | AA 17.8 车载 SDK 自动打开、自适应虚拟屏 DPI、移除 Presentation 标志。 |
| [de7c9b09](https://github.com/Stashboy/AAPwned/commit/de7c9b09806970f3acb4eab7bc6c98388d7fda27) | `52b8284` | AA 18.1 的 LayoutInfo 和 DisplayParams 构造器兼容，以及各 Hook 的解析、安装失败隔离。 |

2027-01-02 已核对上游至 [`3f28bf3`（v0.23.23）](https://github.com/Stashboy/AAPwned/blob/3f28bf38d38b91db03f702d3f714db527b1f2740/docs/CHANGELOG.md)。近期更新涉及自动打开、DPI 兼容、部分升级免重启、会话回收、内置桌面与侧栏，以及 Android 17 下的熄屏和任务回调修复。用户手动打开模块，使用非触屏车机，现有显示和实体键已通过实车复测。**本轮决定不移植上游更新。**

优先逐项审查 AA 兼容、会话与 Surface 生命周期、输入、配置读取和稳定性修复。记录来源 SHA、实际移植片段、未采用项和验证范围。保留以下定制选择，改变交互前先核实用户需求。

- 保留 AA 原生导航，不强制纵向栏、不替换麦克风入口。`CloseLauncherDashboard` 默认为 false，设置页会迁移旧值并在保存时写回 false。旧栏代码受配置控制。上游 `2cc6fa12` 的默认行为已有对应实现。
- 不引入 Waze 或 Google Maps 禁用功能。设置页在有 Root 权限时恢复旧版曾禁用的组件，清理旧偏好和全局标志。迁移代码要与主动禁用功能区分。
- 保留自由填写包名或组件、独立自动打开、中文主页、任意非负整数秒延迟和创建前、销毁后命令。不要捆绑引入桌面应用限制、自动回退、固定延迟档位、上游关闭流程或改包名。
