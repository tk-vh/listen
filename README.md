# Listen

Listen 是一款 Android 本地音乐播放器，播放设备上的音频文件，播放不依赖在线服务。歌词可以按需从 LRCLIB 在线匹配。界面使用 Jetpack Compose 编写。

## 功能

- 扫描所有已挂载存储卷中的音频文件，按曲目展示。单曲和文件夹都可以加入黑名单，黑名单在歌曲列表、歌单、搜索和播放队列中同时生效。
- 歌单内置“所有歌曲”和“我喜欢”。自定义歌单支持创建、重命名、排序、批量添加和删除，删除歌单不会删除音频文件，也可以按歌手一键创建歌单。
- 全应用不按专辑分组。`Track`、排序方式、页面路由和数据库表都没有专辑字段。标签编辑器仍可修改文件里的原始 Album 标签。
- 标签编辑直接读写音频文件内的标题、歌手、流派、年份、音轨号、碟号、作曲、注释、歌词、封面图和 Album 标签。写入前检查只读、空间和并发修改，Android 11 及以上通过 Scoped Storage 授权，写入中断后可以恢复。标签页会显示文件路径和文件名，并可以在保持扩展名的前提下改名。
- 播放支持列表循环、单曲循环和随机播放。随机模式使用真实洗牌顺序，上一首按实际播放历史回退。支持下一首播放、队列调序、移除队列项和冷启动续播。
- 定时停止支持预设或自定义分钟、播完本首、最后几秒淡出、顺延和取消。
- 声学动效从 Media3 解码后的 PCM 提取频段能量，不需要麦克风权限。Android 13 及以上使用 AGSL 着色器，Android 8 到 12 使用 Canvas 回退，颜色取自当前封面。详情页可以暂停动效，也可以隐藏封面查看完整画面。
- 详情页以全屏方式显示歌词，支持 LRC 时间戳、当前行高亮和自动滚动。繁体歌词会转为简体显示。没有内嵌歌词时可以在歌词页搜索 LRCLIB，命中后直接写回音频文件，应用不另存歌词缓存。
- 界面支持简体中文、英语和日语。设置页可以独立于系统语言选择语言，默认跟随系统。
- 主题包括 Classic、Dynamic（Android 12 及以上）、Midnight、Paper、Warm Sunset 和 Forest。亮度支持跟随系统、浅色、深色和 AMOLED 纯黑。
- 悬浮迷你播放器可以拖动展开为全屏播放页。详情页上滑隐藏封面，下滑收起。封面左右滑动切歌，进度条支持拖动预览，长按歌曲进入批量选择。
- 媒体库快照在后台线程构建，排序和搜索使用预计算键。播放进度只在绘制阶段插值，频谱分析使用预分配缓冲。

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
