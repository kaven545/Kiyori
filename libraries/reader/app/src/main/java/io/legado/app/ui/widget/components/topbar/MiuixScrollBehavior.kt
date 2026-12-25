package io.legado.app.ui.widget.components.topbar

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import top.yukonga.miuix.kmp.basic.ScrollBehavior


interface GlassTopAppBarScrollBehavior {
    // 滚动连接器
    val nestedScrollConnection: NestedScrollConnection

    // 折叠进度：0f 表示完全展开，1f 表示完全折叠。
    val collapsedFraction: Float

    // 内容滚入顶栏下方的重叠进度：pinned 顶栏下 collapsedFraction 恒为 0，依赖此值驱动雾面过渡。
    val overlappedFraction: Float
        get() = 0f
}

@OptIn(ExperimentalMaterial3Api::class)
class M3GlassScrollBehavior(
    val m3Behavior: TopAppBarScrollBehavior
) : GlassTopAppBarScrollBehavior {
    override val nestedScrollConnection: NestedScrollConnection
        get() = m3Behavior.nestedScrollConnection

    override val collapsedFraction: Float
        get() = m3Behavior.state.collapsedFraction

    override val overlappedFraction: Float
        get() = m3Behavior.state.overlappedFraction.coerceIn(0f, 1f)
}

class MiuixGlassScrollBehavior(
    val miuixBehavior: ScrollBehavior
) : GlassTopAppBarScrollBehavior {
    override val nestedScrollConnection: NestedScrollConnection
        get() = miuixBehavior.nestedScrollConnection

    override val collapsedFraction: Float
        get() = miuixBehavior.state.collapsedFraction
}
