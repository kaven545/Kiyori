package com.kiyori.feature.anime

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.kiyori.ui.components.KiyoriSearchField

/** 与浏览器共用真实搜索框；最小高度随字体增高，不能靠固定高度裁切输入。 */
@Composable internal fun AnimeSearchBox(value: String,onValue: (String) -> Unit,hint: String,
    modifier: Modifier = Modifier,keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,trailing: (@Composable () -> Unit)? = null) {
    KiyoriSearchField(value,onValue,modifier.fillMaxWidth(),placeholder = hint,
        leadingIcon = { Icon(Icons.Outlined.Search,null,Modifier.size(19.dp)) },
        // 空值也预留相同操作槽，输入文字后不改变正文宽度与焦点位置。
        trailingIcon = trailing ?: { if(value.isNotEmpty()) IconButton({ onValue("") }) { Icon(Icons.Outlined.Close,"清空搜索",Modifier.size(18.dp)) } },
        keyboardOptions = keyboardOptions,keyboardActions = keyboardActions)
}

@Composable internal fun AnimePanel(title: String,description: String = "",content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth(),verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title,Modifier.padding(start = 4.dp,top = 4.dp).semantics { heading() },style = MaterialTheme.typography.titleSmall,color = MaterialTheme.colorScheme.onSurface)
        Surface(shape = MaterialTheme.shapes.medium,color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp,vertical = 8.dp),verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if(description.isNotBlank()) Text(description,style = MaterialTheme.typography.bodySmall,color = MaterialTheme.colorScheme.onSurfaceVariant)
                content()
            }
        }
    }
}

@Composable internal fun AnimeToggleRow(title: String,description: String,checked: Boolean,onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(checked,role = Role.Switch,onValueChange = onChange).padding(vertical = 4.dp),verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) { Text(title,style = MaterialTheme.typography.bodyMedium)
            if(description.isNotBlank()) Text(description,style = MaterialTheme.typography.bodySmall,color = MaterialTheme.colorScheme.onSurfaceVariant) }
        com.kiyori.ui.components.KiyoriSwitch(checked,null)
    }
}
