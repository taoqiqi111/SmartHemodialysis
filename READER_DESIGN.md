# 统一医学阅读器：源码阶段（不构建 APK）

本次基于 main 1fd4af61248d2d8ed55df1f43aefe0798387c381 创建独立开发分支；不合并、不发布，提交使用 [skip ci]。Android 17+ 保持不变。原版 PDF 走 Android PdfRenderer（本地选择文件、逐页渲染、适宽和缩放）；PMC 走现有 Europe PMC fullTextXML + 自编 JATS 到 HTML 渲染器；公众号收藏 HTML 和说明书章节进入共享 WebView 阅读界面。未直接复制第三方阅读 App 代码。

## 实现
- PMC 默认自适应阅读器；旧版选择文字、剪贴板摘录、PDF/网页入口仍保留。JATS 原版结构保留章节、表格、上下标、图注、内部引用；复杂公式显示核对提示。独立中文/双语段落仍基于原有文字提取，图表需切回原文。
- ReaderPanel 共用字号、字体、行距、页边距、背景、关键词搜索、进度滑块、每文档进度及系统打印/另存PDF入口。设置在本机偏好中，仅存设置与散列键的滚动比例。非同步、非医学数据存储。
- 本地模型 Google ML Kit 英译中按段落对齐（首次 Wi-Fi 下载）；不改变外部 AI 模块。医学机器译文需核对。
- 本地 HTML 白名单与 CSP；禁用 JS、网络、文件/内容访问。仅显式操作下载公开资源（固定 Europe PMC 资源包及精确微信图片域名，不跟随重定向，不传 API 密钥），大小限制、图片类型和像素校验、ZIP 不落盘。图片未加载时显示占位；不保证所有原始图像可取得。
- 已收藏资料可打开全屏阅读器，公众号 HTML 保留结构而非任意原始 CSS；系统打印界面由用户选择保存为PDF。原始记录不自动改写。说明书章节同样可打开。
- PDF 原版是逐页渲染的第一版，不是 Jetpack PDF Viewer 完整工具包；远程PDF仍由原网页入口打开。本地选择 PDF 不自动入库或上传。

## 未完成
智能混合 PDF 重排、扫描 OCR 排版、连续页预取、PDF 原版标注、电子书 EPUB、全文自动目录面板、沉浸式工具栏、左右分页、批注/高亮/引用笔记、翻译永久缓存、整篇公众号资源永久归档与自动PDF入库、自动图像下载覆盖、出版社精确版式与数学公式渲染、原版PDF下载和完整原件入库。尚无构建、设备或网络端到端验证；不得将源码阶段视为全部功能验收。

## 参考与许可
- Europe PMC https://europepmc.org/RestfulWebService （全文和资源仅限可访问与授权范围）
- NCBI JATS https://github.com/ncbi/JATSPreviewStylesheets （设计参考，未直接复制）
- Read You、Readium Kotlin、Mozilla Readability、PDF.js 为设计参考，未整包集成
- Jsoup MIT https://jsoup.org/ ，新依赖 org.jsoup:jsoup:1.23.2
- Android PDF API https://developer.android.com/reference/android/graphics/pdf/PdfRenderer
- Google ML Kit https://developers.google.com/ml-kit/language/translation/android

## 后续验收
合成 JATS 图表、上下标与引用；非可信 HTML 脚本、导航、外部请求、ZIP 限制；PMC 可用和无资源情形；长篇公众号原图/图文缺失、保存PDF分页；Android 17 安全区域与横竖屏；阅读设置和进度；本地 PDF 加密/大文件；原始用药说明书及剂量单位译文人工核对。3项纯逻辑测试已编写，未运行。


## 第二批源码：长期归档与阅读
- 公众号按实际 DOM 正文收集全部可识别图片位置，最多120张/16MB图片总量、5MB网页快照、24MB派生PDF及36MiB单篇附件总量。超限、无法访问、非允许域名、动态组件等标为部分；不绕过登录/验证。原始网页快照只归档，绝不执行。静态结构清洗后另存HTML，图片按原URL对应；自动生成 A4 原生文字布局PDF，表格逐行表示，非原版CSS精确复刻。用户核对后使用现有事务一次提交原件、图片、HTML、PDF；大附件384KiB分块、SHA256校验、现有AES-GCM加密Vault；备份包括归档分块但仍受40MB总附件限制。
- 离线阅读已入库图文和PDF，不需要重新下载。系统另存PDF由用户选择，外部文件不受本机Vault保护。
- 沉浸阅读隐藏应用顶部及普通底部工具栏，保留退出按钮；系统安全区仍保留。左右滑动按屏推进（纵向内容不变，保留小幅重叠），不是CSS书籍分页；仍可上下滚动、放大及核对宽表。
- PMC段落及说明书章节/摘录使用原文内容、顺序、翻译引擎版本和目标语种的哈希键；译文独立Android Keystore AES-GCM + AtomicFile，成功完整翻译才保存，无自动过期，重新打开先查询缓存。可手工清除；清空全部数据也清除；卸载、设备密钥丢失或清除应用数据会丢失。缓存不随现有加密备份迁移。译文仍为机器翻译，不进入审方规则。
- 本轮仅源码，3项新单测未运行；真实公众号、Android PDF排版、超长文、手势冲突和加密恢复需要后续实机测试。仍未实现复杂PDF重排、精确原版公众号CSS、视频等动态资源、自动目录与高亮。
