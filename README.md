# CCHub

一个干净、极简的 Android TV 桌面（Launcher），适用于智能电视和电视盒子。

**完全开源 · 无广告 · 无商业化运营 · 项目方不采集个人信息**

[![CCHub 首页的应用列表，海浪背景上依次排列着已安装的电视应用](docs/screenshots/home-apps.png)](docs/screenshots/home-apps.png)

*电视实机截图 · [查看 1920 × 1080 原图](docs/screenshots/home-apps.png)*

## 打开电视，直达想看的内容

CCHub 追求极致的简单，让你从首页就能快速打开常用应用、浏览公开的网络信息。用遥控器上下切换栏目，左右选择卡片，按确认键打开。

- **应用**　直接打开电视上已安装的应用。首页背景可以换成喜欢的图片或视频。
- **影视仓**　输入片名搜索，浏览最近热搜，或在豆瓣影库按类型、地区和年代筛选影片。
- **追更与收藏**　把想看的影片放在一起，随时回来查看。
- **历史**　从兼容视频应用提供的观看记录中，找到上次看到的影片。

选择影片后，可以跳转到已安装的视频应用，或交给独立安装的 NexTV Player（`com.nextv.player`）播放。具体支持情况取决于设备和对应应用的版本。

## 信息来源与隐私

CCHub 展示的在线影视资料、榜单和海报来自豆瓣等网站公开提供的信息。你也可以自行添加订阅地址，选择想在电视上浏览的内容。

- **项目方不收集个人信息。** 桌面不接入广告或用户行为追踪服务，没有付费功能。
- **个人数据保存在本机。** 桌面在电视上读取已安装的应用，保存观看历史、收藏、订阅和偏好设置，不将这些记录上传给项目方。
- **联网请求由对应服务处理。** 搜索时，关键词会发送给相应的信息提供方。打开订阅或加载海报时，电视会访问对应地址。第三方服务按各自的隐私政策处理请求。

## 本地构建

支持 Android 8.0（API 26）及以上。用 Android Studio 打开仓库根目录，安装 Android SDK Platform 36 和 Build Tools 36.0.0，使用 JDK 21。命令行构建时请先配置 Android SDK 路径。

```sh
./gradlew :app:assembleDebug
```

Windows 使用 `gradlew.bat :app:assembleDebug`。调试包位于 `app/build/outputs/apk/debug/app-debug.apk`，使用本机的 Android 调试签名。

### 可选配置

首次构建可以跳过本节。如需启用以下集成，请将 [cchub.properties.example](cchub.properties.example) 复制为根目录下的 `cchub.properties`，填入自己有权使用的配置并重新编译。

| 配置项 | 用途 |
| --- | --- |
| `DOUBAN_API_KEY` | 影视仓中的豆瓣影库分类筛选 |
| `PIXABAY_KEY` | Pixabay 在线视频背景 |
| `KTCP_HISTORY_KEY` | 兼容渠道的加密历史广播 |

空值会停用相应集成。配置值会编入 APK，请只使用允许分发到客户端的值。第三方接口可用性取决于服务提供方。

如需为发行版签名，在根目录创建 `keystore.properties`，提供 `storeFile`、`storePassword`、`keyAlias` 和 `keyPassword`，再执行 `./gradlew :app:assembleRelease`。未配置时生成未签名的发行包。请将密钥库保存在仓库外。

## 代码与检查

本仓库包含 CCHub 桌面的全部源码，独立播放器不在本仓库内。

- [app](app) 提供应用清单、图标和打包配置，应用包名为 `com.nextv.launcher`。
- [launcher](launcher) 包含桌面界面、遥控器交互、影视浏览、历史记录和播放器接口。
- [launcher/src/test](launcher/src/test) 包含 JVM 单元测试。

```sh
python3 check_boundary.py
./gradlew :launcher:testDebugUnitTest
```

测试报告位于 `launcher/build/reports/tests/testDebugUnitTest/index.html`。

## 许可证

CCHub 桌面以 [GNU GPL v3.0](LICENSE) 开源。
