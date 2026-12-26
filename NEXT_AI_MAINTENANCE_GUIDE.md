# AADisplay 后续 AI 维护与上游同步指导手册

> 更新日期：2026-12-26（Asia/Taipei）
>
> 交接对象：负责维护 azip52/AADisplay 的 AI。
>
> r13 改造基线为 `546bfbab831608d4790ce97d0641170b97fb8e31`，对应 r12。
>
> 本文件记录产品约束、代码现状、同步边界和验证证据。开始新任务前，完整阅读本文件及 AGENTS.md，并重新核对远程 master、源码、提交记录和 Actions。用户最新要求优先；文档与代码存在差异时，应说明差异，不能把快照当成实时状态。

## 1. 项目身份与维护目标

- 目标仓库：[azip52/AADisplay](https://github.com/azip52/AADisplay)。
- 原作者与原项目：[Nitsuya/AADisplay](https://github.com/Nitsuya/AADisplay)。
- 兼容性主要参考：[Stashboy/AAPwned](https://github.com/Stashboy/AAPwned)。上游已从 Stashboy/AADisplay 更名；本仓库没有跟随其应用更名和包名迁移。
- 原生 AA 操作栏、焦点和按键的重要参考：[ankittand0n/AADisplay](https://github.com/ankittand0n/AADisplay)。
- 曾比较 [mohdafix/AADisplay](https://github.com/mohdafix/AADisplay)，没有采用其纵向侧栏方案。
- 本定制版本保留 **Powered by Codex** 和原项目致谢。

维护目标：选择性吸收新版 Android Auto 的兼容、显示生命周期、输入、配置读取与工程稳定性改进，同时保留本仓库的产品行为。不能直接合并整个 Stashboy 分支，也不能只凭提交标题判断是否适合移植。

## 2. 当前版本、分支和授权

| 项目 | 已核对状态 |
|---|---|
| 应用名称 | AADisplay |
| applicationId / namespace | io.github.nitsuya.aa.display |
| versionName | 0.23#18.1-r13.4 |
| versionCode | 3023 |
| compileSdk / targetSdk | 36 / 36 |
| minSdk | 31（Android 12） |
| 分支 | 仅保留 master |
| 构建 | GitHub Actions，JDK 17，同时产出 Debug 与 Release/R8 APK |
| 分发 | Actions artifacts；不单独维护 GitHub Releases |
| 版本说明 | CHANGELOG.md；不保留独立 RELEASE_NOTES_* 文件 |

用户于 2026-11-02 明确授权：**后续新代码直接提交到 master，无需另建分支或 PR，也无需为常规提交再次请求授权。** 此约定已写入根目录 AGENTS.md。

执行时：

1. 先核对远程 master，检查工作区；不得覆盖用户尚未提交的修改。
2. 按用户任务完成实现与适当检查，直接提交到 master。
3. 使用普通快进推送，或带预期旧 SHA 的 ref 更新；不强制覆盖远程历史。
4. 推送后等待 Actions 结束，报告提交、构建结果和产物。
5. 不新增工作分支。原 PR #1 已合并，codex/aa178-display-compat 已删除。
6. 不把本次分支清理授权扩大为自动删除以后他人新建且包含未合入工作的分支。
7. 创建 Release、改变签名或更改 GitHub 设置，应按具体任务与已有授权执行，不从普通代码维护推导出无限范围授权。

纯文档整理不递增 APK 版本号；功能版本发布同步更新 versionName、versionCode、README 与 CHANGELOG。

## 3. 上游基线与已完成的定制

### 3.1 完整基线与部分移植必须分开

- 完整继承的 Stashboy 基线：`c770d65c1338245dbd6ce1349d1a5243f802cfc1`。
- 基线标题：release: v0.23.6 Android Auto 17.2 display hardening。
- 此后从 `6a2817d4e7eb1e75cc658820ea863056ac4cb419` 手工移植三项改动，形成定制提交 `51cb254`：
  1. AA 17.8 Auto Open 改用车载 SDK 启动路径。
  2. 自适应虚拟屏密度。
  3. 移除虚拟屏 PRESENTATION 标志。
- **没有整体同步到 6a2817d4，更没有整体同步到上游最新 main。** 后续审查仍须从完整基线比较，并排除已部分移植的代码片段，不能把上述三项重复移植。

### 3.2 本仓库提交追溯

| 提交 | 内容 |
|---|---|
| a68bc47 | 定制启动流程与实体按键，恢复自由配置 |
| eab7dfe | 加固真实包名任务追踪、旋钮和旧状态迁移等 |
| 0a23703 | 恢复原生 AA 导航与普通返回键注入 |
| 95189f1 | 恢复独立 Auto Open、中文设置与状态配色 |
| 78643a4 | 完善兼容性说明和项目致谢 |
| 05c1499 | 简化兼容性文档 |
| 51cb254 | 选择性移植 AA 17.8 启动和显示三项改动 |
| b3eb97b | 修复 CI 安装旧 Android SDK tools 包失败 |
| d6e879d | 记录用户授权的直接提交 master 约定 |
| 52b8284 | 移植上游 AA 18.1 三项兼容改动，恢复输入法回退手机主屏 |
| 08659f1 | r10 手机预览避让键盘，作为历史行为保留记录 |
| ad23bb7 | r11 手机预览加入缩放与拖动并改为固定默认位置 |

前六个定制提交相对完整基线涉及 24 个文件，新增 511 行、删除 1626 行；这包含代码、布局和文档，仅供历史追溯，不是后续任务的变更量。

### 3.3 已查看的上游提交及纳入边界

r12 收尾时已重查 Stashboy/AAPwned，main 仍为 `de7c9b09806970f3acb4eab7bc6c98388d7fda27`（v0.23.18）。本轮完成其中三项兼容修复的选择性移植，完整共同基线保持 `c770d65`。下表记录逐项处理情况。

| 上游提交 | 内容与本仓库状态 |
|---|---|
| 6a2817d4 / v0.23.11 | 仅纳入上述三项启动/显示代码；其他改动未整体合入 |
| fd97e806 / v0.23.12 | 麦克风槽位覆盖为 AADisplay Home；未纳入 |
| 6c116c5c / v0.23.13 | 会话关闭开关、销毁后返回 AA 启动器、悬浮控制器交互等；未纳入 |
| 117d5167 / v0.23.14 | AAPwned 更名及全项目包名迁移；未纳入 |
| 4d5c992d | 上游更名迁移文档；未纳入 |
| 7256dce8 / v0.23.15 | 修复上游更名漏改 xposed_init，并重新加入 Waze 控制；未纳入 |
| cde71802 / v0.23.16 | Waze 拦截机制精简与相关性能优化；未纳入 |
| 2cc6fa12 / v0.23.17 | 默认关闭 CloseLauncherDashboard，恢复原生 AA Home → Dashboard；本仓库已有等效默认值和旧配置迁移 |
| de7c9b09 / v0.23.18 | 已移植 LayoutInfo、DisplayParams 构造器兼容和逐 hook 失败隔离；本仓库只安装解析成功的 hook。完整上游基线仍为 `c770d65` |

上游的 17.3～17.6 候选版本记录被汇总在 6a2817d4 中，不能按版本标题推断存在多次新的 hook 修复。是否适用应检查实际差异。

未纳入的交互变化不等同于未来永久禁止：例如“虚拟屏销毁后退出失效画面”可单独评估为稳定性修复，但不能连带改变关闭按钮或其他产品语义。

## 4. 必须保留的产品行为

### 4.1 任意包名或显式组件启动

主页“默认启动包名”允许自由输入：

```text
com.example.app
com.example.app/.MainActivity
```

- 仅填包名时，system_server 通过 PackageManager.getLaunchIntentForPackage 取得完整 Intent，保留系统选择的动作、类别、组件和标志。不能只取组件再用空数据的 ACTION_VIEW 启动。
- 显式组件通过 getActivityInfo 校验，使用 ACTION_MAIN 定向启动。两条路径均在 Intent 副本上追加 NEW_TASK 和 displayId，保留指定显示器与用户。
- 设置页只做语法校验，不因 Android 包可见性限制导致查不到包就拒绝保存。
- 解析失败记录日志，不自动回退手机桌面，不恢复 Launcher 下拉列表或“必须安装第二桌面”等限制。
- 打开车机 AADisplay 后，虚拟屏显示用户配置的应用。

AaVirtualDisplayAdapter 保存原始输入 mLauncherSpec，启动时解析目标。startLauncher() 供首次创建虚拟屏和独立主页键使用，只查询当前虚拟屏上仍有活动的任务。先检查入口、根页面和顶部组件。仅按包名配置时，也能复用根页面和顶部均属于该包的任务。若任务移除或无法置前，则重新启动目标。不要把组件字符串当作包名，也不要恢复按包强停或按 Home、Back 后主动清理 PiP 的旧逻辑。

Pixel 11 Pro XL（Android 17）上，VLC 3.7.2 的入口为 org.videolan.vlc/.StartActivity。r13.3 在 DHU 中用空数据 ACTION_VIEW 启动后，入口主动结束且没有后续页面。保持组件、用户、附加参数和虚拟屏不变，仅改成 ACTION_MAIN，287 ms 后进入 .gui.MainActivity。后者未导出，回归应分别填写包名和 .StartActivity 组件。

### 4.2 原生 AA 操作栏与焦点

- CloseLauncherDashboard 默认 false，设置保存时继续写入 false。
- MainActivity.disableLegacyCustomAaRail() 迁移旧配置为 false。
- AaUiHook 仅在旧配置明确为 true 时安装遗留的 layout/facet bar/click hooks。
- 正常配置保留 AA 自己的栏布局选择和焦点图，不无条件覆盖 canonical vertical rail。
- 未纳入麦克风槽位覆盖 Home 按钮。

遗留侧栏源码仍在仓库中；存在代码不代表正常配置会启用。彻底删除前应核查调用链与兼容用途。

### 4.3 实体键与旋钮

- DPAD_CENTER / Enter：向虚拟屏注入 DPAD_CENTER。
- 上下左右及 SYSTEM_NAVIGATION_*：交给 super.onKeyDown()，允许焦点移动到 AA 原生栏。
- Back：向虚拟屏注入普通 KeyEvent，source 为 SOURCE_KEYBOARD。
- 不恢复 FLAG_FROM_SYSTEM | FLAG_VIRTUAL_HARD_KEY；该组合曾在用户车机上导致返回键失效。
- 旋钮接收 ACTION_SCROLL，优先 AXIS_SCROLL，兼容 AXIS_VSCROLL。
- 正值 → DPAD_DOWN；负值 → DPAD_UP；根据幅度生成步数，每次最多 20 步。
- 用户接受长按表现为连续短按，不必额外引入复杂状态机。
- 实体输入的历史实车结论仅针对用户自己的车机。不同 OEM 方向不一致时，优先考虑可配置反转，不统一颠倒默认方向。

### 4.4 Auto Open：当前已改用车载 SDK

- 主页开关在默认启动包名上方，默认关闭。
- hookAutoOpen() 仍 hook LayoutInfo 构造，延迟约 1 秒，10 秒去抖。
- 启动流程为 Car.createCar() → connect() → getGmsCarFirstPartyManager() → startCarAaDisplay() → CarFirstPartyManager.startCarActivity()，Intent 指向模块自己的 AaActivityService。
- 连接回调中启动失败会记录日志、重置去抖时间；完成后尝试 disconnect()。
- Auto Open 独立于遗留侧栏开关及其视图资源，不依赖 Waze、Maps 或手机 Launcher。
- **不再调用 CarSystemUiControllerService.a(Intent)**。旧手册中的该调用是历史实现，不能恢复。
- 进入 AADisplay 后，再由虚拟屏流程启动用户配置应用。

仍需注意：LayoutInfo 的字符串/构造形状解析可能随 AA 变化；AACarUtil 获取 SDK 管理器时仍反射访问包装对象的 a 字段。更换启动路径不代表完全消除了所有内部 API 风险。

### 4.5 当前显示参数行为

- 按 TextureView 实际区域计算基础尺寸。默认开启 EnhancePreview，横屏源宽度在原始宽度与其 1.5 倍之间，向手机短边靠齐。源高度与基础 DPI 同比取整。TextureView 与镜像均通过局部坐标独立逆映射。
- VirtualDisplayDpi > 50 时使用手动配置；否则按短边计算：
  `max(1, 短边像素 × 160 / 600)`，整数除法。
- 例：720×480 → 128 dpi；1920×720 → 192 dpi；1920×1080 → 288 dpi。
- 当前主页没有手动密度输入项；底层配置键仍存在。
- AndroidAutoDpi 与 VirtualDisplayDpi 是不同配置，分别涉及 AA 自身与虚拟屏。
- 创建虚拟屏已移除 PRESENTATION，保留 PUBLIC、SECURE、OWN_CONTENT_ONLY 等其他标志。
- r13.1 将车机触摸事件复制后交给主线程串行队列，并在调度前后验证会话。不能直接从来电 Binder 线程转发触摸，r13 初版在 OnePlus NE2213 上出现了 INJECT_EVENTS 拒绝。
- r13 将显示参数、代次和倒计时集中到服务。同一视图只提交新尺寸或新 Surface，连接时采用最新有效参数，旧视图不可解绑新输出。接口变化后必须重启。
- OnePlus NE2213 的 AA 编码记录为 800×480，底栏 80，历史缓存中有 800×400 / 106 dpi。用于 DHU 复现的高清目标为 1080×540 / 143 dpi，不能把 106 当作车机面板密度。

Android 17（API 37）的 IWindowManager 已移除 setShouldShowSystemDecors。r13.4 仅在 API 36 及以下调用它，创建虚拟屏时不请求系统装饰标志。输入法、锁屏和系统装饰各自隔离错误，并独立回读输入法策略。

r9 创建虚拟屏时显式请求 `DISPLAY_IME_POLICY_FALLBACK_DISPLAY`，把软键盘交给手机主屏，输入目标仍是虚拟屏应用。创建日志记录请求值与系统实际生效值，便于排查 ROM 或强制外接屏桌面模式的差异。用户确认 r9 键盘回退、r10 预览避让和 r11 固定预览操控测试通过，并在 Android Auto 18.2 上确认 r12 的顶栏拖动与缩放功能正常。

从 r13.2 起，手机侧栏用于进入预览，画面下方保留一个独立的圆形主页键，执行 `startLauncher()`。主页键与画面间距 10 dp，按可见画面居中，放大到超高时向上平移即可触及。背景单指移动，双指缩放，长按复位，轻点收起。画面内起手交给应用。手机侧栏的返回键、多任务键和手机端任务面板已移除，车机端保留最近任务与按键处理。

### 4.6 自定义销毁秒数与 Shell

主页直接显示：任意非负整数秒销毁延迟（默认 180，0 为立即）、创建虚拟屏前执行、销毁虚拟屏后执行；命令支持多行 Root Shell。

释放顺序必须保持：显示资源和窗口释放 → 显示 ID/密度等状态重置 → destroyVirtualDisplayAfter() → 最后解绑 ShellManager。名称为 After 的命令必须发生在实际释放之后。

销毁使用 DESTROY_CONTENT_ON_REMOVAL，由系统清理仍在该显示器的内容。禁止根据全局任务监听记录强停整个包。

### 4.7 中文界面、配置与旧状态迁移

主页与提示保持中文；激活/警告/错误状态图标和文字使用日夜主题高对比颜色；GitHub 菜单指向 azip52/AADisplay。

旧 Waze/Google Maps 禁用功能已移除：包括设置、管理器、专用 WazeHook、入口与 Waze 作用域。MainActivity 中保留旧状态恢复代码，必要时重新启用曾被禁用的组件、重置全局标志并移除旧偏好。这是兼容迁移，不是恢复禁用功能；不要按关键词机械删除。

## 5. 上游吸收与排除规则

适合逐项审查吸收：

- AA 新版本类、方法、资源和构造函数解析。
- TextureView / Surface 绑定、重连、尺寸变化、VirtualDisplay 创建防重与回收。
- Binder / PackageManager 异常保护、IME、触控、配置可读性。
- 无产品语义变化的线程安全、性能、日志和空值保护。
- 有必要且能验证的构建工具与依赖更新。

未经用户明确改变需求，不引入：

- Waze/Google Maps 禁用或强制修改它们组件状态的功能。
- 手机 Launcher 查询限定、自动回退或仅允许桌面列表选取。
- 强制纵向栏、替换原生底栏或麦克风入口。
- 固定销毁档位、删除创建前/销毁后命令、将设置移入二级页面。
- 把 Auto Open 与侧栏或导航应用控制绑定。
- AAPwned 品牌、包名迁移，或与用户未选择的新交互捆绑移植。

## 6. 关键源码地图

下列 Java/Kotlin 路径均位于 aa-display/src/main/java/io/github/nitsuya/aa/display/：

| 路径（相对上述目录） | 重点 |
|---|---|
| ui/aa/AaDisplayActivity.java | 实体键、方向焦点、旋钮 |
| ui/aa/AaVirtualDisplayAdapter.kt | 启动 Intent、任务复用、输入、显示标志、销毁顺序 |
| ui/aa/fragment/AaMainFragment.kt | TextureView、Surface、显示区域和自动密度 |
| xposed/CoreManagerService.kt | 连接所有权、创建防重、会话与销毁期限 |
| xposed/hook/aa/AaUiHook.kt | Auto Open、旧侧栏门控、圆角与解析 |
| xposed/hook/aa/AaDpiHook.kt | AA 自身显示密度 hook |
| util/AACarUtil.kt | 车载 SDK 管理器与启动工具 |
| ui/main/MainActivity.kt | 中文主页、校验、保存、旧状态迁移 |
| ui/window/DisplayWindow.kt | 手机侧栏与窗口可见性、倒计时显示 |
| ui/window/MirrorPreview.kt | 镜像挂载、独立主页键、背景手势和按帧布局 |
| display/DisplayModel.kt、Touch.kt | 源尺寸、预览几何、代次、倒计时及触摸转换 |
| util/AADisplayConfig.kt | 配置键、默认值 |
| util/SharedPreferencesAccess.kt | Hook 可读配置 |
| service/ShellManagerService.kt | Root Shell 执行 |
| xposed/XposedInit.kt 与 xposed/hook/aa/ | 作用进程、hook 加载 |

另需按任务阅读：activity_main.xml、strings.xml、values/colors.xml、values-night/colors.xml、AndroidManifest.xml、values/arrays.xml、aa-display/build.gradle.kts、.github/workflows/build.yml、README.md、CHANGELOG.md、AGENTS.md。

当前 xposed_scope：

```text
android
com.google.android.projection.gearhead
com.autonavi.amapauto
com.ss.squarehome2
```

后两个包来自历史实现，无调用链和实车证据时不要武断删除。

## 7. 每次维护的流程

1. 完整阅读本手册、AGENTS.md、README、CHANGELOG；核对 master 最新 SHA、分支列表、工作区和 Actions。
2. 获取上游最新 main，记录比较范围。Stashboy 远程地址使用 https://github.com/Stashboy/AAPwned.git；已有 remote 直接 fetch 或更新 URL，不重复添加。
3. 从完整基线 c770d65 比较；同时结合部分移植清单和当前代码去重。以后只有确认某提交全部适用改动已处理，才能相应推进完整审查基线。
4. 逐提交分类：直接吸收、手工移植、排除或暂缓。记录来源 SHA、解决的问题、涉及文件、产品行为影响与理由。
5. 按用户当前任务实施。用户只要求审查时先汇报；已经授权实现时继续完成，不为日常实现和直接提交 master 反复请求确认。
6. 小批量修改并完成适当检查，不混入无关上游功能。
7. 直接提交 master，等待 Actions，报告证据与未验证范围。更新部分移植记录，避免下次重复处理。

基本只读比较：

```powershell
git fetch origin --prune
git fetch stashboy --tags
git log --oneline c770d65..stashboy/main
git diff --stat c770d65...stashboy/main
git diff c770d65...stashboy/main -- aa-display/src .github aa-display/build.gradle.kts
```

Windows 环境若 Git 默认 schannel 报 SEC_E_NO_CREDENTIALS，可对当次命令使用 `-c http.sslBackend=openssl`；确有需要时再使用本机已配置代理。不要关闭 TLS 校验，也不要将机器代理地址写入项目配置。Git 写操作凭据不可用时，可使用已连接的 GitHub 工具，不输出凭据。

## 8. 检查、构建与产物

静态检查：

```powershell
git diff --check
rg -n "Waze|GoogleMaps|DisableWaze|DisableGoogle|queryIntentActivities|FLAG_VIRTUAL_HARD_KEY|sys_ui_layout_canonical_vertical_rail" aa-display/src
```

每个命中结合上下文判断。重点核对：启动目标与任务复用、资源释放顺序、方向/返回/确认/旋钮路由、独立 Auto Open、旧侧栏门控、配置可读性、主页默认值、失败隔离和显示重连。

当前 CI：

- actions/checkout@v4、actions/setup-java@v4、android-actions/setup-android@v3、actions/upload-artifact@v4。
- JDK 17；API 36；build-tools 35.0.0。
- setup-android 显式设置 `packages: platform-tools`；不要去掉，否则 action 默认请求的旧 tools 包曾导致 SDK 准备失败。
- 命令：`./gradlew :aa-display:assembleDebug :aa-display:assembleRelease --stacktrace`。
- artifact 名称：`aa-display-debug`、`aa-display-release`。
- APK 名称：aa-display-0.23-18.1-r13.4.apk（Debug 与 Release 在各自产物中）。
- 下载页：[主分支工作流](https://github.com/azip52/AADisplay/actions/workflows/build.yml?query=branch%3Amaster)。

本地无可用 JDK/SDK 时如实说明，并使用 Actions 完成编译验证。文档变更会触发现有工作流；不为一次文档整理擅改触发规则。

签名按当前 build.gradle.kts 判断：KEY_ANDROID 存在时选择 release keystore，否则回退 Debug 签名。历史曾未配置稳定签名，不能未经检查就断言当前 Secret 状态。不同构建能否覆盖安装应核对实际签名；不要上传私钥。非阻断 action/Node 弃用警告按需处理，不盲目升级全部构建工具。

## 9. 已有验证证据与边界

| 范围 | 证据或状态 |
|---|---|
| 17.2 历史产品行为 | 原交接记录为用户车机已验证；实体输入结论仅适用于该车机 |
| r7 构建 | [30700606271](https://github.com/azip52/AADisplay/actions/runs/30700606271) 成功 |
| r8 主分支构建 | [41400925466](https://github.com/azip52/AADisplay/actions/runs/41400925466) 成功，head 为 d6e879d；Debug 与 Release 均上传 |
| r8 代码检查 | diff --check、三个源码变更及定制约束复查；五组密度数值样例核对，不等同于运行测试 |
| r9 构建及设备测试 | [51526861669](https://github.com/azip52/AADisplay/actions/runs/51526861669) 成功；用户确认键盘回退通过 |
| r10 构建及设备测试 | [51531558966](https://github.com/azip52/AADisplay/actions/runs/51531558966) 成功；用户确认手机预览避让测试通过 |
| r11 构建及设备测试 | [51534557849](https://github.com/azip52/AADisplay/actions/runs/51534557849) 重试成功；用户确认固定预览、缩放和独立移动按钮测试通过 |
| r12 构建及实车测试 | 提交 `238f864` 的 [构建 51537269752](https://github.com/azip52/AADisplay/actions/runs/51537269752) 成功；用户报告 Android Auto `18.2` 上的手机预览顶栏拖动和缩放功能正常 |
| r13 构建与 DHU | [51926807842](https://github.com/azip52/AADisplay/actions/runs/51926807842) 成功，DHU 发现车机触摸被拒绝，后续由 r13.1 修复 |
| r13.1 构建与 DHU | [51928114545](https://github.com/azip52/AADisplay/actions/runs/51928114545) 成功。OnePlus NE2213、Android 16、AA 18.2 下验证 480p 与 720p 分屏、车机触摸与返回、手机手势、中文输入、重连与延迟销毁。静态设置页适宽时，手机画面与 1080×540 源图 RGB 一致。AA 自带仪表盘曾提示地图加载异常 |
| r13.2 与 DHU | [51929775646](https://github.com/azip52/AADisplay/actions/runs/51929775646) 成功。480p 的独立主页键、手势、键盘和清晰度通过，跨分辨率重连后重开预览触发系统合成异常，勿安装此构建 |
| r13.3 与 DHU | [51931117910](https://github.com/azip52/AADisplay/actions/runs/51931117910) 成功。OnePlus NE2213 的两轮 480p 与 720p 分屏往返均保留会话，镜像挂在主屏，未再观察到图层循环。Pixel 11 Pro XL 后续暴露 VLC 入口退出和系统装饰接口缺失 |
| 专项实车回归 | Auto Open、原生布局切换、DPI 和重连的完整回归仍待确认 |
| 上游 DHU/设备记录 | 仅为上游证据，不能替代本仓库在用户车机上的测试 |

表中记录的是对应版本当时的构建和设备反馈。当前 APK 与构建结果以 [master 工作流](https://github.com/azip52/AADisplay/actions/workflows/build.yml?query=branch%3Amaster) 中对应提交为准。

### r13.3 窗口隔离

r13.2 在 OnePlus 上从 480p 快速重连到 720p 后复用显示器 22，打开预览时，布局使用了虚拟屏的几何尺寸。SurfaceFlinger 报 `Cycle detected in LayerHierarchy::traverse`，系统界面重启。禁止把虚拟屏的镜像挂到自身。

手机和方向控制窗口使用独立的 `createWindowContext(display, TYPE_APPLICATION_OVERLAY, null)`。每个 View 和对应 WindowManager 必须共用该窗口的上下文，禁止把系统全局 Context 交给虚拟屏方向视图。仅在实际挂载 View 和其上下文均为屏 0、源屏大于 0 时创建镜像。已删除旧 AIDL 的 addMirror 和 removeMirror，更新后必须重启。复测时在两种尺寸间往返，断开前保持预览打开，重连后再次打开，核对日志中的 `host=0 context=0` 以及原会话超时后是否仍可操作。

## 10. 实车回归清单

记录 AA 精确版本、手机 Android/API、LSPosed、车机型号、模块版本和提交。启用作用域并重启必要进程；设置可能被 Xposed/AA 缓存。

- 启动：Auto Open 开/关；普通包名、显式组件；语法正确但不存在的目标只记录失败、不回退桌面。
- 显示：连接、断开、快速重连、亮灭屏、尺寸或方向变化；无黑屏、重复显示与崩溃。
- 导航：AA 原生栏和焦点可达；返回作用于虚拟屏应用；确认等同 DPAD_CENTER；旋钮双向和步数正常。
- 销毁：0 秒和自定义秒数；用无害标记日志验证创建前/销毁后命令顺序；不误杀配置应用和主屏前台应用。
- 输入法：完整销毁并重建虚拟屏，在车机应用内点开文本框，确认软键盘出现在手机主屏，文字仍输入车机应用。
- 手机预览检查全幅、平移、缩放、长按复位、点击收起、应用内双指与 IME，确认画面下方只有一个独立主页键，点击能在虚拟屏启动默认应用。侧栏不应再有返回、主页和多任务键。
- 配置：重启后保存有效；日夜激活状态可读；模块/系统加载版本显示准确。
- 显示参数：实际生效宽高和密度符合当前配置；完整销毁后重建再比较不同配置，分别记录原生和增强模式的渲染尺寸及输入坐标。
- 文档：APK、README、CHANGELOG 与验证结论一致。

保存必要的 logcat、截图或短视频、Actions URL、测试矩阵及未验证项。没有设备时明确写“待实车验证”，不虚构测试。

## 11. 后续风险与维护注意

1. LayoutInfo 解析仍与 Auto Open 安装有关；考虑按实际需要改进解析和失败隔离。
2. 车载 SDK 管理器获取仍有反射字段依赖，需要随 AA 更新复查。
3. 旧侧栏与旧地图状态迁移源码有明确门控或兼容用途，不能机械删除。
4. OEM 实体键/旋钮差异不能用其他设备的推测代替用户实车结论。
5. 配置可见性与进程缓存会影响保存、生效判断。
6. 稳定签名和 action 运行时需持续维护，但只有当前证据支持时才改动。
7. 上游更名后大批路径变化可能掩盖真正的功能差异；本仓库继续使用原包名。
8. 后续上游提交需查看实际差异，并在移植前按已有代码和部分移植清单去重。

## 12. 交付汇报与下个 AI 的启动提示

每轮维护说明：来源提交及具体移植片段、仍未纳入项、修改文件和行为、本地/CI/实车分别完成了什么、master 提交 SHA、Actions 链接、artifact 名称与剩余验证项。

可直接交给下一位 AI：

```text
请先逐字完整阅读根目录 NEXT_AI_MAINTENANCE_GUIDE.md 和 AGENTS.md，再核对远程 master、README、CHANGELOG、源码、最新 Actions 与上游提交。

目标是维护 azip52/AADisplay 的定制行为，选择性吸收 Stashboy/AAPwned 的兼容与稳定性改进。完整上游基线仍为 c770d65。6a2817d4 已移植 AA 17.8 车载 SDK 自动打开、自适应虚拟屏密度和移除 PRESENTATION；de7c9b0 已移植 AA 18.1 的 LayoutInfo、DisplayParams 和逐 hook 失败隔离。

保留任意包名/显式组件启动、原生 AA 导航、现有实体输入、独立 Auto Open、自定义销毁秒数、创建前/销毁后 Shell 与中文主页。不要引入地图应用禁用、Launcher 限定或回退、强制侧栏、麦克风替换、固定延迟或上游包名迁移。

根据用户当前请求决定仅审查还是实施。已经授权的实现直接提交 master，不另建分支或 PR，不反复请求常规推送授权；核对远程 SHA，不强制覆盖历史。逐提交检查、记录部分移植边界，完成适当检查并等待 Actions。明确区分编译通过和实车通过。
```

---

维护原则：**跟进 Stashboy 的兼容能力，同时守住用户已经确定的产品行为。**
