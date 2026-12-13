# OpenHC 威马 EX5 测试版

基于 [LinkeZhang/OpenHC 0.3.3-android6](https://github.com/LinkeZhang/OpenHC/releases/tag/v-0.3.3-android6-v403)，面向 2019 款 EX5 的 Android 6.0.1 车机。应用名为「OpenHC 威马 EX5」，包名为 `io.github.gcbond.openhc.wmex5`，可与 WePlay 和原版 OpenHC 分开安装。

## 连接与输出

- **无线**新安装默认 Wi-Fi 直连。无已连接的 5 GHz 网络且硬件支持时优先申请 44 信道，失败后尝试其他信道。车机启动时最多等待 Wi-Fi 开启 12 秒，开启后继续建组。诊断日志记录首次观察到组客户端的耗时。
- **主屏**固定竖屏。EX5 的 1080×1920 主屏在全屏模式下默认协商 640×1152、30 帧。H.264 画布按 16 像素对齐，主屏补齐对齐带来的少量比例差。触摸按实际显示区域映射到手机协商的坐标范围。OpenHC 自身控件和字号放大 30%。「设置 → 画面」可调整 HiCar 界面大小（默认 150%）、主屏分辨率、帧率和全屏模式，重新连接后生效。
- **音频**默认用原车蓝牙。先在手机连接原车的媒体蓝牙，在车机选「蓝牙音乐」。这个模式关闭 HiCar 扬声器和车机麦克风的声明，实际出声取决于手机的媒体路由。若手机未把声音送到 A2DP，可在「设置 → 声音 → 音频输出」改选「HiCar 音频」并重新连接。
- **仪表**仪表导航默认开启，优先选择 1920×480 的 HDMI 副屏。Android 6.0 在系统允许悬浮窗后优先使用仪表上层窗口。支持读取 [HiCar 导航元数据](https://developer.huawei.com/consumer/cn/doc/HiCar-References/app-metadata-navigation-0000001382773346/) 的转向、距离、道路名及常见车道代码。收到授权和导航更新时在副屏居中显示卡片。导航结束、数据 15 秒未更新、断开连接或退到后台时清屏。日志记录副屏、窗口类型、手机对导航申请的应答和是否下发指引。车道字段取决于手机地图，公开导航报文没有红绿灯状态或倒计时字段。

### Android 6 主屏恢复

切到车机桌面后，OpenHC 释放主屏解码器，继续接收并缓存最近一个关键帧开始的压缩视频。重新打开时，解码器直接绑定主屏并恢复最近的画面。缓存超限、数据不完整时，需要等手机发送下一个关键帧。

停车时可分别在 HiCar 首页和地图画面测试。先切到车机桌面，再点 OpenHC 图标，检查四边是否完整、底部栏左右两端是否能准确点击。若仍有异常，请保留连接，从「设置 → 诊断」导出日志，记录切回前台的时间和主屏分辨率设置。

## 停车测试

1. 打开「设置 → 画面」，确认「EX5 仪表导航」已开启且「仪表副屏」为自动。点击「测试仪表显示」，确认仪表显示标为测试的箭头和距离。若原厂界面盖住测试卡片，点「允许仪表悬浮窗」后再试。
2. 重新连接 HiCar，按手机提示授权后开始导航。检查转向、距离和道路名。地图提供支持的车道代码时检查车道显示。结束导航后确认卡片消失。真实导航没有显示时，保持手机连接，在「设置 → 画面」查看「手机导航数据」，并从「设置 → 诊断」导出日志。

公开的 HiCar 导航元数据是手机下发的 517 报文。鸿蒙 3.x/4.x 不开放该数据，高德地图的转向图片、距离和下一道路名列在鸿蒙 6.x 及以上的支持表里。参见[华为 HiCar 应用元数据指南](https://developer.huawei.com/consumer/cn/doc/HiCar-Guides/app-metadata-0000001389224725/)和[导航元数据字段](https://developer.huawei.com/consumer/cn/doc/HiCar-References/app-metadata-navigation-0000001382773346/)。
3. 在原车蓝牙音源验证音乐、导航播报及重新连接。若蓝牙未出声，检查手机的媒体输出选择，或用 HiCar 音频模式复测。连接失败时可从「设置 → 诊断」导出日志。

## 在线更新

打开「设置 → 软件更新 → 检查更新」。弹出的页面默认显示线上最新版、APK 信息和更新说明。在同一页用「选择版本」查看其他 Release 并安装。Android 6 车机上，选择旧版本时会向系统安装器发起覆盖安装请求，由车机系统确认和处理。

检查版本或下载安装包时，可以点「取消」或按返回键退出。重新打开会重新检查版本。安装请求提交给系统后，请在系统安装界面确认或取消。

在线更新读取 [OpenHC-WMEX5 的 GitHub Releases](https://github.com/naojiren/OpenHC-WMEX5/releases)。发布测试版时使用形如 `v0.3.3-wmex5-test12` 的标签，附件命名为 `OpenHC-WMEX5-0.3.3-test12-armv7.apk`，并沿用车机上现有安装的包名和签名。版本号递增时，APK 的 `versionCode` 也需要递增。

## 构建

需要 JDK 17、Android SDK 36。Windows 下运行：

```powershell
.\gradlew.bat check assembleDebug -x :tools:desktop:test
```

附带桌面工具的测试需要 POSIX 文件权限，可在 Linux 上用 `./gradlew check assembleDebug` 一起跑。

手机配对需要 [项目文档要求的连接参数](https://github.com/LinkeZhang/OpenHC/tree/v-0.3.3-android6-v403#构建)。把获准使用的 `openhc-identity.json` 放在独立目录，通过 `OPENHC_IDENTITY_DIR` 指定目录再构建。未配置时，APK 可打开设置，首页会提示缺少配对参数。
