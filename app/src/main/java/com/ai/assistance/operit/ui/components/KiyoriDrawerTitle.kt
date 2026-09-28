package com.ai.assistance.operit.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.rememberKiyoriUiTokens

/** 同一个品牌标题，避免文件抽屉与 AI 抽屉的字重、字号再次漂移。 */
@Composable
fun KiyoriDrawerTitle(modifier: Modifier = Modifier, section: String? = null) {
    Row(modifier) {
        Text(
            text = stringResource(R.string.kiyori_ai_drawer_title),
            modifier = Modifier.alignByBaseline(),
            style = MaterialTheme.typography.titleLarge,
            color = rememberKiyoriUiTokens().colors.primaryText,
            fontWeight = FontWeight.Bold,
        )
        if (section != null) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = section,
                modifier = Modifier.weight(1f).alignByBaseline(),
                style = MaterialTheme.typography.labelMedium,
                color = rememberKiyoriUiTokens().colors.secondaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
