# CCHub

CCHub 是一款干净、极简的 Android TV 桌面（Launcher）。用遥控器就能在 **CCHub 和电视原有桌面之间一键切换**。

在首页查看爱奇艺、腾讯视频、芒果 TV、优酷和 B 站的观影历史，集中管理追更与收藏。你还可以浏览豆瓣影库、订阅公开片单，把喜欢的电影和剧集放在一起。

**完全开源 · 无广告 · 无商业化运营 · 无行为追踪**

**[直接下载 CCHub 0.4.0 正式版 APK](https://github.com/SizheAlex/CCHUB/releases/download/v0.4.0/CCHub-0.4.0.apk)** · Android TV 8.0 及以上 · 2.24 MiB · [版本说明及校验值](https://github.com/SizheAlex/CCHUB/releases/tag/v0.4.0)

把 APK 复制到 U 盘，插入电视后用文件管理器打开安装包，按系统提示安装。安装后可先从应用列表打开 CCHub，再决定是否设为默认桌面。

公开安装包支持片名搜索和公开片单订阅。由于未内置[第三方密钥](#可选配置)，豆瓣影库分类筛选和 Pixabay 在线视频背景不可用，部分腾讯视频加密历史可能无法显示。

[![CCHub 首页应用列表，使用遥控器选择已安装的电视应用](docs/screenshots/home-apps.png)](docs/screenshots/home-apps.png)

*四张截图均来自电视实机，点击图片可查看 1920 × 1080 原图。*

用遥控器上下切换栏目，左右选择卡片，按确认键打开。你也可以为首页换上喜欢的图片或视频背景。

## 一键切换默认 Launcher

在 CCHub 首页按遥控器 **菜单键**，选中 **「CCHub 桌面」**，按一次 **确认键** 即可切换。

| 操作 | 按主页键时 |
| --- | --- |
| 开启（也可按右键） | 打开 CCHub |
| 关闭（也可按左键） | 返回电视原有的系统桌面 |

关闭后，仍可从电视的应用列表打开 CCHub，随时切换回来。重启应用后会保留你的选择。

首次使用时，部分电视需要在系统设置中选择默认桌面。已授权 CCHub 主页键服务的电视（如本次实测的小米电视）通过开关切换主页键的去向，系统原有的默认桌面设置保持不变。

## 历史 · 接着上次看

忘了昨晚在哪个平台看的剧？打开「历史」，从卡片上查看来源、集数和播放进度，选中影片就能跳回对应的电视应用。

[![历史栏目显示不同视频应用的观看记录和播放进度](docs/screenshots/home-history.png)](docs/screenshots/home-history.png)

## 追更与收藏 · 把常看的剧放在一起

在兼容的电视应用里追剧或收藏影片后，回到「追更 & 收藏」就能找到它们。卡片上还会显示来源和更新状态。

[![追更与收藏栏目显示影片封面、来源和更新状态](docs/screenshots/home-following.png)](docs/screenshots/home-following.png)

| 平台 | 电视端应用 | 观影历史 | 追更与收藏 |
| --- | --- | :---: | :---: |
| 爱奇艺 | 银河奇异果 | 支持 | 支持 |
| 腾讯视频 | 云视听极光 | 支持 | 支持 |
| 芒果 TV | 芒果 TV | 支持 | 暂未确认 |
| 优酷 | CIBN 酷喵影视 | 支持 | 支持 |
| B 站 | 云视听小电视 | 支持 | 支持 |

CCHub 在本机接收电视端应用发给桌面的记录。能否显示历史、追更、收藏和播放进度，取决于电视型号、应用版本和发行渠道。

## 影视仓 · 管理自己的影视库

在「影视仓」搜索片名、浏览最近热搜，或打开**豆瓣影库**，按类型、地区和年代筛选影片。你也可以订阅豆瓣公开的榜单、片单和个人主页上的「想看」「在看」「看过」列表。

[![影视仓首页的搜索、订阅管理、豆瓣影库和片单入口](docs/screenshots/home-library.png)](docs/screenshots/home-library.png)

### 用手机添加豆瓣片单

1. 在电视上进入 **影视仓 → 订阅管理 → 添加订阅**。
2. 用同一局域网内的手机扫描二维码，填写名称并粘贴公开的豆瓣列表链接。也可以直接在电视上输入。
3. 确认后，片单就会出现在「影视仓」首页。你可以把常看的片单排在前面，或删除不再需要的订阅。

选择影片后，可以跳转到已安装的视频应用，或交给独立安装的 NexTV Player（`com.nextv.player`）播放。

## 信息来源与隐私

CCHub 展示的在线影视资料、榜单和海报来自豆瓣等网站公开提供的信息。你也可以自行添加订阅地址。

- **本程序不采集任何个人信息**用于广告投放、行为统计或用户画像，也不接入广告或行为追踪服务。
- **本机数据**　为展示应用列表、接续播放和管理片单，本程序会读取已安装的应用，在电视本地保存观看历史、追更收藏、订阅和偏好设置。
- **主页键服务**　启用并授权后，本程序会在按下主页键时判断当前前台应用。关闭「CCHub 桌面」后，主页键由系统处理。
- **第三方请求**　搜索时，关键词会发送给相应的信息提供方。订阅片单、加载海报或使用第三方服务时，电视会访问相应地址。第三方服务按各自的隐私政策处理请求。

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
