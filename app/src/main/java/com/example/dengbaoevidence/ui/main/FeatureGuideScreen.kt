package com.example.dengbaoevidence.ui.main

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.example.dengbaoevidence.theme.LocalSpacing

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FeatureGuideScreen(onBack: () -> Unit) {
  val spacing = LocalSpacing.current
  Scaffold(topBar = { PageTopBar(title = "功能说明", onBack = onBack) }) { padding ->
    LazyColumn(
      modifier = Modifier.fillMaxSize().padding(padding),
      contentPadding = PaddingValues(PageMargin, spacing.s, PageMargin, spacing.l),
      verticalArrangement = Arrangement.spacedBy(spacing.m),
    ) {
      items(guideSections, key = { it.title }) { section ->
        SectionCard {
          Column(verticalArrangement = Arrangement.spacedBy(spacing.s)) {
            Text(section.title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
            section.paragraphs.forEach { paragraph ->
              Text(paragraph, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
          }
        }
      }
    }
  }
}

private class GuideSection(val title: String, vararg val paragraphs: String)

private val guideSections = listOf(
  GuideSection(
    "项目与设备",
    "在「我的项目」中新建项目并选择 S/A 等级。项目自动带有「项目整体情况」。点「添加设备」并选择设备类型，即可带入基础模板以及适用的 S3、A3 附加项。",
    "在项目右上角菜单可修改名称和等级。新等级用于之后添加的设备。已有设备可通过「补齐等级取证项」预览并添加缺失项。降级时保留已有取证记录。",
  ),
  GuideSection(
    "采集与浏览",
    "进入取证项，可拍照、从相册导入多张照片、填写备注，并选择符合、不符合或不适用。通过设备页右上角的加号可临时添加取证项。",
    "在设备页可预览备注和缩略图，也可筛选关键截图或不符合项。点缩略图看大图，左右滑动切换同一项的照片，双击或双指放大。大图页可将照片保存到相册。",
    "在项目页点「按取证项浏览」。可多选设备类型，再从汇总列表选择一个取证项，对照各台设备的结论、备注和照片。",
    "「本设备需要取证」控制缺少关键截图的提醒。关闭提醒后，仍可继续记录取证资料。",
  ),
  GuideSection(
    "维护模板",
    "在「设备类型模板」中可新增设备类型、复制模板、调整取证项顺序、标记关键截图并填写核查方式。模板改动用于之后添加的设备。",
    "「项目整体情况」和 S3、A3 附加模板的名称固定，内部取证项可维护。在设置中可导入或导出设备类型模板 JSON。",
  ),
  GuideSection(
    "同项目协作",
    "进入目标项目，从右上角菜单选择「导入项目浏览包」。选中要合并的设备，再选「完整导入」或「仅图片与备注」，核对预览后确认。",
    "同一设备的同一取证项会追加备注并去除内容相同的照片。完整导入时，本机无照片且备注为空的取证项会采用导入结论。有证据且结论冲突时，可在预览中选择采用哪一方的结论。",
  ),
  GuideSection(
    "导出关键截图 Word",
    "在项目页点导出，选择「关键设备截图 Word」。文档按设备汇总标记为关键截图的照片。可在选择保存位置时打开「压缩截图」，缩小本次导出的 Word。",
    "在设置中可选用自己的 DOCX 模板。导出时保留模板内容，并在其后的新一页插入关键截图。未选模板时直接生成文档。",
  ),
  GuideSection(
    "导出项目浏览包",
    "在项目页导出「项目浏览包 ZIP」。在电脑上解压并打开 index.html，即可离线查看照片、备注和结论。原始照片在 originals 目录。",
    "浏览页面的「资料工具」可将取证 Word 转成浏览包、合并同项目的浏览包、统一取证项名称、批量设置关键截图和导出 Word。",
  ),
  GuideSection(
    "本机存储与资料备份",
    "取证资料保存在手机本地，可以离线采集与浏览。在设置中可指定默认导出目录、查看照片存储说明和切换主题色。",
    "在设置中选择「备份当前数据」，可将全部项目的浏览包、关键截图 Word 和设备类型模板打成一份 ZIP。备份可解压后查阅，其中的单项目浏览包可在对应项目中导入。",
  ),
)
