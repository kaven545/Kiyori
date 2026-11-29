package io.legado.app.ui.widget.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.legado.app.ui.theme.LegadoTheme

@Composable
fun SectionTitle(title: String) {
    val embeddedKiyori = io.legado.app.embedded.LocalReaderDesign.current != null
    Text(
        text = title,
        style = LegadoTheme.typography.labelMediumEmphasized,
        fontWeight = FontWeight.SemiBold,
        color = if (embeddedKiyori) LegadoTheme.colorScheme.primary else LegadoTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = if (embeddedKiyori) 4.dp else 0.dp,
                top = if (embeddedKiyori) 8.dp else 6.dp,
                bottom = 4.dp,
            )
            .semantics { heading() },
        textAlign = if (embeddedKiyori) TextAlign.Start else TextAlign.Center,
    )
}
