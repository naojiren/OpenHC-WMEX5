# OpenHC 威马 EX5

把支持 HiCar 的华为或荣耀手机通过无线或 USB 连接到威马 EX5，在中控竖屏上操作地图、音乐等应用。适配目标为 **2019 款威马 EX5、Android 6.0.1、32 位 ARM 车机、1080 × 1920 竖屏**。

**[下载 Test15 车机安装包（11.1 MiB）](https://github.com/naojiren/OpenHC-WMEX5/releases/download/v0.3.3-wmex5-test15/OpenHC-WMEX5-0.3.3-test15-armv7.apk)** · [最新发布](https://github.com/naojiren/OpenHC-WMEX5/releases/latest) · [历史版本](https://github.com/naojiren/OpenHC-WMEX5/releases) · [反馈问题](https://github.com/naojiren/OpenHC-WMEX5/issues)

**Test15 针对从后台返回时出现绿边、画面不满屏的问题调整了解码器。** 在 Android 6 模拟器上，连续切换前后台、停留在静态首页后再打开、点击屏幕右下角均通过测试。原车硬件解码效果还需实车验证。

## 安装与连接

将 `OpenHC-WMEX5-0.3.3-test15-armv7.apk` 安装到**车机**。发布包已包含 HiCar 配对参数，首次打开时按提示授权。应用包名为 `io.github.gcbond.openhc.wmex5`，可与 WePlay、原版 OpenHC 共存。

### 无线连接

1. 打开车机的蓝牙和 Wi-Fi，手机开启蓝牙和 Wi-Fi。默认使用 Wi-Fi 直连，优先使用 5 GHz。
2. 在 OpenHC 首页点「开始连接」，用手机扫描车机上的二维码，按手机提示完成配对。
3. 下次可点「快速连接」连接上次使用的手机。需要自动回连时，在「设置 → 启动」里开启「自动连接手机」。

如果提示读不到蓝牙地址，在「设置 → 连接方式」里找到「车机蓝牙地址」，点「自动读取本机蓝牙地址」，对照车机系统信息核实。直连失败时也可在「无线方式」里选择「车机自带热点」，按提示填写热点信息。

### USB 连接

解锁手机并关闭手机的 USB 调试，用支持数据传输的线连接车机 USB 口。手机弹出连接提示后点「连接」，首次配对时输入车机显示的连接码。

### 音乐和导航播报

默认使用**原车蓝牙**。先让手机连上车机的媒体蓝牙，再把车机音源切到「蓝牙音乐」。若仍然无声，检查手机的媒体输出设备，或在「设置 → 声音（实验）→ 音频输出」选择「HiCar 音频」后重新连接。

## 中控画面

OpenHC 首页、设置项和按钮已放大 30%。连接后的地图和文字大小由「HiCar 界面大小」控制。在「设置 → 画面」修改下列选项后，重新连接 HiCar 生效。

| 设置项 | 默认值 | 怎么调 |
| --- | --- | --- |
| 主屏分辨率 | 60% | 全屏时默认接收 640 × 1152 视频，铺满 1080 × 1920 主屏。想提高清晰度可试 75% 或 100% |
| 画面流畅度（帧率） | 30 帧/秒 | 另有自动和 60 帧/秒。若画面卡顿，先用 60% 分辨率和 30 帧/秒 |
| HiCar 界面大小 | 150% | 地图标注或按钮偏小可调到 175%，想看更多内容可调到 125% 或 100% |
| 全屏显示 | 开启 | 原车底栏遮挡按钮时可关闭，给底栏留出空间 |

投屏支持多指触摸和地图双指缩放。Android 6 下切到车机桌面后，应用缓存最近一组视频帧。回到前台时重新绑定主屏并恢复画面，缓存不完整时会等待手机发来下一帧关键帧。

## 仪表导航（实验性）

仪表只显示导航卡片，主屏继续显示完整 HiCar 画面。应用优先选择 **1920 × 480 的 HDMI 副屏**。手机和地图提供数据时，卡片可显示转向箭头、距离、道路名和车道指引。当前版本暂不支持红绿灯倒计时。

> **实车测试中，开启悬浮窗权限后，仪表能显示测试卡片，但手机启动高德导航后仍未显示实时指引。** 测试卡片由车机生成，实时指引还需要手机通过 HiCar 发送导航数据。

1. 停车后打开「设置 → 画面 → EX5 仪表导航（实验性）」，确认开关已开启，「仪表副屏」选「自动」。
2. 点「允许仪表悬浮窗」并在系统中授权，返回后点「测试仪表显示（8 秒）」。若自动选择的屏幕不对，可在「仪表副屏」中手动选择。
3. 重新连接 HiCar，按手机提示授权，在手机上开始导航。若仪表仍为空，保持连接并查看「设置 → 画面」里的「手机导航数据」。

| 手机导航数据 | 下一步 |
| --- | --- |
| 手机没有回应数据申请 / 手机未开放导航数据 | 检查手机 HiCar 设置和地图版本，重新连接后再试 |
| 手机已开放，等待地图发送指引 | 确认已开始路线导航，观察接近路口时状态是否变化 |
| 已收到手机导航报文，暂无法解析 | 记录手机系统和地图版本，导出诊断日志反馈 |
| 已收到这次导航的有效指引 | 若仪表仍为空，复查副屏选择和悬浮窗权限，再测试仪表显示 |
| 手机已关闭导航数据通道 | 重新连接 HiCar |

导航结束、断开连接、应用退到后台或连续 15 秒未收到有效指引时，仪表会清除卡片。

## 在线更新

进入「设置 → 软件更新 → 检查更新」。页面默认选中本仓库最新发布的 APK，并显示版本、大小和更新说明。点「覆盖安装最新版」，在车机系统安装界面确认。也可以在同一页点「选择版本」查看并安装其他版本。旧版能否直接覆盖安装取决于车机系统。

车机访问 GitHub 失败时，可在电脑上从 [Releases](https://github.com/naojiren/OpenHC-WMEX5/releases) 下载 `armv7.apk` 结尾的附件，再复制到车机安装。

## 反馈问题

复现后在「设置 → 诊断 → 导出诊断日志」保存日志，检查并遮盖设备地址、配对记录等个人信息，再到 [本项目 Issues](https://github.com/naojiren/OpenHC-WMEX5/issues) 提交。请注明应用版本、车机和手机系统版本、连接方式及问题发生时间。

- 遇到**绿边、画面不全或触摸偏移**时，请附上主屏分辨率、全屏开关状态，以及首次连接和从后台返回后的照片。
- 遇到**仪表没有实时指引**时，请附上地图版本、测试卡片能否显示和「手机导航数据」的提示。

## 从源码构建

以下命令对应 [Test15 源码](https://github.com/naojiren/OpenHC-WMEX5/tree/v0.3.3-wmex5-test15)。准备 JDK 17、Android SDK 36 和 Git。需要连接手机时，把获准使用的 `openhc-identity.json` 单独放入一个目录，并将 `OPENHC_IDENTITY_DIR` 指向该目录。仓库中的 [格式示例](docs/identity.example.json) 使用占位值。

```powershell
git clone --branch v0.3.3-wmex5-test15 --depth 1 https://github.com/naojiren/OpenHC-WMEX5.git
Set-Location OpenHC-WMEX5
$env:OPENHC_IDENTITY_DIR = 'C:\OpenHC\identity'
.\gradlew.bat :app:assembleRelease -Pwmex5Armv7=true
```

把示例路径改成自己的目录。32 位 APK 输出到 `app/build/outputs/apk/release/app-release.apk`。此构建选项使用本机调试签名，签名与已安装版本不一致时，系统会拒绝覆盖安装。

[EX5 适配说明](https://github.com/naojiren/OpenHC-WMEX5/blob/v0.3.3-wmex5-test15/docs/wm-ex5.md) · [项目架构](docs/ARCHITECTURE.md) · [安全说明](SECURITY.md)

## 参与开发

欢迎提交 Pull Request，说明改动和实测的车机、手机型号。请使用自行编写的代码和模拟测试数据，避免提交反编译代码、真实设备标识、抓包或配对凭据。`core` 模块使用纯 Kotlin，需兼容 Android 6。

提交前在 Linux 下运行 `./gradlew check assembleDebug`。Windows 可运行 `.\gradlew.bat check assembleDebug -x :tools:desktop:test`，跳过依赖 POSIX 文件权限的桌面工具测试。

## 来源与许可

本项目基于 [LinkeZhang/OpenHC 的 Android 6 适配版](https://github.com/LinkeZhang/OpenHC/releases/tag/v-0.3.3-android6-v403)。感谢 [GGBondLab/OpenHC](https://github.com/GGBondLab/OpenHC)、[LinkeZhang](https://github.com/LinkeZhang) 和 [DiPlay](https://github.com/shihabal3amri/DiPlay) 的开源工作。配对认证部分移植自 OpenHarmony security_device_auth，采用 Apache-2.0 许可。

HiCar 是华为技术有限公司的商标。本项目由社区独立维护，与华为及车企无隶属关系。

[GPL-3.0-only](LICENSE) · [第三方声明](docs/THIRD_PARTY_NOTICES.md)
