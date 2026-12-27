# CCHub

CCHub 是一款干净、极简的 Android TV 桌面（Launcher），适用于智能电视和电视盒子。

在电视首页就能找到 **爱奇艺、腾讯视频、芒果 TV、优酷和 B 站** 的观影历史，集中查看追更与收藏。你还可以浏览豆瓣影库、订阅喜欢的片单，管理自己的影视库。

**完全开源 · 无广告 · 无商业化运营 · 项目方不采集个人信息**

[![CCHub 首页的应用列表，海浪背景上依次排列着已安装的电视应用](docs/screenshots/home-apps.png)](docs/screenshots/home-apps.png)

*电视实机截图 · [查看 1920 × 1080 原图](docs/screenshots/home-apps.png)*

## 回到首页，接着看

忘了昨晚在哪个平台看的剧？打开首页的「历史」，选中那部剧，就能跳回对应的视频应用。常追的剧和收藏的电影，都可以在「追更 & 收藏」里找到。

| 平台 | 电视端应用 | 观影历史 | 追更与收藏 |
| --- | --- | :---: | :---: |
| 爱奇艺 | 银河奇异果 | 支持 | 支持 |
| 腾讯视频 | 云视听极光 | 支持 | 支持 |
| 芒果 TV | 芒果 TV | 支持 | 暂未确认 |
| 优酷 | CIBN 酷喵影视 | 支持 | 支持 |
| B 站 | 云视听小电视 | 支持 | 支持 |

CCHub 在本机接收电视端应用发给桌面的记录。能否显示历史、追更、收藏和播放进度，取决于电视型号、应用版本和发行渠道。

## 把豆瓣片单放到电视上

在「影视仓」打开**豆瓣影库**，按类型、地区和年代筛选影片。你也可以订阅豆瓣公开的榜单、片单和个人主页上的「想看」「在看」「看过」列表。

1. 在电视上进入 **影视仓 → 订阅管理 → 添加订阅**。
2. 用同一局域网内的手机扫描二维码，填写名称并粘贴公开的豆瓣列表链接。也可以直接在电视上输入。
3. 确认后，片单就会出现在「影视仓」首页。你可以把常看的片单排在前面，或删除不再需要的订阅。

## 用遥控器快速访问

上下切换栏目，左右选择卡片，按确认键打开。你可以从首页启动常用应用，在「影视仓」搜索片名、浏览最近热搜，也可以换上喜欢的图片或视频背景。

选择影片后，可以跳转到已安装的视频应用，或交给独立安装的 NexTV Player（`com.nextv.player`）播放。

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
