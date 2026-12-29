# CCHub

CCHub 是一款干净、极简的 Android TV 桌面（Launcher）。首页只有 **应用、历史、影视仓** 三个栏目。用遥控器就能打开常用应用、接着上次的进度看剧，或从公开片单里找片。

**完全开源 · 无广告 · 无商业化运营 · 支持一键切换默认桌面**

**[下载 CCHub 0.6.0 正式版 APK](https://github.com/SizheAlex/CCHUB/releases/download/v0.6.0/CCHub-0.6.0.apk)** · Android TV 8.0 及以上 · 1.90 MiB · [版本说明和校验值](https://github.com/SizheAlex/CCHUB/releases/tag/v0.6.0)

将 APK 复制到 U 盘，在电视的文件管理器中打开并按提示安装。可以先从应用列表打开 CCHub，体验后再决定是否设为默认桌面。

## 应用

从 CCHub 打开次数较多的应用会排在前面，系统应用排在后面。用遥控器上下切换栏目，左右选择卡片，按确认键打开。

[![应用栏目，横向排列云视听小电视、芒果 TV、银河奇异果等应用](docs/screenshots/apps.png)](docs/screenshots/apps.png)

*三张图片均为小米盒子实机全屏截图，点击可查看 1920 × 1080 原图。*

## 历史

忘了上次在哪个平台看到第几集？「历史」把不同应用的观看记录放在一起。卡片上可以看到来源、集数和播放进度，按确认键就能回到对应的应用。

[![历史栏目，卡片上显示视频来源、观看集数和播放进度](docs/screenshots/history.png)](docs/screenshots/history.png)

支持识别爱奇艺（银河奇异果）、腾讯视频（云视听极光）、芒果 TV、优酷（CIBN 酷喵影视）和 B 站（云视听小电视）等电视端应用发给桌面的记录。实际显示和续播能力取决于电视系统、应用版本和发行渠道。公开版未内置[腾讯视频历史密钥](#可选配置)，部分加密记录可能无法显示。

## 影视仓

在「搜索影片」里输入片名或查看最近热搜。常看的豆瓣榜单和公开片单可以直接放在「影视仓」首页，按自己的习惯调整顺序。

[![影视仓栏目，搜索影片和订阅管理入口后面是已添加的片单](docs/screenshots/library.png)](docs/screenshots/library.png)

### 用手机添加片单

1. 在电视上打开 **影视仓 → 订阅管理 → 添加订阅**。
2. 用同一局域网内的手机扫描二维码，填写名称并粘贴公开片单链接。也可以直接在电视上输入。
3. 确认后回到「影视仓」，选中片单即可浏览。截图中的个人片单仅作展示。

### 选择播放源

选择影片后，可以跳转到已安装的视频应用，或交给独立安装的 NexTV Player（`com.nextv.player`）播放。

- 在 **影视仓 → 订阅管理 → 播放源** 输入地址，也可以用同一局域网内的手机扫码填写。公开版不预设播放源。播放器可能会下载并加载第三方插件，请只添加可信的地址。
- 在 **菜单键 → 系统设置 → 播放设置 → 播放源优先级** 调整详情页中各来源的顺序。

## 一键切换默认 Launcher

在首页按 **菜单键 → 系统设置 → 通用设置**，选中 **「CCHub 桌面」**，按一次 **确认键** 即可切换。

| 开关 | 按遥控器主页键时 |
| --- | --- |
| 开启（也可按右键） | 打开 CCHub |
| 关闭（也可按左键） | 返回电视原有的系统桌面 |

关闭后，仍可从电视的应用列表打开 CCHub。首次使用时，部分电视需要在系统设置中选择默认桌面，或授权 CCHub 主页键服务。使用主页键服务时，开关只改变主页键的去向，系统原有的默认桌面设置保持不变。

## 背景和网络

- **菜单键 → 背景**　选择 Apple TV 航拍视频，下载完成后在本地播放。首次启动时，如果没有可用的视频背景，CCHub 会在后台下载约 **210 MiB** 的格陵兰冰川航拍视频。
- **菜单键 → 系统设置 → 网络设置**　查看连接状态、管理 Wi-Fi、检测网络或测速。可用操作取决于电视系统和授权情况。

## 信息来源与隐私

CCHub 展示的在线影视资料、榜单和海报来自豆瓣等网站的公开信息。你也可以自行添加订阅地址。

- **本程序不采集任何个人信息用于广告投放、行为统计或用户画像**，也不接入广告或行为追踪服务。
- **本机数据**　CCHub 读取可启动的应用列表，在电视本地保存应用打开次数、观看历史、订阅和偏好设置。手动删除历史时，CCHub 也会向支持该功能的来源应用发送删除请求。
- **主页键服务**　授权并启用后，CCHub 在按下主页键时判断当前前台应用。关闭「CCHub 桌面」后，主页键由系统处理。
- **无线网络**　扫描附近的 Wi-Fi 时，Android 可能要求授予定位权限。拒绝后，部分网络名称和扫描结果可能无法显示。
- **第三方请求**　电视会向相应的信息提供方发送搜索词、请求片单和海报，并从 Apple 下载航拍背景。网络检测和测速会访问百度、腾讯、Google 或 Cloudflare 等服务，测速会消耗流量。第三方服务按各自的隐私政策处理请求。

## 本地构建

支持 Android 8.0（API 26）及以上。用 Android Studio 打开仓库根目录，安装 Android SDK Platform 36 和 Build Tools 36.0.0，使用 JDK 21。命令行构建时请先配置 Android SDK 路径。

```sh
./gradlew :app:assembleDebug
```

Windows 使用 `gradlew.bat :app:assembleDebug`。调试包位于 `app/build/outputs/apk/debug/app-debug.apk`，使用本机的 Android 调试签名。

### 可选配置

普通构建可以跳过本节。如需兼容部分腾讯视频加密历史广播，请将 [cchub.properties.example](cchub.properties.example) 复制为根目录下的 `cchub.properties`，填写 `KTCP_HISTORY_KEY` 并重新编译。配置值会编入 APK，请只使用有权分发到客户端的值。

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
