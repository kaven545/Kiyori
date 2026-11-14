package io.legado.app.ui.login

import io.legado.app.ui.widget.components.explore.FlexItemLayout
import io.legado.app.ui.widget.components.explore.calculateFlexRows

/** 登录表单最多两列；文本输入和书源显式整行仍独占一行，保留原始顺序。 */
internal fun sourceLoginRows(rows: List<LoginRowUi>): List<List<Pair<LoginRowUi, Int>>> =
    calculateFlexRows(rows, maxSpan = 2) { row ->
        FlexItemLayout(
            basisPercent = if (row is LoginRowUi.Text) 1f
                else row.layout.basisPercent.coerceAtLeast(0.5f),
            wrapBefore = row.layout.wrapBefore || row is LoginRowUi.Text,
        )
    }
