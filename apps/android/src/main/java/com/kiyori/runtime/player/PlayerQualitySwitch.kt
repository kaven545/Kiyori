package com.kiyori.runtime.player

internal fun playerQualityReplacement(current: PlayerMediaRequest, resolved: PlayerMediaRequest, quality: Int): PlayerMediaRequest {
    require(resolved.selectedQuality == quality && resolved.bilibiliCid == current.bilibiliCid && resolved.source == current.source) {
        "画质解析返回了其他视频或画质"
    }
    return resolved.copy(requestId = current.requestId,
        qualityOptions = (current.qualityOptions + resolved.qualityOptions).distinctBy { it.id }.sortedByDescending { it.id })
}

/** 正在提交的用户 seek 优先于迟到的旧播放快照，画质加载不能把新目标覆盖回旧位置。 */
internal fun playerQualityStartPosition(state: PlayerSessionState): Double =
    state.pendingSeekTargetSeconds ?: state.positionSeconds
