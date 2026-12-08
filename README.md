# Listen

简体中文 | [English](README.en.md) | [日本語](README.ja.md)

Listen 是一款 Android 本地音乐播放器，播放设备上的音频文件时不需要网络。歌词可按需从 LRCLIB 在线匹配。界面用 Jetpack Compose 编写。

## 功能

- 扫描所有已挂载存储卷中的音频文件，按曲目列出。单曲和文件夹都能加入黑名单，黑名单同时作用于歌曲列表、歌单、搜索和播放队列。
- 歌单内置“所有歌曲”和“我喜欢”。自定义歌单可以创建、重命名、排序、批量添加和移除歌曲。删除歌单不会删除音频文件。还可以按歌手一键生成歌单。
- 应用不按专辑分组。`Track`、排序方式、页面路由和数据库表都没有专辑字段，标签编辑器仍可修改文件中的 Album 标签。
- 标签编辑器直接读写音频文件中的标题、歌手、流派、年份、音轨号、碟号、作曲、注释、歌词、封面图和 Album 标签。写入前会检查只读状态、剩余空间和文件是否被并发修改。Android 11 及以上通过 Scoped Storage 申请写入权限，写入中断后可以恢复。标签页显示文件路径和文件名，改名时会保留扩展名。
- 播放支持列表循环、单曲循环和随机播放。随机模式使用真正的洗牌顺序，上一首按实际播放历史回退。还可以把歌曲设为下一首播放、调整队列顺序、移除队列项，并在冷启动后继续上次的播放。
- 定时停止支持预设或自定义分钟数，也可以播完本首后停止。结束前最后几秒会淡出，还可以顺延或取消。
- 播放动效从 Media3 解码后的 PCM 中提取频段能量，不需要麦克风权限。Android 13 及以上使用 AGSL 着色器，Android 8 到 12 回退到 Canvas，颜色取自当前封面。详情页可以暂停动效，也可以隐藏封面查看完整画面。
- 歌词在详情页全屏显示，支持 LRC 时间戳、当前行高亮和自动滚动。繁体歌词会转成简体显示。没有内嵌歌词时，可以在歌词页搜索 LRCLIB，匹配后直接写回音频文件。应用不另存歌词缓存。
- 界面提供简体中文、英语和日语。设置页可以单独选择语言，默认跟随系统。
- 主题包括 Classic、Wallpaper（Android 12 及以上动态取色）、Midnight、Paper、Sunset、Forest 和 Deepbook。亮度可以跟随系统，也可以固定为浅色、深色或 AMOLED 纯黑。
- 悬浮迷你播放器向上拖动可以展开为全屏播放页。详情页上滑隐藏封面，下滑收起。封面左右滑动切歌，拖动进度条可以预览位置，长按歌曲进入批量选择。
- 应用在后台线程构建媒体库快照，排序和搜索使用预计算键。播放进度只在绘制阶段插值，频谱分析复用预分配的缓冲。

## 技术栈

| 类别 | 选型 |
| --- | --- |
| 语言 | Kotlin 2.3.21 |
| UI | Jetpack Compose、Material 3 |
| 播放 | Media3 ExoPlayer、MediaSession |
| 存储 | Room、KSP、DataStore Preferences |
| 异步 | Kotlin Coroutines、Flow |
| 音频标签与歌词 | JAudioTagger、LRCLIB 在线搜索 |
| 动效 | AGSL RuntimeShader、Compose Canvas、AndroidX Palette |
| 构建 | Gradle 9.2.1、Android Gradle Plugin 8.13.2 |
| Android | minSdk 26、targetSdk 35、compileSdk 35 |
| 模块 | `:domain`、`:data`、`:playback`、`:app` |

## 许可证

Copyright (C) 2026 tk-vh

Listen 以 GNU General Public License v3.0 或更高版本发布。完整条款见 [LICENSE](LICENSE)。
