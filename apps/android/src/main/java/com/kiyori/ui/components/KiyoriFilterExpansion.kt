package com.kiyori.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** 两个索引共用文案与几何；仅收紧这一行，字号增大时仍自然增高。 */
@Composable internal fun KiyoriFilterExpansion(expanded: Boolean,onClick: () -> Unit,modifier: Modifier = Modifier) {
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
        TextButton(onClick,modifier.defaultMinSize(minHeight = 30.dp),contentPadding = PaddingValues(horizontal = 10.dp,vertical = 0.dp)) {
            Text(if(expanded) "收起更多" else "更多筛选",style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.width(2.dp))
            Icon(if(expanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,null,Modifier.size(17.dp))
        }
    }
}
