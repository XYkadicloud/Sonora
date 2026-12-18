# Sonora TV — 电视音乐播放器

原生 Kotlin + Media3 ExoPlayer，Apple Music 深色风格，专为低配电视优化
（小缓冲、封面降采样、静态背景、性能模式默认开、无实时模糊动画）。
设计稿见 `design-mockup.html`。

功能：Google Drive 流式播放、WebDAV 流式播放、网络歌曲搜索
（默认 iTunes 30 秒试听，已标注）、LRCLIB 同步歌词、播放队列、遥控 D-pad 焦点。
支持 MP3 / FLAC / WAV / OGG / AAC / M4A / Opus。
Drive/WebDAV/歌词逻辑移植自 myune_music（XYkadicloud/myune_music）。

## Google Drive 配置（用户自备 OAuth，凭证只存电视本机）

1. 到 Google Cloud Console 建项目，启用 Google Drive API。
2. 建 OAuth 客户端（类型选 Desktop app），拿到 Client ID / Client Secret。
3. 在电脑浏览器打开授权链接（把 YOUR_CLIENT_ID 换成你的）：
   `https://accounts.google.com/o/oauth2/v2/auth?client_id=YOUR_CLIENT_ID&redirect_uri=http://127.0.0.1&response_type=code&scope=https://www.googleapis.com/auth/drive.readonly&access_type=offline&prompt=consent`
4. 授权后地址栏会跳到 `http://127.0.0.1/?code=...`，复制 code，用 curl 换 refresh_token：
   `curl -d "code=CODE&client_id=ID&client_secret=SECRET&redirect_uri=http://127.0.0.1&grant_type=authorization_code" https://oauth2.googleapis.com/token`
5. 在电视 App「来源」页填 Client ID / Secret / Refresh Token，保存即可。
   根文件夹 ID 可空（空 = 我的云盘根目录）。

## WebDAV

「来源」页填地址（如 `https://example.com/dav/` 或局域网
`http://192.168.0.10:20199/dav/`）、用户名、密码，保存后主页出现 WebDAV 入口。

## 构建 APK

需要 Android Studio 或 JDK 17 + Android SDK（compileSdk 35）：

```bash
cd tv-music-player-native
gradle wrapper   # 首次生成 wrapper（或用 Android Studio 打开自动同步）
./gradlew assembleDebug
# APK 在 app/build/outputs/apk/debug/
```

## 装到电视

电视开启开发者选项 + USB/网络调试后：

```bash
adb connect 电视IP:5555
adb install -r app-debug.apk
```

也可以把 APK 拷到 U 盘在电视上安装。

## 遥控操作

方向键移动焦点（红框放大），OK 确认，返回键回上一级；
播放页：上一首/暂停/下一首按钮，进度条可左右拖动定位。

## 性能设置

「来源」页可开关性能模式（默认开）。封面缓存默认 32MB，
流式播放不下载整首歌，缓冲约 4MB，低配电视可用。

## 功能对照（myune_music → Sonora TV）
| 功能 | myune_music | Sonora TV |
|---|---|---|
| Google Drive | ✓ | ✓（含 google_drive.json 导入：放 Download 文件夹，来源页点导入） |
| WebDAV | ✓ | ✓ |
| FTP | ✓ | ✓（本地代理流式，支持 Range） |
| 本地/曲库扫描 | ✓ | ✓（MediaStore + Music/Download 扫描） |
| 网络歌曲搜索 | 歌词源 | ✓ iTunes 30秒试听（标注） |
| 同步歌词 | 多源+翻译+逐字 | LRCLIB 同步歌词，字号可调；翻译/逐字未做（电视取舍） |
| 收藏/播放列表/历史 | ✓ | ✓ |
| 随机/循环 | ✓ | ✓ |
| 专辑/歌手/流派分组 | ✓ | ✗（网络盘无元数据，电视取舍） |
| 个性化主题/背景/字体 | ✓ | 设置页：歌词字号/缓存/性能模式 |
| 统计/音频分析/热键/视频导出 | ✓ 桌面 | ✗ 电视不适用 |
