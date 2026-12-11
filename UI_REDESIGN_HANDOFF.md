# Aster UI 改版交接文档

> 写给接手的开发者（人或 AI）。读完这份文档，应当不需要再看之前的对话就能继续做。
> 交接时间：2026-11-19。
>
> 实施更新（2026-11-19）：第 4 节的界面改版已在 `ui-redesign` 工作副本完成。
> 项目列表、项目概览、设备分组、设备取证进度、取证项详情、照片查看、模板和设置页均已接入共享样式。
> 追加需求已完成：网页浏览包压缩顶部区域，设备类型筛选改为下拉多选；设置页按外观、备份与导出、模板管理、存储信息重新分组。
> 数据层、ViewModel、导航、系统相机、数据库和导出实现未修改；v1.9.0 原目录未修改。未提交 Git、未推送或发布。
> 2026-11-20 用户授权：版本号已更新为 1.10.0 / 38，并启用用户原画适配的水彩紫菀图标与独立单色主题图标。正式包位于 `release/Aster-v1.10.0-release.apk`；真实设备手动验收仍待完成。

### 本次验证结果

- 使用 Android Studio 自带 JDK 25.0.3、SDK API 36，离线构建成功，未新增依赖。
- `testDebugUnitTest`：30 个测试全部通过。
- `assembleDebug`、`assembleDebugAndroidTest`、`assembleRelease`：成功；Release APK 包名为 `com.walter.dengbaoevidence`，签名校验通过且证书与原 v1.9.0 正式包一致。
- `lintDebug`：0 错误、4 条既有警告、2 条提示（Manifest、SDK 目录、数据层和模板页既有状态声明）；共享组件的 modifier 参数警告已修复。
- 未连接手机，也没有可用模拟器，因此尚未执行 `connectedDebugAndroidTest` 或真机视觉验收。
- 预览安装包：`app/build/outputs/apk/debug/app-debug.apk`，应用包名带 `.debug`，可与正式版并存。
- 正式 Release 已更新为 1.10.0 / 38；安装包与 SHA-256 文件保存在 `release/`，未上传或发布。


---

## 0. 一句话目标

在**不改任何功能和数据逻辑**的前提下，把 Aster（等保现场取证 Android App）的界面按效果图美化：统一视觉规范，重排项目页和设备页，让取证项状态更易读，照片查看页加毛玻璃。

**效果图**：[`docs-ui-mockup/aster-ui-redesign.html`](docs-ui-mockup/aster-ui-redesign.html)，用浏览器打开。左边是按 v1.9.0 代码还原的「改版前」，中间是「改版后」，右边写了具体改了什么。**实现时以效果图为准**，本文档第 4 节把效果图逐条翻译成了 Compose 规格。

---

## 1. 目录与版本（重要）

| 路径 | 说明 |
|---|---|
| `~/Documents/ChatGPT/code/Aster/Aster-Mac-Migration-v1.9.0/` | **v1.9.0 原版，禁止修改。** 用户明确要求不要动它。 |
| `~/Documents/ChatGPT/code/Aster/Aster-v1.10.0-UI/` | **新的工作目录**，是 v1.9.0 的完整拷贝（不含 `.gradle`、`.kotlin`、`build/` 等缓存），所有改版代码只写在这里。 |
| `Aster-v1.10.0-UI/DengBaoEvidence/` | Android 项目根目录（本文档就在这里）。 |
| `Aster-v1.10.0-UI/DengBaoEvidence-release-signing/` | 正式签名密钥，`keystore.properties` 用相对路径引用它。**敏感，不要上传、不要提交 Git。** |
| `Aster-v1.10.0-UI/签名私密材料/` | 签名材料原件，同样敏感。 |

### Git

- 新目录里执行过 `git init`，分支名 `ui-redesign`。
- 唯一的提交 `a3d78b6 Baseline: v1.9.0 snapshot` 就是原始 v1.9.0 代码。
- 后续所有改动都没有提交，用 `git diff` / `git status` 就能看到全部改版内容。
- `.gitignore` 已经排除了 `keystore.properties` 和 `*.jks`。

### 版本号（已确认并更新）

2026-11-20 用户明确要求构建 1.10.0 正式版，`app/build.gradle.kts` 已设为 `versionCode = 38`、`versionName = "1.10.0"`；README 和版本树已同步。正式包名与签名沿用 v1.9.0。

---

## 2. 用户已经做出的决定（不要再提）

1. **不做深色模式。** `MainActivity.kt` 里写死的 `darkTheme = false` 是有意为之，不要删，也不要建议做深色主题。
2. **毛玻璃只用在照片查看页。** 其他页面保持「纸张」风格的实色卡片，不要到处加半透明。
3. **两套主题色都要保留**：「珊瑚红」(`CLASSIC`) 和「纸张蓝」(`PAPER_BLUE`，默认)。所有新组件必须从 `MaterialTheme.colorScheme` 和 `LocalEvidenceColors` 取色，不能写死某一套的色值。
4. **不改功能、不改数据库。** 不改 Room 实体、DAO、导出逻辑、ViewModel 的业务方法。纯 UI 改动。

---

## 3. 已完成的部分

基础规范和共享组件已接入各界面；下文 3.1–3.4 说明保留的组件规格。

### 3.1 `theme/Type.kt`（已改）

- 补齐了完整的字体层级：`headlineSmall 24/30 Bold`、`titleLarge 20/26 Bold`、`titleMedium 16/22 SemiBold`、`titleSmall 15/20 SemiBold`、`bodyLarge 16/24`、`bodyMedium 14/20`、`bodySmall 12/17`、`labelLarge 14/20 Medium`、`labelMedium 12/16 SemiBold`、`labelSmall 11/14 SemiBold`。
- 新增扩展函数 `TextStyle.tabular()`：开启等宽数字（`fontFeatureSettings = "tnum"`）。所有 `5/8`、`68%`、`3 张` 这类数字都应该用它，数字变化时才不会左右跳。
- **目的**：界面里不再到处写 `fontWeight = FontWeight.SemiBold`，直接选对应的 style。
- 注意：`titleLarge` 从原来的 24sp 改成了 20sp（顶栏标题原来偏大），`titleMedium` 从 17 改成 16。

### 3.2 `theme/Theme.kt`（已改）

- **圆角按层级分**：`extraSmall 6dp`（小标签）、`small 10dp`、`medium 14dp`（缩略图、按钮块、输入框）、`large 20dp`（页面级卡片）、`extraLarge 28dp`（对话框、底部面板）。原来只有 8/12/18 三档，徽章还单独写死了 4dp。
- **间距规范**：新增 `Spacing` 数据类和 `LocalSpacing`，值为 `xs 4 / s 8 / m 12 / l 16 / xl 24`。新代码只用这五个值，不要再出现 5、7、9、11、15dp 这种零散值。
- 给两套浅色配色补上了 `surfaceContainerLow/surfaceContainer/surfaceContainerHigh`（都等于 surface）。**原因**：M3 默认的这几个颜色带一点淡紫色，对话框、下拉菜单、底部面板会显得和纸张色不搭。现在它们统一成卡片底色。
- 珊瑚红主题也补了 `onSurfaceVariant`、`outline`、`outlineVariant`。

### 3.3 `theme/AppAppearance.kt`（已改）

`EvidenceColors` 新增两个字段，两套主题都已填值：

| 字段 | 纸张蓝 | 珊瑚红 | 用途 |
|---|---|---|---|
| `notApplicable` | `#A9ABB4` | `#A6A6A0` | 「不适用」结论的灰色 |
| `pending` | `#B6B8C0` | `#B9B9B3` | 「未记录」项的空心圆圈颜色 |

现有字段里改版要重点用到的：`success`/`successSoft`（符合）、`danger`/`dangerSoft`（不符合、缺关键截图）、`warning`/`warningSoft`（**只**用于「无法取证」）、`keyScreenshot`（「关键」标签，纸张蓝是主题蓝，珊瑚红是珊瑚色）、`neutralSoft`（「临时」标签底色）、`progressTrack`（进度条底色）、`divider`、`photoBorder`。

### 3.4 `ui/main/Components.kt`（新文件，已写好）

所有界面共用的组件，都是 `internal`：

| 组件 | 说明 |
|---|---|
| `PageMargin` | 页面左右边距常量，16dp |
| `PageTopBar(title, subtitle?, onBack?, scrollBehavior?, actions)` | 扁平顶栏：底色等于页面背景色，内容滚到下面时变成卡片色（需要传 `TopAppBarDefaults.pinnedScrollBehavior()`，并给 Scaffold 加 `Modifier.nestedScroll(scrollBehavior.nestedScrollConnection)`）。可带一行副标题。 |
| `BackButton(onBack)` | 返回按钮。**原来 MainScreen.kt 里的私有 `BackButton` 已删除，现在用这个。** |
| `OverflowAction` + `OverflowMenu(actions, enabled)` | 顶栏右侧的「⋮ 更多」下拉菜单，`destructive = true` 的项显示红色。用来收纳改名、删除这类低频操作。 |
| `SectionCard(modifier, shape, contentPadding, content)` | 页面级卡片：卡片底色、20dp 圆角、无阴影、内边距 16dp。 |
| `groupedRowShape(index, count, radius = 20.dp)` | 让 LazyColumn 里多个相邻 item 拼成一张圆角卡：第一个只圆上角，最后一个只圆下角，中间直角。 |
| `StatusChip(text, foreground, background)` | 胶囊形状态标签（替代原来 4dp 圆角的 `StatusBadge`）。 |
| `OutlinedTag(text, color)` | 描边小标签，用于「关键」。 |
| `FilledTag(text, foreground, background)` | 实心小标签，用于「临时」「无法取证」。 |
| `StatusDot(color, hollow)` | 10dp 状态圆点；`hollow = true` 时是空心圆圈（未记录）。 |
| `SlimProgress(progress, color, height = 4.dp)` | 细圆角进度条，数值变化时有动画。 |
| `CountText(text, color)` | 等宽数字文本。 |
| `EmptyState(icon, title, supporting)` | 空状态。**原来 MainScreen.kt 里的私有 `EmptyState` 已删除，现在用这个**（图标底色改成了 primaryContainer、20dp 圆角）。 |
| `ActionRow(icon, title, supporting?, trailing?)` | 图标块加标题加说明的一行，用于导出底部面板，也可用在设置页。 |

**实施状态**：旧的 `StatusBadge` 已移除，使用 `StatusChip`/`FilledTag`/`OutlinedTag`。

---

## 4. 界面实施规格（已实现，保留作验收参考）

下面每个界面都写了「现在是什么样」「要改成什么样」。代码位置都在 `app/src/main/java/com/example/dengbaoevidence/` 下。

### 4.1 项目列表页 `ProjectsScreen`（MainScreen.kt 约 132 行起）

**现在**：居中标题「我的项目」，顶栏白底；列表上方有个「现场取证 / 把每次测评的照片和记录整理在一起」小标题；项目卡片 1dp 阴影；右下角浅色加号悬浮按钮。

**改成**：
- 顶栏用 `PageTopBar(title = "我的项目", subtitle = "共 N 个项目")`，右侧保留设置按钮。去掉列表顶部的「现场取证」小标题（底部导航栏已经有「现场取证」这几个字，UI 测试 `ProjectsScreenTest` 依赖这几个字，仍然能通过）。
- 项目卡片：`Surface(onClick, shape = large, color = surface)`，**去掉阴影**。左边是 48dp 的 `primaryContainer` 圆角块，里面放文件夹图标；中间是项目名（`titleMedium`，最多 2 行）和一行 `bodySmall` 灰字：「9 台设备，创建于 2026年11月3日」；右边一个 chevron。卡片之间间距 12dp，列表左右边距 16dp。
- 悬浮按钮换成 `ExtendedFloatingActionButton`：主色底、白字，带加号图标和「新建项目」文字。
- 日期格式新增一个 `formatDate()`：`yyyy年M月d日`。原来的 `formatTime()` 如果没地方用了就删掉。
- （可选，不在效果图里）项目卡片显示完成度环。`ProjectSummary` 目前只有 `deviceCount`，要显示进度得改 DAO 查询。**这属于数据层改动，先不做**，除非用户要求。

### 4.2 项目页 `ProjectScreen`（约 236–508 行）—— 对应效果图第一组

**现在**：白色顶栏带「修改名称」和红色「删除」两个图标；列表最上面是一整块导出区（「导出项目浏览包 ZIP」实心按钮、说明文字、「导出关键设备截图 Word」描边按钮）；下面设备按类型分组，分组标题是白色条，设备行是页面底色，靠分割线隔开；浅色加号悬浮按钮。

**改成**：

1. **顶栏**：`PageTopBar(title = 项目名, subtitle = "创建于 2026年11月3日", onBack, scrollBehavior)`。右侧两个按钮：
   - 导出图标（建议 `Icons.Default.IosShare`，`contentDescription = "导出"`），点击打开**导出底部面板**；有导出任务进行中（`exportBusy`）或 `project == null` 时禁用。
   - `OverflowMenu`，两项：「修改项目名称」（`Icons.Default.Edit`）→ `showRenameDialog = true`；「删除项目」（`Icons.Default.DeleteOutline`，`destructive = true`）→ `showDeleteExportReminder = true`。同样在 `exportBusy` 时禁用。
2. **导出底部面板**（新增状态 `var showExportSheet by rememberSaveable { mutableStateOf(false) }`）：`ModalBottomSheet(containerColor = surface)`，内容：
   - 标题「导出项目文件」（`titleMedium`）。
   - `ActionRow(Icons.Default.Folder, "项目浏览包 ZIP", "在电脑浏览器中离线查看；originals 目录保存全部原图，thumbnails 仅用于网页预览")`，点击：关闭面板，然后 `pendingDefaultExport = DefaultExportTarget.PROJECT_PACKAGE`。
   - `ActionRow(Icons.AutoMirrored.Filled.Notes 或 Description, "关键设备截图 Word", "按设备汇总关键截图；设置了 Word 模板时追加在模板末尾")`，点击：关闭面板，然后 `pendingDefaultExport = DefaultExportTarget.WORD`。
   - 底部留出导航栏高度（`Modifier.navigationBarsPadding()`）。
   - **后面的流程完全不变**：仍然弹出原来的「选择导出位置」对话框，走原来的 `startExport` 和 `exportDirectoryPicker`。
   - 删除原来的 `ProjectExportActions` 组件。
3. **导出进度卡**：导出按钮移走后，进度得有地方显示。当 `exportingPackage || exportingWord` 时，在列表最上面插一张 `SectionCard`：一个 18dp 的转圈、标题「正在导出项目浏览包」或「正在导出 Word」、右侧 `CountText("$exportProgress%")`；下面是 `SlimProgress(exportProgress / 100f, primary)` 和一行 `exportProgressMessage`（`bodySmall` 灰字）。
4. **项目概览卡**（设备不为空时显示，放在进度卡下面）：`SectionCard`，横排：
   - 左边 76dp 的环形进度：`CircularProgressIndicator(progress = { animated }, strokeWidth = 8.dp, trackColor = progressTrack, strokeCap = StrokeCap.Round, gapSize = 0.dp)`，全部完成时用 success 色，否则用 primary；圆环中间是百分比数字（大号、粗体、等宽，「%」号字号小一点，**数字和 % 号要放在同一个 Text 或 Row 里**，否则会上下错开）。
   - 右边第一行「已记录 52 项，共 76 项」（52 加粗）。下面最多三行带彩色小圆点的统计：「9 台设备」（primary 点）；有设备缺关键截图时显示「1 台缺关键截图」（danger 色），没有时显示「关键截图已齐」（success 色）；有设备关闭了「需要取证」时显示「1 台无法取证」（warning 色）。
   - 数据计算：`recorded = devices.sumOf { it.recordedCount }`，`total = devices.sumOf { it.totalCount }`，缺截图设备数 `devices.count { it.missingKeyScreenshotCount > 0 }`，无法取证设备数 `devices.count { !it.device.requiresEvidence }`。
5. **小标题行**：左边「设备」（`titleSmall`），右边「按设备类型分组」（`bodySmall` 灰字）。
6. **每个设备类型一张卡**（替换原来的 `DeviceGroupHeader` + `DeviceRow` 两种 item）：
   - 建议每个类型做成**一个** lazy item（`key = "group_$typeName"`），里面是一张 `Surface(shape = large, color = surface)`，这样展开、收起可以用 `AnimatedVisibility` 做动画。
   - 卡片头部（整行可点，切换展开）：类型名（`titleSmall`，单行省略）、灰色「3 台」；右侧状态胶囊：有无法取证时显示 `StatusChip("无法取证 N", warning, warningSoft)`；有缺截图时显示 `StatusChip("缺截图 N", danger, dangerSoft)`，否则 `StatusChip("截图完整", success, successSoft)`；最右边一个展开/收起箭头，用 `animateFloatAsState` 旋转 180°，`contentDescription` 为「折叠」/「展开」。
   - 展开后每个设备一行，行与行之间用 `HorizontalDivider(color = divider)` 隔开：第一行是设备名（关闭了「需要取证」的设备名用灰色，后面加 `FilledTag("无法取证", warning, warningSoft)`），右边 `CountText("5/8")`，完成时用 success 色；第二行是 `SlimProgress`；缺关键截图时第三行显示红色小感叹号加「2 项关键截图未拍摄」。点击设备行仍然调用 `openDeviceFromProject(device.device.id)`。
   - **展开状态的保存逻辑不变**：仍然用 `AppSettings.setDeviceTypeExpanded(...)`。
   - **滚动位置保存/恢复逻辑不变**（`AppSettings.projectListScrollPosition` 那一套）。分组改成单个 item 后，已保存的旧 index 会对不上，第一次进入可能落到别的位置，这是可接受的一次性问题；index 越界时 `scrollToItem` 会自动处理。
7. **悬浮按钮**：`ExtendedFloatingActionButton`，主色底，「添加设备」。
8. 列表：`contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 96.dp)`，`verticalArrangement = spacedBy(12.dp)`。
9. 所有对话框（新建设备、改名、删除提醒、最终删除确认、选择导出位置）**去掉 `containerColor = PageBackground` 和 `shape = CardShape` 的覆盖**，用 M3 默认值（现在默认就是卡片色加 28dp 圆角，和底部面板一致）。

### 4.3 设备页 `DeviceScreen`（约 649–910 行）—— 对应效果图第二组

**现在**：白色顶栏带改名和删除图标；一块白色进度区（单色进度条、「本设备需要取证」开关、红字提醒）；取证项卡片**整张卡按状态染色**，再加左侧色条、白字实心状态徽章，「关键」用橙色徽章（和「未记录」同色，容易混淆）；右下角加号悬浮按钮（会挡住最后一项的相机按钮）。

**改成**：

1. **顶栏**：`PageTopBar(title = 设备名, subtitle = 设备类型名, onBack)`。右侧：一个「+」按钮（`contentDescription = "临时添加取证项"` → `showAddDialog = true`），加上 `OverflowMenu`：「修改设备名称」、「删除设备」（destructive）。**去掉悬浮按钮。**
2. **进度卡** `SectionCard`：
   - 第一行：左边「取证进度」（`titleSmall`），右边大号「5」（`titleLarge` 等宽）加灰色「 / 8」。
   - **按状态分段的进度条**（10dp 高，段与段之间留 3dp 空隙，每段 3dp 圆角）：按数量比例分成四段，各段颜色是符合 = success、不符合 = danger、不适用 = notApplicable、未记录 = progressTrack；数量为 0 的段不画；全部为 0 时画一整条 track。用 `Row` 加 `Modifier.weight(count.toFloat())` 实现即可。
   - 图例（一行，放不下就换行，可用 `FlowRow`）：四个小方块，分别是「符合 3」「不符合 1」「不适用 1」「未记录 3」，数字加粗、等宽。
   - 统计只算 `device.progressItems`（排除了不计入进度的项）：未记录 = `!isRecorded`；已记录的再按 `item.conclusion` 分成 COMPLIANT / NON_COMPLIANT / NOT_APPLICABLE。
   - `missingKeyScreenshotCount > 0` 时显示一条提醒：`dangerSoft` 底色、14dp 圆角、红色感叹号加「2 项关键截图还没拍」。
   - 分割线下面是开关行：「本设备需要取证」，副文字「关闭后不再提醒缺关键截图，不影响取证进度」，加一个 Switch，回调仍然是 `viewModel.setDeviceRequiresEvidence(deviceId, it)`。
3. **取证项列表**：所有项看起来像**一整张白色卡片**。用 `itemsIndexed`，每项的 shape 用 `groupedRowShape(index, count)`，第二项起顶部画一条分割线（左侧缩进约 38dp，和文字对齐）。
4. **取证项行** `EvidenceRow`（需要新增参数 `requiresEvidence = device.device.requiresEvidence`）：
   - 先算 `missingKey = requiresEvidence && item.isKeyScreenshot && !item.isNotApplicable && photos.isEmpty()`（和 `DeviceWithItems.missingKeyScreenshotCount` 的规则一致）。
   - 左边 `StatusDot`：
     - 未记录：空心圆圈，`missingKey` 时用 danger 色，否则用 pending 色；
     - 符合：success 实心；不符合：danger 实心；不适用：notApplicable 实心。
   - 第一行：取证项名（`bodyLarge` 加 Medium 字重，最多 2 行），后面跟标签：`isKeyScreenshot` 时 `OutlinedTag("关键", keyScreenshot)`，否则 `isTemporary` 时 `FilledTag("临时", onSurfaceVariant, neutralSoft)`。
   - 第二行（元信息，间距 10dp）：
     - 状态文字（`labelMedium`，颜色和圆点一致）：未记录时，`missingKey` 显示「关键截图未拍」（红），否则「未记录」（灰）；已记录时显示「符合」「不符合」或「不适用」。**原来的「已记录·符合」这类文案去掉「已记录·」前缀。**
     - 有照片时：小图片图标加等宽数字张数；
     - 有备注时：小备注图标加「备注」；
     - 已记录但仍然 `missingKey` 时（比如只写了备注、没拍关键截图），额外加红色「缺关键截图」。
   - 右边**相机按钮**：46dp、14dp 圆角的方块（`Surface(onClick, shape = RoundedCornerShape(14.dp))`）。平时用 `primaryContainer` 底加 `onPrimaryContainer` 图标；`missingKey` 时改用 `primary` 实心底加白色图标。`contentDescription = "拍摄${name}"`，点击 `onCapture()`。
   - 整行可点 → `onOpenItem`。
5. 列表 `contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 32.dp)`；进度卡和列表之间留 12dp。

### 4.4 取证项详情页 `EvidenceItemScreen`（约 912–1117 行）

效果图里没有画这一页，但要和整体规范一致：

1. 顶栏 `PageTopBar(title = 取证项名, onBack)`，右侧保留 `SaveStatusLabel`。
2. 内容区：左右边距 16dp，卡片之间 12dp，每块都用 `SectionCard`（替换原来的白色通栏加 10dp 灰缝）。顺序不变：核查结论 → 取证照片 → 文字备注 → 核查方式。
3. **核查结论**：保留 `SingleChoiceSegmentedButtonRow`，但每个按钮选中时用对应的颜色：符合用 `successSoft` 底加 `success` 字，不符合用 `dangerSoft` 加 `danger`，不适用用 `neutralSoft` 加 `onSurfaceVariant`（通过 `SegmentedButtonDefaults.colors(activeContainerColor = …, activeContentColor = …)` 逐个传）。切换时加一次触感反馈：`LocalHapticFeedback.current.performHapticFeedback(HapticFeedbackType.SegmentTick)`；如果当前 Compose 版本没有 `SegmentTick`，就用 `HapticFeedbackType.LongPress`。
4. **取证照片**：标题行「取证照片」加右侧 `CountText("N 张")`。
   - 没有照片：一个 112dp 高、`photoBorder` 描边、14dp 圆角的框，里面居中放灰色图片图标、「还没有照片」、「用下方按钮拍摄或从相册导入」。
   - 有照片：保留横向缩略图（142×106，圆角改成 14dp），序号角标改成左上角内缩 6dp 的小圆角半透明黑块。
   - **拍照和相册按钮移到页面底部的固定操作栏**（Scaffold 的 `bottomBar`）：卡片色底、顶部一条分割线、`navigationBarsPadding()`；左边 `OutlinedButton`「从相册导入」（导入中显示转圈并禁用），右边更宽的 `Button`「拍摄照片」（已有照片时显示「继续拍摄」），两个按钮都 48dp 高。卡片里原来的那几个 TextButton 删掉。
   - **键盘问题**：输入备注时键盘会盖住底栏。做法：`val imeVisible = WindowInsets.isImeVisible`（需要 `@OptIn(ExperimentalLayoutApi::class)`），键盘弹出时不显示 bottomBar；内容 Column 用 `Modifier.padding(padding).consumeWindowInsets(padding).imePadding().verticalScroll(...)`，这样输入框不会被键盘挡住。（`AndroidManifest` 里是 `adjustResize`，但开了 edge-to-edge 之后不会自动缩放窗口。）
5. **文字备注**：标题行是备注图标、「文字备注」（`titleSmall`）、灰色「（选填）」；`OutlinedTextField` 圆角 14dp，其余参数和自动保存逻辑不变。
6. **核查方式**：标题「核查方式」（`titleSmall`），正文用 `SelectionContainer` 包住，保持不变。

### 4.5 照片查看页 `PhotoViewerScreen.kt` —— 对应效果图第三组

**现在**：纯黑背景，照片按 Fit 显示；顶部一条 62% 透明度的黑条（返回、项目名、保存、删除、「1 / 2」）；有多张照片时底部一条 50% 透明度的黑条，放左右箭头。

**改成**（所有手势、缩放、保存、删除、权限逻辑**一律不动**，只改外观）：

1. **模糊背景**：在照片下面再铺一层**同一张照片**，`ContentScale.Crop` 铺满，`Modifier.blur(40.dp)`，`alpha` 约 0.55，下面垫黑色。
   - **必须判断系统版本**：`Modifier.blur` 在 Android 12（API 31）以下**什么都不做**，会直接显示一张清晰的铺满大图，非常难看。所以只在 `Build.VERSION.SDK_INT >= Build.VERSION_CODES.S` 时画这层，低版本保持纯黑。
   - 背景这层用 Coil 加载缩小的尺寸（比如 `.size(256)`），不要加载原图，省内存。
2. **顶部悬浮玻璃条**：距左右 12dp，放在 `safeDrawingPadding()` 之后，圆角 22dp；底色 `Color(0xFF1E202C).copy(alpha = 0.42f)`，1dp 描边 `Color.White.copy(alpha = 0.14f)`。内容依次是：返回、标题列（第一行取证项名 `titleSmall` 白色；第二行「第 1 张，共 2 张」或「1 / 2」，白色 70% 透明度）、保存按钮（保存中显示转圈）、删除按钮。原来最右边的「1 / 2」移到标题第二行。
3. **底部悬浮玻璃条**（只在 `photos.size > 1` 时显示）：样式同上，`navigationBarsPadding()` 后再距底 12dp。里面是**缩略图横排**（52dp 方块、12dp 圆角，`LazyRow`），当前张不透明并带 2dp 白色描边，其余 60% 透明度；点击缩略图设置 `selectedIndex = index`。**替换**原来的左右箭头按钮。
4. **关于「真毛玻璃」**：条子下面的模糊来自第 1 步的背景层，所以照片未放大时，条子落在模糊背景上，看起来就是毛玻璃；照片放大后滑到条子下面时，只是半透明，不会实时模糊。这是**有意的取舍**，原因见第 5 节。

### 4.6 设备类型模板页 `TemplateScreen.kt`、设置页 `SettingsScreen.kt`

效果图没有画。初始要求为风格统一；用户追加要求整理设置页后，设置页采用下列分组布局，模板页保留原结构：

- 顶栏都换成 `PageTopBar`（模板编辑页有返回，模板列表页是根页面、带底部导航）。
- `TemplateBackButton` 换成共享的 `BackButton`；`TemplateEmptyState` 换成共享的 `EmptyState`，然后删掉这两个私有函数。
- 设置页按「外观 / 备份与导出 / 模板管理 / 存储信息」分组，每组一张 `SectionCard`，操作行使用统一图标、标题、副文字和箭头。卡片间距 12dp，左右边距 16dp。
- 原图私有路径和存储细节移到「照片与存储说明」对话框，保留查看和选择复制；备份、导出、导入与 Word 模板的业务回调和禁用条件不变。
- 模板页的拖动排序逻辑（`draggedTemplateId`、`dragTemplate`、`graphicsLayer { translationY = … }`）**不要动**，只改行的外观：拖动中的行可以用 `shadowElevation = 6.dp` 加 primary 色 1dp 描边来提示。
- 对话框同样去掉 `containerColor`/`shape` 覆盖。
- 设置页的「外观」两个选项（`AppearanceChoiceRow`）保留原选择回调，已加 20dp 主题色圆点，并使用单选语义。

### 4.7 底部导航 `RootBottomBar.kt`

基本保持不变。如果顶栏改成和页面背景同色后视觉上不协调，可以把 `containerColor` 改成 `MaterialTheme.colorScheme.surface`（现在就是这个），再在上方加一条 1dp 的 `divider` 色线。函数名 `pinterestNavigationColors` 可以顺手改成 `navigationColors`。

### 4.8 收尾清理

- 删除 MainScreen.kt 里的 `StatusBadge`、`ProjectExportActions`、`DeviceGroupHeader`（被新组件替代后）、不再使用的 `CardShape`/`NeutralSoft` 等私有 getter，以及多余的 import。
- 在 `README.md` 里加一段 v1.10.0 说明：「界面改版，数据库版本不变，功能不变」。

---

## 5. 关键决定与原因

1. **没有引入 Haze 等毛玻璃库。** Haze 最新版是 2.1.0（2026-11 查询 Maven Central），2.x 的 API 和 1.x 不一样（官方文档里出现了 `hazeSource` 加 `hazeBlur(input = HazeInput.Backdrop(state), style = HazeBlurStyle { … })`，坐标和用法仍在变化）。为了这一个页面增加一个依赖、承担 API 变动风险，不划算。改用「模糊背景层 + 半透明条」实现，零依赖，视觉效果九成接近。**如果用户坚持要真毛玻璃**，再引入 Haze，先读它的官方文档确认 2.1 的正确坐标和 API。
2. **项目列表卡片暂不显示完成度环**：需要改 DAO 查询，超出「纯 UI」的范围。
3. **「关键」标签改用 `keyScreenshot` 色**：这个颜色主题里早就定义了，但 v1.9.0 没有用上，反而用了和「未记录」相同的橙色。
4. **橙色（warning）只表示「无法取证」**，红色（danger）只表示「不符合」和「缺关键截图」，绿色只表示「符合 / 完整」，灰色表示「不适用 / 未记录」。改版时任何地方都不要打破这个约定。

---

## 6. 构建与验证

环境（这台 Mac 已经具备）：JDK 25、`~/Library/Android/sdk`（`local.properties` 已指向它）、Gradle Wrapper 9.1.0、AGP 9.0.1、Compose BOM 2026.03.01、Material3、Kotlin 2.3.20。

```bash
cd ~/Documents/ChatGPT/code/Aster/Aster-v1.10.0-UI/DengBaoEvidence
```

快速编译检查（改完每个界面跑一次）：

```bash
./gradlew compileDebugKotlin --no-configuration-cache
```

完整验证（README 中的标准流程；Mac 上不需要 GBK 参数）：

```bash
./gradlew testDebugUnitTest assembleDebugAndroidTest assembleRelease lintDebug --no-configuration-cache
```

- Debug 包：`app/build/outputs/apk/debug/app-debug.apk`。包名带 `.debug` 后缀，可以和正式版并存，适合在手机上看效果。
- 正式包：`app/build/outputs/apk/release/app-release.apk`。只有改了 versionCode 才能覆盖安装 v1.9.0。**不要卸载手机上的正式版**，卸载会删除现场数据。
- UI 测试只有 `ProjectsScreenTest`，它检查界面上存在「现场取证」文字（底部导航栏的标签），改版后应该仍然能通过。

**手动验收清单**（装 debug 包后逐项看）：

- [ ] 两套主题（设置 → 外观）下，所有页面颜色都正常，没有写死某一套的颜色；
- [ ] 项目页：概览卡数字正确；导出底部面板两项都能走完导出流程；导出时进度卡显示；改名、删除在「更多」菜单里，删除仍然要两次确认；
- [ ] 分组展开/收起有动画，退出再进入时状态保留；从设备页返回后滚动位置大致保留；
- [ ] 设备页：分段进度条和图例数量正确（拿一台设备手动数一下）；关闭「需要取证」后红色提醒和红色相机按钮消失；顶栏「+」能临时添加取证项；
- [ ] 取证项页：三种结论切换颜色正确、有震动；底栏拍照和导入都正常；输入备注时键盘不挡输入框；
- [ ] 照片查看：Android 12 及以上有模糊背景，Android 11 及以下是纯黑；缩放、双击、拖动、保存、删除都正常；多张照片时缩略图能切换；
- [ ] 字体放到系统最大时，各页面不出现文字重叠（重点看项目页分组头部的胶囊标签，太挤时可以只显示一个）。

---

## 7. 文件改动一览

| 文件 | 状态 |
|---|---|
| `theme/Type.kt` | 已改（字体层级、`tabular()`） |
| `theme/Theme.kt` | 已改（圆角、`Spacing`/`LocalSpacing`、surfaceContainer 系列） |
| `theme/AppAppearance.kt` | 已改（`notApplicable`、`pending`） |
| `ui/main/Components.kt` | 新增（共享组件） |
| `ui/main/MainScreen.kt` | 已完成项目、设备、取证项界面与旧组件清理 |
| `ui/main/PhotoViewerScreen.kt` | 已完成（4.5） |
| `ui/main/TemplateScreen.kt` | 已完成（4.6） |
| `ui/main/SettingsScreen.kt` | 已完成（4.6） |
| `ui/main/RootBottomBar.kt` | 已完成分隔线与命名整理（4.7） |
| `app/build.gradle.kts` | 已更新为 1.10.0 / 38（第 1 节） |
| `README.md`、`VERSION_TREE.md` | 均已同步 1.10.0 正式版本说明 |
| `docs-ui-mockup/aster-ui-redesign.html` | 效果图（参考用，不参与构建） |
| `UI_REDESIGN_HANDOFF.md` | 本文档 |

不需要改的：`data/` 下所有文件、`EvidenceViewModel.kt`、`Navigation.kt`、`NavigationKeys.kt`、`CameraScreen.kt`（它调用系统相机，几乎没有自己的界面）、`AndroidManifest.xml`、数据库相关代码。


## 8. 网页与设置页追加整理（2026-11-19）

- 网页文件：`app/src/main/assets/project_viewer.html`；只调整展示与筛选面板交互，不改导出数据结构、照片路径和生成逻辑。
- 项目名与统计改为紧凑横排；创建和导出时间保留在「项目信息」中；设备类型改为下拉多选，保留选择后的焦点和面板滚动位置，支持 Escape 和点击外部关闭。
- 1366×768 窗口、8 种设备类型的合成样例：顶部 243px → 108px；内容工作区 525px → 660px。1024px、1440px 和 390px 宽度也已检查，无横向溢出。
- `tools/tests/project_viewer_smoke.cjs` 已验证紧凑高度、多选、结论筛选、项目详情、缩放、拖动、键盘切换、响应式控件及无 JavaScript 错误。
- 网页变化随新版 APK 中的模板一起导出；旧的 ZIP 和 index.html 不会自动变化，需要重新导出浏览包。
- 浏览器截图与可独立打开的合成预览位于忽略目录 `app/build/reports/pc-viewer/`。设置页尚待手机查看（当前没有连接设备）。


## 9. 水彩紫菀正式图标（2026-11-20）

- 用户提供的 JPEG 原画保留在 `docs-ui-mockup/watercolor-icon/source-watercolor.jpg`，`prepare_icon.py` 记录可复现的本地适配步骤：放大花头、收短并柔化花茎、保留水彩边缘、轻微提色与锐化；没有生成替代画作。
- `drawable-nodpi/ic_launcher_watercolor.png` 为带透明边缘的 1536px 自适应前景，主要画面位于中央 72dp 可见区域；米白背景与圆形、圆角裁切预览一致。
- 两份 adaptive icon XML 均加入独立的 `ic_launcher_monochrome.xml`，用于 Android 13 以上主题图标；更新五档密度的普通及圆形 PNG，并移除与 XML 同名的旧背景/前景 PNG，消除资源重名。
- 调整后的 1024px 图像及圆形、圆角、小尺寸预览均在 `docs-ui-mockup/watercolor-icon/`。


## 10. 2026-11-24 后续修复与两版风格样图

用户确认先实现相册保存日期和备注输入修复，再查看两版 FlClash 风格 HTML，暂不实现资料导入。

- 相册日期写入的是新建副本；App 原图文件只读取，不改内容、文件日期、EXIF 或数据库照片记录。JPEG/PNG/WebP 副本同步日期元数据，HEIC/HEIF 仅写相册登记日期。失败只清理本次新建文件。
- 备注输入改为保留文本、选择与输入法组合状态，仅文本变化时自动保存，不改数据库结构。
- 新增设备回归测试已编译，当前无连接设备，尚未验证特定输入法。
- 两版 HTML：`docs-ui-mockup/flclash-style/index.html`。A 为柔和卡片，B 为紧凑列表；均可查看项目、设备、设置三页与两套主题色。仅设计预览，没有接入 App。
- 30 个既有单元测试、Debug 与 Android 测试 APK 编译、lint 均通过；没有更新正式 Release、没有提交或推送。
