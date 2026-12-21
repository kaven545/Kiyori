package com.kiyori.data.preferences

/** 同批选中已在目标组的工具时，不改变它们在组内的位置。 */
internal fun movedToolIds(
    selection: Set<String>,
    membership: Map<String, String>,
    targetId: String,
): Set<String> = selection.filterTo(linkedSetOf()) { it in membership && membership[it] != targetId }
