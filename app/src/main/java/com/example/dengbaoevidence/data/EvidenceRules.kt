package com.example.dengbaoevidence.data

// v7 has no "explicitly chose compliant" flag. A blank default is not evidence.
data class EvidenceState(
  val conclusion: EvidenceConclusion,
  val note: String,
  val photoCount: Int,
  val keyScreenshot: Boolean,
) {
  val hasEvidence get() = photoCount > 0 || note.isNotBlank()
  val isRecorded get() = hasEvidence || conclusion == EvidenceConclusion.NOT_APPLICABLE
  val hasProtectedConclusion get() = hasEvidence || conclusion != EvidenceConclusion.COMPLIANT

  fun needsKeyScreenshot(reminders: Boolean) = reminders && keyScreenshot &&
    conclusion != EvidenceConclusion.NOT_APPLICABLE && photoCount == 0

  fun canAcceptIncomingConclusion(incoming: EvidenceState, explicitlySelected: Boolean = false) =
    incoming.hasProtectedConclusion && (!hasProtectedConclusion || explicitlySelected)

  fun conflictsWith(incoming: EvidenceState) = conclusion != incoming.conclusion &&
    incoming.hasProtectedConclusion && !canAcceptIncomingConclusion(incoming)
}

fun progressPercent(recorded: Int, total: Int): Int? = when {
  total <= 0 -> null
  recorded >= total -> 100
  else -> (recorded.toLong() * 100 / total).toInt()
}

fun DeviceWithItems.hasScreenshotRequirement() = device.requiresEvidence &&
  items.any { it.item.isKeyScreenshot && !it.item.isNotApplicable }

enum class EvidenceFilter(val label: String) {
  ALL("全部"), NON_COMPLIANT("不符合"), COMPLIANT("符合"), NOT_APPLICABLE("不适用"),
  UNRECORDED("未记录"), MISSING_KEY("缺关键截图");

  fun matches(item: EvidenceItemWithPhotos, reminders: Boolean): Boolean = with(item.state) {
    when (this@EvidenceFilter) {
      ALL -> true
      NON_COMPLIANT -> conclusion == EvidenceConclusion.NON_COMPLIANT
      COMPLIANT -> isRecorded && conclusion == EvidenceConclusion.COMPLIANT
      NOT_APPLICABLE -> conclusion == EvidenceConclusion.NOT_APPLICABLE
      UNRECORDED -> !isRecorded && !item.item.excludedFromProgress
      MISSING_KEY -> needsKeyScreenshot(reminders)
    }
  }
}

val DeviceEntity.isProjectOverview: Boolean get() = typeName.trim() == "项目整体情况"

/** A display name alone is never enough to identify interchangeable evidence. */
data class BatchGroup(val typeName: String, val normalizedName: String, val verificationMethod: String)

fun EvidenceItemEntity.batchGroup(typeName: String) =
  BatchGroup(typeName, normalizedProjectImportName(name), verificationMethod)

fun EvidenceItemEntity.excludedFromBatch() = name.trim() == "其他" || excludedFromProgress || isTemporary

fun EvidenceItemWithPhotos.batchLockReason(busy: Boolean = false): String? = when {
  item.excludedFromBatch() -> "保留项、非进度项或临时项"
  busy -> "有草稿或保存任务"
  photos.isNotEmpty() -> "已有照片"
  item.note.isNotBlank() -> "已有备注"
  item.isNotApplicable -> "已标不适用"
  !item.isCompliant -> "已标不符合"
  else -> null
}

fun EvidenceItemWithPhotos.canReceiveBatchNote(busy: Boolean = false) = batchLockReason(busy) == null
