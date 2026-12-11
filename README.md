# YUMI Lite

YUMI 的极简独立版：只保留听歌需要的基础功能，单独仓库、开源，不与完整版合并。

- 包名：`com.yumi.lite`，可与完整版共存安装
- 最低系统：Android 4.2（API 17）
- 目标系统：Android 7.0（API 24）
- 当前版本：1.0.0

![手机首页](docs/home.png)

## 功能

- **五个官方音源**：网易云、酷狗、酷我、QQ 音乐、汽水音乐，自动聚合搜索
- **基础播放**：搜索、播放、暂停、上一首/下一首、进度拖动、列表循环/单曲/随机
- **资料库**：收藏、最近播放、本地歌单（新建、重命名、删除、添加歌曲）
- **手机 / 车机双布局**：自动按屏幕宽度与横竖屏判断，也可在设置里手动锁定
- **云同步**：登录 YUMI 云账号后同步收藏、歌单和最近播放
- **本地缓存**：在线歌曲整首缓存，二次播放不再走网络
- **深色液态玻璃 UI**：点压反馈、矢量图标、极光背景

| 搜索 | 播放页 | 车机 |
| --- | --- | --- |
| ![搜索](docs/search.png) | ![播放](docs/player.png) | ![车机](docs/car-home.png) |

车机播放页：

![车机播放](docs/car-player.png)

## 不包含

极简版刻意去掉了完整版里的一切重功能：

- 主题商店、云端主题、播放页皮肤
- MIYO 社区、私信、动态
- 音效均衡器、睡眠定时、歌词滚动
- 任何解灰、中转、自定义音源接口
- 更新下载器、统计上报、启动广告位

## 音源与版权

本项目只调用各平台**官方公开接口**做搜索和播放地址解析，不包含任何绕过付费/版权限制的逻辑。

- VIP、数字专辑、版权受限曲目可能无法播放，会给出明确提示
- 播放地址来自官方接口，可能随平台策略变化失效
- 请在各平台官方服务条款允许的范围内使用

## 构建

环境：

- JDK 11
- Gradle 5.6.4（仓库自带 `gradlew`）
- Android SDK：compileSdk 24、buildTools 28.0.3

```bash
# 1. 配置 SDK 路径
echo "sdk.dir=/path/to/android-sdk" > local.properties

# 2. 配置签名（可选；不配置则输出未签名 release）
cp keystore.properties.example keystore.properties
# 编辑 keystore.properties，填入自己的 keystore

# 3. 构建
./gradlew assembleRelease
```

产物：`app/build/outputs/apk/release/app-release.apk`

> 仓库不包含任何签名密钥。`keystore.properties` 与 `*.keystore` 已在 `.gitignore` 中排除。

## 云同步

云同步是可选的，服务地址在 `app/src/main/java/com/yumi/lite/Api.java`：

```java
public static final String BASE = "https://splayer-music.pages.dev";
```

不登录也可以完整使用搜索、播放、收藏、歌单和本地缓存。

## 代码结构

```
app/src/main/java/com/yumi/lite/
├── LiteActivity.java        # 单 Activity：首页/搜索/资料库/设置/播放页/队列
├── LiteKit.java             # 颜色、dp/sp、玻璃层、点压、圆角、SeekBar 样式
├── LiteIcons.java           # 24 网格矢量图标
├── LiteArt.java             # 封面加载与占位
├── LiteBackdrop.java        # 极光背景
├── LitePlayerService.java   # 播放服务、通知栏、媒体键
├── LiteCloud.java           # 云账号薄封装
├── CloudAccount.java        # 云账号核心
├── SourceHub.java           # 五源搜索/播放地址
├── Http.java                # HTTP/TLS
├── SysPlayer.java           # MediaPlayer 整首缓存播放内核
└── store/                   # 收藏、最近、歌单
```

## License

[MIT](LICENSE)
