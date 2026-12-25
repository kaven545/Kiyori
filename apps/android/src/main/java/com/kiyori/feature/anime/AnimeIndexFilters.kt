package com.kiyori.feature.anime

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.kiyori.ui.components.KiyoriFilterExpansion
import com.kiyori.ui.components.KiyoriMediaChoiceChip
import java.time.LocalDate

/** 独立番剧索引横向筛选行；使用中性共享 [KiyoriMediaChoiceChip]，与哔哩哔哩完全解耦。 */
@Composable
internal fun AnimeIndexFilters(
    tags: List<String>,
    onTags: (List<String>) -> Unit,
    year: Int,
    onYear: (Int) -> Unit,
    rating: Int,
    onRating: (Int) -> Unit,
    sort: String,
    onSort: (String) -> Unit,
    months: List<Int>,
    onMonths: (List<Int>) -> Unit,
    weekdays: List<Int>,
    onWeekdays: (List<Int>) -> Unit,
    expanded: Boolean,
    onExpanded: (Boolean) -> Unit,
    showSort: Boolean = true,
    showExpansion: Boolean = true,
) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            items(listOf("全部题材") + animeTags.drop(1)) { value ->
                KiyoriMediaChoiceChip(
                    selected = if (value == "全部题材") tags.isEmpty() else value in tags,
                    label = value,
                    onClick = {
                        onTags(
                            if (value == "全部题材") emptyList()
                            else if (value in tags) tags - value
                            else tags + value,
                        )
                    },
                )
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            val values = listOf(0) + (1960..LocalDate.now().year + 1).reversed()
            items(values) { value ->
                KiyoriMediaChoiceChip(
                    selected = year == value,
                    label = if (value == 0) "全部年份" else "${value}年",
                    onClick = { onYear(value) },
                )
            }
        }
        if (expanded) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                items((0..12).toList()) { value ->
                    KiyoriMediaChoiceChip(
                        selected = if (value == 0) months.isEmpty() else value in months,
                        label = if (value == 0) "全部月份" else "${value}月",
                        onClick = {
                            onMonths(
                                if (value == 0) emptyList()
                                else if (value in months) months - value
                                else months + value,
                            )
                        },
                    )
                }
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                items((0..7).toList()) { value ->
                    KiyoriMediaChoiceChip(
                        selected = if (value == 0) weekdays.isEmpty() else value in weekdays,
                        label = if (value == 0) "全部星期" else "周${"一二三四五六日"[value - 1]}",
                        onClick = {
                            onWeekdays(
                                if (value == 0) emptyList()
                                else if (value in weekdays) weekdays - value
                                else weekdays + value,
                            )
                        },
                    )
                }
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                items((0..9).toList()) { value ->
                    KiyoriMediaChoiceChip(
                        selected = rating == value,
                        label = if (value == 0) "全部评分" else "${value}分以上",
                        onClick = { onRating(value) },
                    )
                }
            }
        }
        if (showSort) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                items(listOf("heat" to "热度排序", "rank" to "排名排序", "score" to "评分排序")) { (value, label) ->
                    KiyoriMediaChoiceChip(
                        selected = sort == value,
                        label = label,
                        onClick = { onSort(value) },
                    )
                }
            }
        }
        if (showExpansion) {
            KiyoriFilterExpansion(
                expanded = expanded,
                onClick = { onExpanded(!expanded) },
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        }
    }
}
