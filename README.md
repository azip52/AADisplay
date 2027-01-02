# AADisplay v18.2-2

[![构建状态](https://img.shields.io/github/actions/workflow/status/azip52/AADisplay/build.yml?branch=master&label=Build%20AADisplay&logo=github)](https://github.com/azip52/AADisplay/actions/workflows/build.yml?query=branch%3Amaster)
![Powered by GPT-6.3-Astra](https://img.shields.io/badge/Powered%20by-GPT--6.3--Astra-202938)
![Xposed Module](https://img.shields.io/badge/Xposed-Module-007ec6)
![Android Auto 18.2](https://img.shields.io/badge/Android%20Auto-18.2-4285f4?logo=androidauto&logoColor=white)
![Android 12 及以上](https://img.shields.io/badge/Android-12%2B%20%28API%2031%2B%29-3c9b44?logo=android)
![Android SDK target 36](https://img.shields.io/badge/Android%20SDK-target%2036-82b600?logo=android)

> **由 GPT-6.3-Astra 重构开发**
>
> APK 仅通过 GitHub Actions 分发。**[查看 v18.2-2 构建](https://github.com/azip52/AADisplay/actions/workflows/build.yml?query=branch%3Amaster)** · [下载上一版 v18.2-1](https://github.com/azip52/AADisplay/actions/runs/52121829425)

在车机的 Android Auto 中打开 AADisplay，你选的手机应用就会在独立的虚拟屏上运行。车机保留 Android Auto 原生操作栏。需要输入文字时，可以在手机上打开同一画面的高清预览，直接用手机键盘输入。

**请在安全停车后设置和操作。**

v18.2-2 为手机桌面和 Android Auto 入口换用了白底蓝色图标。上一版修复了开始导航或从 Spotify 切回后车机只显示左上角的问题。下一曲、上一曲、播放和暂停交给 Android Auto 和播放器处理。虚拟屏没有可见焦点窗口时，模块会跳过返回、确认和旋钮输入。

## 安装前确认

- 手机需运行 **Android 12（API 31）或更高版本**，已安装 Android Auto，能正常连接车机。
- 本模块适配 **Android Auto 18.2**。此前开发测试使用 OnePlus NE2213（Android 16）和 Google Pixel 11 Pro XL（Android 17）。用户已在非触屏车机上验证 v18.2-1 的导航画面、媒体键和手机接手高德导航。其他系统、Android Auto 版本和车机的兼容性可能不同。
- 手机已取得 Root 权限，并安装支持传统 Xposed 模块的框架，如 LSPosed。
- 先在手机上安装并打开一次要用的应用，完成首次设置。部分应用可能不支持在虚拟屏上运行。

## 下载与启用

> [!IMPORTANT]
> **升级前先记下默认启动包名、开关、延迟时间和自定义命令。** 不同批次的 Actions 构建可能使用不同签名。可先尝试覆盖安装。如果系统因签名不一致拒绝安装，确认设置已备份再卸载旧版、安装新版并恢复设置。卸载会清除应用数据。

1. 登录 GitHub，在 [Actions 构建列表](https://github.com/azip52/AADisplay/actions/workflows/build.yml?query=branch%3Amaster) 打开标题含 `v18.2-2` 的构建。构建成功后，在页面下方的 **Artifacts（构建产物）** 中下载 **`aa-display-release`**，解压 ZIP 后安装 `aa-display-v18.2-2.apk`（版本码 3026）。
2. 在 Xposed 管理器中启用 **AADisplay**，确认已勾选 **系统框架**（`android`）和 **Android Auto**（`com.google.android.projection.gearhead`）两个作用域。
3. 打开手机上的 AADisplay，在「默认启动包名」填写目标应用的包名。例如要打开 VLC，填写 `org.videolan.vlc` 即可。想在连接后自动进入，可开启「自动打开」。点「保存设置」。
4. **重启手机**，让系统框架和 Android Auto 加载新版模块。再次打开设置页，确认显示「模块已激活」。
5. 连接车机，在 Android Auto 应用列表中打开 **AADisplay**。已开启「自动打开」时可跳过手动选择。

如果找不到下载入口，请确认已登录 GitHub。产物过期时，可从 [构建列表](https://github.com/azip52/AADisplay/actions/workflows/build.yml?query=branch%3Amaster) 选择较新的成功构建，下载前核对版本。排查问题时可选 `aa-display-debug`。

## 在手机上操作虚拟屏

点手机屏幕边缘的小把手展开侧栏，再点预览图标。**手指从画面内开始操作应用，从画面外的暗色背景开始调整预览。**

| 想做什么 | 怎么操作 |
| --- | --- |
| 操作应用 | 在画面内点击、滑动或用双指缩放应用内容。 |
| 移动预览 | 在暗色背景上单指拖动。 |
| 放大或缩小预览 | 在暗色背景上双指张开或捏合。 |
| 恢复初始大小和位置 | 长按暗色背景。 |
| 回到默认应用 | 点画面下方独立的圆形主页键。 |
| 输入文字 | 点虚拟屏里的输入框，用手机键盘输入。键盘挡住画面时，拖动背景上移。 |
| 收起预览 | 轻点暗色背景，车机上的应用继续运行。 |

## 常用设置

| 设置 | 使用方法 |
| --- | --- |
| 默认启动包名 | 推荐填写包名。也可以指定可启动的 Activity，例如 `org.videolan.vlc/.StartActivity`。 |
| 自动打开 | 默认关闭。开启后，Android Auto 界面初始化完成时自动进入 AADisplay。 |
| 高清手机预览 | 默认开启。低分辨率横屏会按手机宽度提高渲染精度，每边最高为原来的 1.5 倍。出现卡顿或显示异常时可关闭，保存后重新连接。 |
| 延迟销毁时间 | 默认 180 秒。断开后在倒计时内重连可接续原画面。填 `0` 立即关闭虚拟屏，也可在断开后点手机侧栏的倒计时提前结束。 |
| 创建虚拟屏前执行、销毁虚拟屏后执行 | 可选的 Root Shell 命令，每行一条。只填写自己了解的命令，需要 Root 权限时单独授权给 AADisplay。不使用时留空。 |

## 常见问题

**Root 权限显示「未授权」，模块能用吗？** 若顶部显示「模块已激活」，仍可使用虚拟屏和预览。需要 Root 权限的自定义命令要另行授权。若提示「模块未激活」或「模块版本不一致」，请核对作用域并重启手机。

**更换了默认应用，车机仍是原来的页面？** 快速重连会保留虚拟屏。保存设置并重新连接后，点预览下方的主页键，或等旧虚拟屏销毁后再连接。如果仍未打开，检查包名和启动入口，优先试用包名。

**能否用车机按键和旋钮？** 支持返回、方向、确认键和旋钮输入。方向键可将焦点移到原生操作栏，具体行为取决于车机和当前应用。

**手机打开高德后，车机只剩底栏？** 高德可能把正在运行的导航移到了手机主屏。此时可以继续用手机导航，模块不会自动把高德拉回车机。安全停车后，如需恢复车机画面，可在高德为默认应用时点手机预览下方的主页键。

## 参考项目与致谢

- [Nitsuya/AADisplay](https://github.com/Nitsuya/AADisplay) · 感谢原作者 Nitsuya 创建 AADisplay。
- [Stashboy/AAPwned](https://github.com/Stashboy/AAPwned) · 本仓库基于其 AADisplay 分支继续开发，沿用了 Android Auto 兼容和虚拟屏稳定性改进。
- [ankittand0n/AADisplay](https://github.com/ankittand0n/AADisplay) · 原生操作栏、焦点导航和实体按键处理参考。

## 许可证

[GNU GPL v3.0](LICENSE)
