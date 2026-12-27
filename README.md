# CCHub

CCHub 是一款面向 Android TV 和电视盒子的桌面应用。用遥控器就能在首页浏览播放历史、订阅、追更、影仓和已安装的应用，也可以切换图片或视频背景。

桌面可以接收兼容视频应用发出的历史和追更广播。点开影片后，可跳转到已安装的视频应用，或交给独立安装的 NexTV Player（`com.nextv.player`）播放。支持的功能取决于设备和对应应用的版本。本仓库提供桌面源码，不包含独立播放器。

## 本地构建

支持 Android 8.0（API 26）及以上。用 Android Studio 打开仓库根目录，安装 Android SDK Platform 36 和 Build Tools 36.0.0，使用 JDK 21。命令行构建时请先配置 Android SDK 路径。

```sh
./gradlew :app:assembleDebug
```

Windows 使用 `gradlew.bat :app:assembleDebug`。调试包位于 `app/build/outputs/apk/debug/app-debug.apk`，使用本机的 Android 调试签名。

## 可选配置

首次构建可以跳过本节。如需启用以下集成，请将 [cchub.properties.example](cchub.properties.example) 复制为根目录下的 `cchub.properties`，填入自己有权使用的配置并重新编译。

| 配置项 | 用途 |
| --- | --- |
| `DOUBAN_API_KEY` | 影仓的「全网影视」分类筛选 |
| `PIXABAY_KEY` | Pixabay 在线视频背景 |
| `KTCP_HISTORY_KEY` | 兼容渠道的加密历史广播 |

空值会停用相应集成。配置值会编入 APK，请只使用允许分发到客户端的值。第三方接口可用性取决于服务提供方。

如需为发行版签名，在根目录创建 `keystore.properties`，提供 `storeFile`、`storePassword`、`keyAlias` 和 `keyPassword`，再执行 `./gradlew :app:assembleRelease`。未配置时生成未签名的发行包。请将密钥库保存在仓库外。

## 代码与检查

- [app](app) 提供应用清单、图标和打包配置，应用包名为 `com.nextv.launcher`。
- [launcher](launcher) 包含桌面界面、遥控器交互、影视浏览、历史记录和播放器接口。
- [launcher/src/test](launcher/src/test) 包含 JVM 单元测试。

```sh
python3 check_boundary.py
./gradlew :launcher:testDebugUnitTest
```

测试报告位于 `launcher/build/reports/tests/testDebugUnitTest/index.html`。

## 许可证

本项目采用 [GNU GPL v3.0](LICENSE)。
