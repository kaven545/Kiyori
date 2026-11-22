package com.kiyori.feature.camera

/** 搜题球专用宿主：独立任务、不进最近任务；结束时移除整个任务，返回点击搜题球前的应用。 */
class PhotoFloatingWorkbenchActivity : PhotoWorkbenchActivity() {
    override fun closeWorkbench() = finishAndRemoveTask()
}
