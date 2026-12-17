package com.example.dengbaoevidence.data

data class EvidenceSnapshot(val device: DeviceEntity, val record: EvidenceItemWithPhotos) {
  val id get() = record.item.id
  val group get() = record.item.batchGroup(device.typeName)
}

class BatchEvidencePlan internal constructor(
  val projectId: Long,
  val group: BatchGroup,
  val targets: List<EvidenceSnapshot>,
  val source: EvidenceSnapshot?,
  val note: String,
  val conclusion: EvidenceConclusion?,
  val skipped: Int,
) {
  val affectedIds get() = targets.map { it.id }.toSet()
  val reviewedIds get() = affectedIds + listOfNotNull(source?.id)
}

enum class EditKind { BATCH, MOVE, REORDER }

class EvidenceEdit internal constructor(
  val kind: EditKind,
  val before: List<EvidenceSnapshot>,
  val after: List<EvidenceSnapshot>,
  val skipped: Int = 0,
) {
  val count get() = after.size
  val itemIds get() = after.map { it.id }.toSet()
  val projectId get() = after.first().device.projectId
  val deviceId get() = after.first().device.id
  val message get() = when (kind) {
    EditKind.BATCH -> "已写入 $count 项，跳过 $skipped 项"
    EditKind.MOVE -> "照片已移至“${after.last().record.item.name}”"
    EditKind.REORDER -> "照片顺序已调整"
  }
}

internal fun buildBatchPlan(
  projectId: Long,
  group: BatchGroup,
  rows: List<EvidenceSnapshot>,
  selectedIds: Set<Long>,
  note: String,
  conclusion: EvidenceConclusion?,
  source: EvidenceSnapshot?,
  busyIds: Set<Long>,
): BatchEvidencePlan {
  require(note.isNotBlank()) { "请填写备注" }
  require(conclusion != EvidenceConclusion.NOT_APPLICABLE) { "不能批量设置不适用" }
  require(rows.isNotEmpty() && rows.all { it.device.projectId == projectId && it.group == group }) {
    "仅支持同项目、同类型、同名且核查方式相同的取证项"
  }
  require(selectedIds.isNotEmpty() && rows.map { it.id }.toSet().containsAll(selectedIds)) { "请选择有效的取证项" }
  if (source != null) {
    require(source.device.projectId == projectId && source.group == group &&
      !source.record.item.excludedFromBatch() && source.id !in busyIds && source.record.item.note == note) {
      "来源备注或核查方式已变化，请重新选择"
    }
  }
  val targets = rows.filter { it.id in selectedIds && it.record.canReceiveBatchNote(it.id in busyIds) }
  require(targets.isNotEmpty()) { "没有可写入的空白项，请重新选择" }
  require(targets.distinctBy { it.device.id }.size == targets.size) { "同一设备存在重名项，请分别核查" }
  return BatchEvidencePlan(projectId, group, targets, source, note, conclusion, rows.size - targets.size)
}

internal fun validatePhotoOrder(current: List<PhotoEntity>, ids: List<Long>) {
  require(current.size == ids.size && ids.toSet() == current.map { it.id }.toSet()) { "照片列表已变化，请重新排序" }
  require(ids != current.map { it.id }) { "照片顺序没有变化" }
}
