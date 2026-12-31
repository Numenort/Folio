package com.folio.files.data

import androidx.compose.runtime.Immutable

@Immutable
data class FolioReleaseNote(
    val versionCode: Int,
    val versionName: String,
    val title: String,
    val highlights: List<String>
)

/**
 * Structured release changelog registry shown automatically after each app update,
 * and re-openable anytime from the sidebar drawer.
 */
object FolioChangelog {

    val allReleases: List<FolioReleaseNote> = listOf(
        FolioReleaseNote(
            versionCode = 31,
            versionName = "1.12.3",
            title = "局域网远程标签页同步深色/纯黑主题 · 修复展开侧边栏后点击右侧无法关闭",
            highlights = listOf(
                "修复深色 / 纯黑 OLED / 主题配色对扫码连接的局域网远程标签页不生效的问题：WebView 首帧渲染与主题切换时实时同步 Folio 当前全套色板与 color-scheme（兼容新旧版本对端设备，零白屏闪烁）",
                "修复在局域网远程标签页点击左上角展开侧边栏后，点击右侧空白遮罩无法收起侧边栏的 Bug（抽屉关闭时依然防控屏左滑误触，展开后点击右侧遮罩或左滑即可流畅关闭）"
            )
        ),
        FolioReleaseNote(
            versionCode = 30,
            versionName = "1.12.2",
            title = "远程操控一键直达授权界面（Shizuku / 无障碍 / 解锁受限设置）",
            highlights = listOf(
                "局域网「允许远程操控本机」卡片新增全套一键直达授权入口：已装 Shizuku 时可一键弹出授权框或拉起 Shizuku；无 Shizuku 时支持深链一键直达「Folio 局域网远程操控」无障碍开关页",
                "针对 Android 13–15 侧载安装包系统拦截无障碍开关的问题，新增「解锁受限设置」一键跳转 Folio 应用信息页（右上角 ⋮ → 允许受限制的设置）",
                "支持从主控端（平板 / 电脑网页）远程唤醒授权：当顶部按钮显示「操控：待授权」时，点击即可远程在被控手机上拉起授权界面并同步推送高优先级快捷通知，点击通知一键直达授权"
            )
        ),
        FolioReleaseNote(
            versionCode = 29,
            versionName = "1.12.1",
            title = "修复平板/手机投屏画面比例与全屏 · 元信息改为点击展开",
            highlights = listOf(
                "彻底修复「平板端显示手机画面极小」的问题：解除投屏弹窗继承的 420px 宽度上限，平板/手机全宽铺满，手机画面可视面积放大 3 倍以上",
                "视频流元信息与画质参数全面改为「点击按需展开」：默认收起为顶栏左上角紧凑状态胶囊（如 60fps · 详情 ▾），点击后以悬浮面板展开编码/分辨率/帧率/码率与 9 项实时监控指标，平时零占屏",
                "修复「点全屏无用」：接入原生 Folio 全屏沉浸模式，平板/手机点「全屏」自动隐藏常驻侧边栏与顶栏铺满整个屏幕，右上角保留极简半透明浮标支持一键退出全屏、切标签页与回主页",
                "修复「手机端显示平板画面不全」：消除投屏容器外边距溢出裁切，并优先使用 DisplayManager 实时逻辑分辨率（getRealMetrics）避免原生横屏平板二次旋转错位"
            )
        ),
        FolioReleaseNote(
            versionCode = 28,
            versionName = "1.12.0",
            title = "内置扫码连设备 · 安卓互连控屏标签页 · 修复横屏切竖屏黑屏",
            highlights = listOf(
                "内置原生 Camera2 二维码扫码器（侧边栏 / 局域网面板 / 多页面切换器一键直达）：支持实时取景、点击对焦、手电筒补光、相册选图识别二维码及手动输入局域网地址，无需依赖第三方扫码或 Google 服务",
                "安卓 ↔ 安卓双向局域网互连与控屏：扫码后自动新增一个「远程设备标签页」呈现完整局域网控制台（与电脑网页一致，支持文件上传/下载直存 Download、截屏直存、实时屏幕与触控操作）；两台安卓手机/平板可同时开启服务并互相连接控制",
                "控屏期间无缝自由切换标签页：顶栏常驻「主页」一键直达按钮与 `[N]` 多页面切换角标，切回本地主页查阅文件时远程连接与投屏会话后台保活不断连，随时一键切回继续操控",
                "彻底修复实时投屏看视频「横屏切回竖屏后黑屏但仍能操控」的问题：改用 DisplayManager 实时物理方向判定 + 240ms 旋转防抖、规范先解绑 VirtualDisplay Surface 再释放编码器顺序并加入无帧自愈看门狗、服务端缓存最新 IDR 关键帧实现静屏 0ms 秒出画面，同时优化网页端首帧未就绪防误 seek 与移动端触控长按防误触返回"
            )
        ),
        FolioReleaseNote(
            versionCode = 27,
            versionName = "1.11.0",
            title = "UI 质感精雕 · 自定义字体工作室 · 优雅统一弹窗体系",
            highlights = listOf(
                "全新「字体与排版工作室」：侧边栏新增实时预览卡片，内置 5 款精选排版风格（系统默认 / 现代黑体 / 书卷宋体 / 极客等宽 / 轻盈细体）与 4 档全局字号缩放（紧凑 92% / 标准 100% / 舒展 108% / 大字 116%），全局零重启即时生效",
                "支持导入任意本地自定义字体（.ttf / .otf / .ttc）：既可在字体工作室选择系统文件导入管理多套字体库，也可直接在 Folio 文件列表长按/更多菜单点击「设为 Folio 应用字体」一键应用，且不增加安装包体积",
                "全面重塑全应用弹窗与底部面板视觉语言：所有对话框升级为阻尼弹性缩放+渐显入场、26dp 圆角、微光渐变描边、带色柔和渐变方圆图标头与等高 44dp 胶囊操作栏；所有底部面板统一为 28dp 顶圆角、极简药丸抓手、精致图标标题栏与平板 560dp 优雅居中限宽"
            )
        ),
        FolioReleaseNote(
            versionCode = 26,
            versionName = "1.10.0",
            title = "全面适配安卓平板 · 桌面级常驻侧边栏 & 左右双栏 & 键盘快捷键",
            highlights = listOf(
                "全面解锁安卓平板与折叠屏的横竖屏自由旋转、分屏与自由窗口无缝适配（支持大屏无重启平滑切换，同步修复视频退出时强制回竖屏的问题）",
                "平板宽屏（≥840dp）自动升级为类 iPadOS / macOS 访达的「常驻可折叠左侧边栏」，顶栏一键即可收起或展开，手机竖屏维持原有抽屉体验",
                "宽屏下「双栏分屏」自动升级为「左右并排双栏」（支持左右拖动中轴调整宽度与一键左右互传/差异对比/同步），「空间占用圆环」升级为「左圆环 + 右占用排行」并排联动视图",
                "平板网格自动扩展至 4–7 列、列表模式呈现桌面级对齐列头（名称 / 大小 / 修改日期）、多页面卡片扩展至 3–4 列、局域网与更新页自动居中限宽，并原生支持平板外接蓝牙/磁吸键盘快捷键（Ctrl+F 搜索 / T 新页 / W 关页 / D 双栏 / R 刷新 / A 全选 / C·X·V 复制剪切粘贴）"
            )
        ),
        FolioReleaseNote(
            versionCode = 25,
            versionName = "1.9.7",
            title = "WebSocket 极速跟手操控 · 经典三大导航键 · 更新进度条 120Hz 丝滑优化",
            highlights = listOf(
                "远程操控全面升级为纯原生 RFC 6455 WebSocket 持久长连接（/api/screen/ws）：彻底消除每次拖动重建 HTTP/TCP 连接的开销，按显示器刷新率 60–120Hz rAF 同步推送 16 字节极简触控帧，同时收紧 H.264 fMP4 静态帧时长与 MSE 追帧阈值（将视觉缓冲延迟压至 ~35–55ms），并在 Shizuku 侧升级原生手指物理模型（TOOL_TYPE_FINGER + 压力值 + 单调时间戳），拖拽、快滑惯性跟手丝滑如真机",
                "投屏画面正下方新增「经典三大按键」导航栏（◁ 返回 · ○ 主页 · ▢ 多任务），置于画面外侧居中不遮挡任何像素，完美弥补全面屏无底部虚拟按键的操作不便（并支持中键点击画面回主页、右键点击快速返回）",
                "应用内更新下载进度条丝滑度升级：下载回调加密至 16KB / 33ms（~30Hz）并做网速平滑滤波，结合 Compose 120Hz 线性插值动画与等宽数字，彻底告别进度条阶梯跳格"
            )
        ),
        FolioReleaseNote(
            versionCode = 24,
            versionName = "1.9.6",
            title = "电脑端实时操控手机 · 仪表盘不遮挡画面 · 修复旋转裁切",
            highlights = listOf(
                "局域网实时屏幕新增「电脑操控手机」功能（双后端零 Root）：已开启 Shizuku 时直接通过特权 InputManagerGlobal 毫秒级实时注入，支持鼠标左键点击、长按、50Hz 跟手拖拽滑动、滚轮上下翻页、右键快速返回，以及外侧虚拟按键栏（返回 / 主页 / 多任务 / 下拉通知栏 / 音量± / 电源）与中英文/Emoji 文字输入栏；无 Shizuku 时也支持一键开启内置无障碍触控服务兜底",
                "重构网页端实时投屏布局，彻底消除遮挡：原悬浮在画面左上角的仪表盘改为顶部独立紧凑状态条，操控栏置于画面外侧（宽屏右侧 / 窄屏底部），1 像素都不遮挡手机画面",
                "修复 90° / 270° 旋转投屏时画面边缘被截断的问题：改为结合旋转后实际视觉宽高动态计算精确缩放尺寸，横竖旋转均完整铺满、零裁切，且点击操控坐标在任意旋转角度下均像素级精准；手机端同步新增「允许电脑操控手机」安全开关",
                "修复在手机端来回切换 H.264 / MJPEG 编码模式时，旧 MJPEG 推流连接未及时退出导致「观看人数」与传输计数持续累加的 Bug"
            )
        ),
        FolioReleaseNote(
            versionCode = 23,
            versionName = "1.9.5",
            title = "更新源升级为免 API 限流通道（彻底解决 HTTP 403）",
            highlights = listOf(
                "彻底绕开 GitHub REST API 共享外网 IP 每小时 60 次的 HTTP 403 限流：主通道升级为与浏览器同域的 GitHub 官方 Atom 订阅（releases.atom）+ 轻量附件片段（expanded_assets），只要浏览器能打开 GitHub 即可流畅拉取全部版本列表与 Release 正式版 APK",
                "新增三层自动容灾回退链路：GitHub 主站 Atom → GitHub Releases 网页直接解析 → GitHub API 兜底；展开更早历史版本时支持按需探测安装包并自动兼容多跳下载重定向",
                "修复近似体积显示导致的下载校验边界问题，严格以实际文件头（PK）与 CDN 返回的准确字节数校验安装包完整性"
            )
        ),
        FolioReleaseNote(
            versionCode = 22,
            versionName = "1.9.4",
            title = "应用内 GitHub 版本列表 & 自主选版更新",
            highlights = listOf(
                "侧边栏新增「检查更新 · 版本列表」入口：在可访问 GitHub 的外网环境下，可直接拉取 Folio 全部 GitHub Release 正式版列表（自动过滤 Debug 包，仅保留精简签名的 Release APK），无需再手动打开网页翻找安装包",
                "支持自由浏览与展开任意版本的更新说明、发布日期与包体积，按「全部版本 / 可更新」筛选，自由选择最新版或指定历史版本下载；内置实时下载进度条、网速显示、取消下载、APK 文件头校验与一键唤起系统安装器（授权「安装未知应用」返回后自动继续安装）",
                "新增「启动时静默检查新版本」开关（有外网且发现新版时仅在顶栏菜单与侧边栏显示绿色微提示，无外网时静默跳过不弹窗打扰），下载后的安装包也支持一键另存到 Download 目录备用"
            )
        ),
        FolioReleaseNote(
            versionCode = 21,
            versionName = "1.9.3",
            title = "局域网实时投屏硬编升级：零拷贝 H.264 60FPS · 省流约 90%",
            highlights = listOf(
                "彻底重构局域网实时屏幕共享传输引擎：从 CPU 逐帧 JPEG 升级为「VirtualDisplay → MediaCodec 硬件 H.264 零拷贝编码 → 纯原生流式 fMP4 封装 → 浏览器 MSE 硬件解码」，消除 GPU→CPU 像素拷贝，1080p 下可轻松跑满 55–60 FPS，单包体积与带宽直降 85%–95%（静止画面仅几十 KB/s）",
                "手机端与电脑网页端均新增「编码模式（H.264 极速 / MJPEG 兼容）」与「码率上限（2M 省流 / 4M 均衡 / 8M 高清 / 14M 超清）」实时热切换（改码率零断流），并保留老旧浏览器自动降级 MJPEG 能力",
                "电脑端投屏影院新增实时缓冲延迟（ms）与平均包体积监控、低延迟直播追帧与自动内存回收，支持手机横竖屏/分辨率变化无缝自动重连，以及 H.264 模式下直接从视频画面秒出原画无损 PNG 截屏"
            )
        ),
        FolioReleaseNote(
            versionCode = 20,
            versionName = "1.9.2",
            title = "浏览器式多页面卡片切换视图",
            highlights = listOf(
                "点击顶部圆环左侧的数字页签按钮，不再仅展开单行条，而是进入仿手机浏览器的全屏 2 列可视化「多页面切换」总览视图（支持最多 12 个同时打开的页面）",
                "每个页面卡片实时缩略展示该目录的前 5 项文件与彩色分类图标、当前路径、项目数与选中高亮边框，支持点卡片秒切、点右上角 × 关闭、长按或点底部「复制当前页」克隆页面、一键「仅留当前」批量关闭其他页",
                "底部内置「新页直达」快捷入口（内部存储 / SD 卡 / Download / DCIM / 收藏夹等），一键在新页面打开目标目录；长按顶部数字角标也可直接快速新建页面"
            )
        ),
        FolioReleaseNote(
            versionCode = 19,
            versionName = "1.9.1",
            title = "视频倒放丝滑加速引擎 · 最近文件新增「音频」分类",
            highlights = listOf(
                "彻底重构视频倒放解码管线：采用预扫描关键帧索引 + 单实例硬件 MediaCodec 按完整 GOP 异步预读生产-消费架构，消除反复回溯关键帧导致的停顿，支持 4K/60fps 视频直出缩放+旋转 RGB565 帧，并在独立叶子渲染层更新画面避免 UI 整树重组，倒放丝滑流畅且音画严格同步",
                "「最近文件」新增「音频」筛选选项，并单独补查系统 MediaStore 音频索引，即使近期拍了大量照片也不会挤掉最近的音乐、录音与播客音频"
            )
        ),
        FolioReleaseNote(
            versionCode = 18,
            versionName = "1.9.0",
            title = "加密压缩包 · 双栏差异同步 & Diff · 轻量媒体工具 · 局域网实时屏幕",
            highlights = listOf(
                "加密压缩包全链路支持：纯原生硬件加速实现 WinZip AES-256 与传统 ZipCrypto 加密打包与解压，并支持带密码的 7z（含文件名加密）与 RAR4 免解压浏览及解压，遇加密包自动弹出密码框",
                "双栏文件夹差异对比 & 文本行级 Diff：上下双栏分屏一键比对两目录（支持递归子目录），清晰标出仅上栏/仅下栏/较新版本并支持一键上→下、下→上或双向增量同步；双选任意两个文本/代码文件或点击差异条目即可打开高速 Myers 行级对比（红删绿增 + 折叠相同上下文）",
                "轻量原生媒体工具箱：4 路并发批量图片压缩/转格式（JPG / WebP / PNG + 缩放）、多图自定义排序一键合成 PDF、视频零重编码无损秒裁片段（MediaExtractor + MediaMuxer）及一键无损提取 M4A/WebM 纯音频",
                "局域网快传新增「实时屏幕共享」：基于 Android 14/15 合规 MediaProjection 零 GC 流水线，电脑浏览器点「实时屏幕」即可高清查看手机画面，支持实时热切换分辨率（原画 / 1080p / 720p / 540p）、帧率（15 / 30 / 60 FPS）与画质（65%–95%），内置实时 FPS / 传输速度 (MB/s & Mbps) / 单帧延迟仪表盘、一键截屏、旋转与全屏"
            )
        ),
        FolioReleaseNote(
            versionCode = 17,
            versionName = "1.8.2",
            title = "极速混合流式搜索 · 一键定位所在文件夹",
            highlights = listOf(
                "全新极速混合流式搜索引擎：先走系统 MediaStore SQLite 索引（约 10–40ms 首屏秒出结果），再以 6 线程并发 BFS 目录遍历补齐未索引文件，并对非匹配媒体叶文件跳过慢速 FUSE stat()，大幅提升搜索速度",
                "搜索结果支持一键「打开所在文件夹」：每条结果自带相对路径标签与文件夹快捷按钮（列表、网格及菜单均支持），点击直接跳转目标目录并自动滚动 + 左侧高亮点亮该文件",
                "搜索范围透明可控：默认从当前目录起递归搜索（始终排除回收站 .FolioTrash 与隐私保险箱），搜索栏实时展示搜索范围与耗时，在内部存储且 Shizuku 就绪时还可一键开关「含 Android/data」；同时修复无关键词仅用高级条件筛选的递归搜索问题"
            )
        ),
        FolioReleaseNote(
            versionCode = 16,
            versionName = "1.8.1",
            title = "主题专属矢量装饰 · 全主题支持浅色/深色/纯黑",
            highlights = listOf(
                "外观明暗与节日/四季主题彻底解耦：圣诞、春、夏、秋、冬 5 款主题全部独立适配「自动 / 浅色 / 深色 / 纯黑 OLED」四种模式（共 18 套精致配色）",
                "纯 Canvas 手绘主题矢量点缀：圣诞（Folio 图标戴圣诞帽 + 圣诞树/礼物盒/冬青雪花）、春（五瓣樱花/嫩芽花瓣）、夏（小太阳/海浪波纹）、秋（红枫叶/银杏叶）、冬（六角冰晶雪花/红围巾小雪人），优雅融入顶部栏、侧边栏品牌头与主题选择卡片"
            )
        ),
        FolioReleaseNote(
            versionCode = 15,
            versionName = "1.8.0",
            title = "音视频倒放 · 圣诞与四季主题 · 弹窗精修",
            highlights = listOf(
                "新增音视频真倒放功能：在内置播放器点击「倒放」即可实现音频（MP3/FLAC/WAV/M4A 等）与视频（MP4/MKV/MOV 等）画面 + 声音同步倒放，支持进度拖拽、倍速、循环与自动清理零残留",
                "新增 5 款主题：🎄 圣诞（暖雪松红）、🌸 春（樱花雾粉）、🌊 夏（晴海蔚蓝）、🍁 秋（枫叶流金）、❄️ 冬（霜雪极夜），侧边栏带配色圆点一键切换",
                "弹窗交互优化：更新日志与音视频打开方式弹窗的确认/操作按钮改为居中对齐，「记住本次选择」升级为带书签图标与开关的高亮卡片"
            )
        ),
        FolioReleaseNote(
            versionCode = 14,
            versionName = "1.7.1",
            title = "内置音视频自动播放 & 版本更新日志",
            highlights = listOf(
                "点击 MP4 / MKV / MOV / WebM / MP3 / FLAC 等音视频文件时，弹出「立即播放（Folio 内置播放器）」或「选择其他应用打开」选择框（支持勾选记住偏好，侧边栏可随时改回「每次询问」）",
                "内置硬件解码音视频播放器支持进度拖拽、双击左右快进退 10 秒、0.5×–2.0× 倍速播放、单曲循环、静音与一键横竖屏切换，Folio 也会出现在系统「打开方式」列表中，并支持保险箱内加密视频零残留播放",
                "新增版本更新日志弹窗：今后每次安装新版本首次打开 App 会自动弹出功能更新摘要，跨版本升级也能一次看全，侧边栏底部可随时回看历史更新"
            )
        ),
        FolioReleaseNote(
            versionCode = 13,
            versionName = "1.7.0",
            title = "局域网快传工作站 Pro",
            highlights = listOf(
                "内置轻量 WebDAV 服务（/dav）：支持 Mac 访达 (Cmd+K) 与 Windows 资源管理器直接把手机挂载为本地磁盘读写",
                "新增一次性免密登录二维码与免密链接，支持已连接设备列表一键断开及无操作自动停服省电",
                "电脑端网页支持 Cmd/Ctrl+V 粘贴截图秒传、图片灯箱左右翻页与滚轮缩放、音视频倍速快看与 EXIF/媒体信息抽屉",
                "新增左侧快捷位置栏、跨目录全局搜索、拖拽移入文件夹/剪切复制、纯文本在线编辑保存、3 路并发上传与同名冲突策略"
            )
        ),
        FolioReleaseNote(
            versionCode = 12,
            versionName = "1.6.3",
            title = "局域网网页视觉与缩略图升级",
            highlights = listOf(
                "电脑端网页新增醒目的金黄色文件夹与分类文件彩色矢量大图标，支持「列表 / 大图标网格」双视图切换",
                "新增 /api/thumb 轻量缩略图接口，支持图片 EXIF 自动回正、HEIC 照片及视频首帧实景缩略图"
            )
        ),
        FolioReleaseNote(
            versionCode = 11,
            versionName = "1.6.2",
            title = "隐私保险箱与空间圆环修复",
            highlights = listOf(
                "补齐 USE_BIOMETRIC 权限并对生物识别增加防崩溃兜底，修复部分机型点击隐私保险箱闪退的问题",
                "修复「内部存储」空间占用圆环在 Android 13–15 上未计入 Android/data 与 Android/obb 的问题（v1.6.1）"
            )
        ),
        FolioReleaseNote(
            versionCode = 9,
            versionName = "1.6.0",
            title = "全能压缩包 · AES-256 隐私保险箱 · EXIF 隐私抹除",
            highlights = listOf(
                "新增 7z / RAR / TAR.GZ / TAR.BZ2 / TAR.XZ 压缩包免解压浏览与解压",
                "新增本地 AES-256-GCM 硬件密钥隐私保险箱（切后台自动锁定、防截屏、纯内存零残留预览）",
                "新增照片 EXIF 拍摄参数查看与无损一键抹除 GPS 定位及设备隐私信息"
            )
        ),
        FolioReleaseNote(
            versionCode = 8,
            versionName = "1.5.0",
            title = "批量重命名 · 上下双栏分屏 · 彩色标签 · 内容搜索",
            highlights = listOf(
                "新增批量重命名器（查找替换/正则、前缀后缀、序号、日期、大小写与冲突防覆盖）",
                "新增竖屏上下双栏分屏模式，支持拖动分割线与跨栏一键复制/移动",
                "新增仿 macOS Finder 6 色彩色标签、多条件高级筛选与 4 路并发文本内容 Grep 搜索"
            )
        ),
        FolioReleaseNote(
            versionCode = 7,
            versionName = "1.4.0",
            title = "本地回收站 · 区间连选 · 局域网快传",
            highlights = listOf(
                "新增本地回收站（30 天过期自动清理、秒级移入与原路径还原）与区间连选",
                "新增手机 ↔ Mac / Windows 零客户端局域网快传与双向剪贴板同步"
            )
        )
    )

    /**
     * Returns the release notes that should pop up on launch for [currentVersionCode],
     * or an empty list if the user has already dismissed this version.
     */
    fun notesToShowOnLaunch(
        lastSeenVersionCode: Int,
        currentVersionCode: Int
    ): List<FolioReleaseNote> {
        if (lastSeenVersionCode >= currentVersionCode) return emptyList()
        if (lastSeenVersionCode <= 0) {
            return listOfNotNull(allReleases.firstOrNull())
        }
        val unseen = allReleases.filter { it.versionCode > lastSeenVersionCode && it.versionCode <= currentVersionCode }
        return unseen.ifEmpty { listOfNotNull(allReleases.firstOrNull()) }
    }
}
