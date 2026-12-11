# 2026-11-24 风格预览与两项修复

## HTML 样图

- `index.html`：两版对照。
- `a-soft.html`：柔和卡片，较大的圆角与浅色调层次。
- `b-compact.html`：紧凑列表，较少留白和更高信息密度。
- 每版可切换项目、设备、设置页，以及纸张蓝和珊瑚红。仅包含示例资料，不读取 App 数据；尚未将这套新风格应用到 Android 页面。

## 已写入工作副本的修复

1. 保存到相册：App 私有原图只读；新建相册副本的 MediaStore 日期使用当前保存时间。JPEG、PNG、WebP 的日期元数据只在新相册副本上调整，保留图像像素、方向和其他元数据；HEIC/HEIF 不重写内嵌 EXIF，仅登记相册日期，实际手机排序需验收。失败只清理本次新建的相册文件，不触碰原图和其他相册图片。
2. 备注：输入值保留文本、选择范围和输入法组合状态；仅文本变化时提交后台自动保存，移动光标或更新组合状态不触发文本重写。编辑状态可恢复；数据库、数据层和业务保存流程未修改。

## 验证

- `testDebugUnitTest assembleDebug assembleDebugAndroidTest lintDebug --offline --no-configuration-cache` 成功，30 个既有 JVM 测试全部通过；lint 0 错误、4 条既有警告和 2 条提示。
- 新增设备回归测试：`GalleryPhotoSaverTest` 验证新副本日期、原图字节和日期不变、旋转与像素保留；`EvidenceNoteEditingTest` 验证中间插入全/半角括号、移动光标和后台保存。
- 当前没有连接手机，新增设备测试仅编译，未执行；特定中文输入法的组合输入问题仍需真机复现和验证。
- HTML 两版的页面切换、分组展开、主题色、提醒开关、320/390px 布局及无 JavaScript 错误均经浏览器检查。
- 没有构建新的正式 Release，`release/Aster-v1.10.0-release.apk` 保留原文件；版本号尚未变更。资料导入未实现。
