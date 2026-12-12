# YUMI Lite

YUMI 的极简独立版：只保留听歌需要的基础功能，单独仓库、开源，不与完整版合并。

- 包名：`com.yumi.lite`，可与完整版共存安装
- 最低系统：Android 4.2（API 17）
- 目标系统：Android 7.0（API 24）
- 当前版本：1.4.0

![1.4.0 封面优先设计稿](docs/cover-first.png)

> 上图为 1.4.0 的设计稿；手机/车机实际渲染以安装包为准。

## 功能

- **五个官方音源**：网易云、酷狗、酷我、QQ 音乐、汽水音乐，自动聚合搜索
- **基础播放**：搜索、播放、暂停、上一首/下一首、进度拖动、列表循环/单曲/随机
- **真实推荐**：首页读取网易云热门歌单，点封面直接载入整张歌单；失败有重试入口
- **封面优先首页**：一张大封面 + “接下来”歌单队列，不再堆叠多层入口和统计卡
- **三格 Dock**：推荐 / 搜索 / 我的；“我的曲库”合并进“我的”，设置收进右上角齿轮
- **歌词**：播放页歌词预览 + 全屏滚动歌词，支持 LRC 时间轴和翻译
- **音效**：关闭/流行/摇滚/古典/人声/爵士/电子/低音八档均衡器预设，播放中即时切换
- **解灰**：网易云 VIP/版权受限时，可填自己的 UnblockNeteaseMusic 兼容服务；留空走内置兜底线路
- **我的曲库**：收藏、最近播放、本地歌单（新建、重命名、删除、添加歌曲）全部收进“我的”页
- **手机 / 车机双布局**：自动按屏幕宽度与横竖屏判断，也可在设置里手动锁定；车机保留方向键媒体控制
- **云同步**：登录 YUMI 云账号后同步收藏、歌单和最近播放
- **本地缓存**：在线歌曲整首缓存，二次播放不再走网络
- **更新下载器**：读取本仓库 `stable.json`，下载后校验包名/签名并交给系统安装器，不会更新成完整版
- **深色液态玻璃 UI**：荧光绿强调色、玻璃 Dock、顶边高光、点压反馈、矢量图标、极光背景

| 搜索 | 播放页 | 车机 |
| --- | --- | --- |
| ![搜索](docs/search.png) | ![播放](docs/player.png) | ![车机](docs/car-home.png) |

> 搜索、播放页、车机截图为 1.3.0 实机运行图；1.4.0 的推荐/我的布局见上方设计稿。

车机播放页：

![车机播放](docs/car-player.png)

## 不包含

极简版仍然去掉完整版里的重模块：

- 主题商店、云端主题、播放页皮肤
- MIYO 社区、私信、动态
- 统计上报、启动广告位、账号体系以外的社交功能

## 音源与版权

搜索和普通播放优先调用各平台**官方公开接口**。网易云返回 VIP/版权受限或试听片段时，才会走设置中的解灰服务或内置兜底线路，再尝试跨源匹配。

- 解灰服务默认留空，走内置公开线路；可填入自己的 UnblockNeteaseMusic 兼容地址
- 解灰线路是第三方/自建服务，可能随平台策略或线路状态失效，不保证长期可用
- 数字专辑、独家版权曲目仍可能无法播放，会给出明确提示
- 请仅在你有权访问的内容范围内使用，并遵守各平台服务条款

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

## 更新清单

根目录的 `stable.json` 由 App 的“设置 → 更新”读取：

```json
{
  "versionCode": 5,
  "versionName": "1.4.0",
  "url": "https://example.com/YUMI_Lite_v1.4.0.apk",
  "size": 317479,
  "md5": "...",
  "notes": "封面优先重设计：三格 Dock、我的曲库合并、首页大封面"
}
```

`url` 必须是可直接下载的 APK；App 会校验包名 `com.yumi.lite` 和签名后再调系统安装器。

## 云同步

云同步是可选的，服务地址在 `app/src/main/java/com/yumi/lite/Api.java`：

```java
public static final String BASE = "https://splayer-music.pages.dev";
```

不登录也可以完整使用搜索、播放、收藏、歌单和本地缓存。

## 代码结构

```
app/src/main/java/com/yumi/lite/
├── LiteActivity.java        # 单 Activity：推荐/搜索/我的/设置/播放页/队列
├── LiteKit.java             # 颜色、dp/sp、玻璃层、点压、圆角、SeekBar 样式
├── LiteIcons.java           # 24 网格矢量图标
├── LiteArt.java             # 封面加载与占位
├── LiteBackdrop.java        # 极光背景
├── LitePlayerService.java   # 播放服务、通知栏、媒体键
├── LiteCloud.java           # 云账号薄封装
├── CloudAccount.java        # 云账号核心
├── SourceHub.java           # 五源搜索/播放地址/解灰兜底/歌词
├── LiteRecommend.java       # 首页热门歌单与歌单歌曲
├── LiteLyric.java           # LRC 解析
├── LiteLyricView.java       # 滚动歌词视图
├── LiteUpdate.java          # 更新清单、下载、校验、安装
├── LiteApkProvider.java     # Android 7+ 安装包 ContentProvider
├── Http.java                # HTTP/TLS
├── SysPlayer.java           # MediaPlayer 整首缓存播放内核 + 均衡器
└── store/                   # 收藏、最近、歌单
```

## License

[MIT](LICENSE)
