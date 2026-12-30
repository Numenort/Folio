# Folio

一款面向手机竖屏、性能优先、风格简洁优雅的原生 Android 本地文件管理器（Kotlin + Jetpack Compose）。

## 核心特性

- **真实文件系统 + 桌面导航体验**
  - 顶部可横向滑动面包屑路径栏（点击任意层级直达、长按复制或跳转路径）
  - 可折叠多标签页（最多 8 个），支持跨目录 / 跨标签页的持久浮动剪贴板（复制 / 剪切 / 一键粘贴）
  - 侧边栏快速切换内部存储、外置 SD 卡、常用目录（下载、相册、微信/QQ 文件）与自定义收藏夹
  - 舒适列表 / 紧凑桌面 / 网格预览三种视图密度，自然排序（`photo2` 排在 `photo10` 前），支持即时筛选与递归搜索
  - 支持自动 / 浅色 / 深色 / 纯黑 OLED 主题
- **交互式空间占用圆环图**
  - 自底向上子树缓存扫描：按文件夹真实递归占用绘制比例圆环
  - 点击圆环扇区或下方明细自动进入该文件夹并即时生成新的子目录圆环，点击圆环中心返回上级
- **覆盖常规存储 + SD 卡 + `/Android/data` 与 `/Android/obb`**
  - 内部存储与 SD 卡采用 Java NIO（`Files.newDirectoryStream` / `BasicFileAttributes` / `FileChannel.transferTo`）直读直写与原子移动
  - 支持 **Shizuku UserService**（常驻 Binder IPC，免 Root 高速读写 `/Android/data` 与 `/Android/obb` 并支持圆环统计）及 SAF 授权降级
  - 严格限制在用户存储范围，不暴露系统根目录 `/`
- **内置 Quick Look 与属性检验**
  - 图片双指缩放预览、128KB 分段流式文本/代码/日志预览（防大文件 OOM）
  - 异步统计文件夹总大小，按需计算文件 MD5 / SHA-256 校验和

## GitHub Actions 自动编译

本仓库已配置 [Android CI Build](.github/workflows/android-build.yml)：

- 每次推送到 `main` 分支或提交 PR 时，GitHub 会自动运行单元测试并编译 **Debug APK** 与 R8 裁剪后的 **Release APK**。
- 在 GitHub 仓库的 **Actions → 对应构建记录 → Artifacts** 中可直接下载 `Folio-APK-<run_number>`。
- 推送版本标签（例如 `git tag v1.0.0 && git push origin v1.0.0`）时，会自动创建 **GitHub Release** 并附上 APK。
- 如需自动产出已签名的 Release APK，可在仓库 `Settings → Secrets and variables → Actions` 中添加以下 4 个 Secret：
  - `FOLIO_KEYSTORE_BASE64`（`.jks` 证书文件的 Base64 编码）
  - `FOLIO_KEYSTORE_PASSWORD`
  - `FOLIO_KEY_ALIAS`
  - `FOLIO_KEY_PASSWORD`

## 本地构建

环境要求：JDK 21 + Android SDK（API 35）。

```bash
./gradlew testDebugUnitTest assembleDebug
```
