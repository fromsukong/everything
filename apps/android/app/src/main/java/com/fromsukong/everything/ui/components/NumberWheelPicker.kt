package com.fromsukong.everything.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.domain.buildMinuteWheelItems
import com.fromsukong.everything.domain.formatTwoDigitWheelValue
import com.fromsukong.everything.ui.EverythingThemeTokens
import java.time.LocalTime
import kotlin.math.abs
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch

/**
 * Reusable snap-scrolling wheel picker column.
 * Never opens a keyboard; exposes content descriptions, state descriptions, and
 * Increment/Decrement accessibility actions.
 */
@Composable
fun <T> NumberWheelColumn(
    items: List<T>,
    selectedIndex: Int,
    label: String,
    format: (T) -> String,
    onSelectedIndex: (Int) -> Unit,
    modifier: Modifier = Modifier,
    unit: String? = null,
    itemHeight: Dp = 40.dp,
) {
    if (items.isEmpty()) return
    val colors = EverythingThemeTokens.colors
    val safeIndex = selectedIndex.coerceIn(0, items.lastIndex)
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = safeIndex)
    val flingBehavior = rememberSnapFlingBehavior(lazyListState = listState)
    val scope = rememberCoroutineScope()

    val centeredIndex by remember(items) {
        derivedStateOf {
            val info = listState.layoutInfo
            val visible = info.visibleItemsInfo
            if (visible.isEmpty()) return@derivedStateOf safeIndex
            val center = (info.viewportStartOffset + info.viewportEndOffset) / 2
            visible.minByOrNull { abs((it.offset + it.size / 2) - center) }
                ?.index
                ?.coerceIn(0, items.lastIndex)
                ?: safeIndex
        }
    }

    LaunchedEffect(listState, items) {
        snapshotFlow { listState.isScrollInProgress }
            .distinctUntilChanged()
            .drop(1)
            .filter { !it }
            .collect {
                val target = centeredIndex
                if (target in items.indices) {
                    onSelectedIndex(target)
                }
            }
    }

    LaunchedEffect(safeIndex, items) {
        if (!listState.isScrollInProgress && listState.firstVisibleItemIndex != safeIndex) {
            listState.scrollToItem(safeIndex)
        }
    }

    val currentText = format(items[safeIndex])
    val columnDescription = if (unit != null) "$label ($unit): $currentText" else "$label: $currentText"
    val actions = buildList {
        if (safeIndex > 0) {
            add(
                CustomAccessibilityAction("Previous $label") {
                    val prev = safeIndex - 1
                    onSelectedIndex(prev)
                    scope.launch { listState.animateScrollToItem(prev) }
                    true
                },
            )
        }
        if (safeIndex < items.lastIndex) {
            add(
                CustomAccessibilityAction("Next $label") {
                    val next = safeIndex + 1
                    onSelectedIndex(next)
                    scope.launch { listState.animateScrollToItem(next) }
                    true
                },
            )
        }
    }

    Box(
        modifier = modifier
            .height(itemHeight * 3)
            .clip(RoundedCornerShape(12.dp))
            .background(colors.sheet)
            .semantics(mergeDescendants = false) {
                contentDescription = columnDescription
                stateDescription = currentText
                customActions = actions
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(itemHeight)
                .padding(horizontal = 4.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(colors.accentSoft.copy(alpha = 0.7f)),
        )

        LazyColumn(
            state = listState,
            flingBehavior = flingBehavior,
            contentPadding = PaddingValues(vertical = itemHeight),
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxWidth(),
        ) {
            itemsIndexed(
                items = items,
                key = { idx, item -> "$idx-${format(item)}" },
            ) { idx, item ->
                val isCenter = idx == centeredIndex
                val text = format(item)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(itemHeight)
                        .clickable {
                            onSelectedIndex(idx)
                            scope.launch { listState.animateScrollToItem(idx) }
                        }
                        .semantics {
                            selected = idx == safeIndex
                            contentDescription = if (unit != null) "$label $text $unit" else "$label $text"
                        },
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = text,
                        style = if (isCenter) {
                            MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                        } else {
                            MaterialTheme.typography.bodyMedium
                        },
                        color = if (isCenter) colors.accent else colors.muted.copy(alpha = 0.72f),
                        textAlign = TextAlign.Center,
                    )
                    if (unit != null && isCenter) {
                        Text(
                            text = " $unit",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.accent.copy(alpha = 0.85f),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Reusable 24-hour time picker dialog backed by two [NumberWheelColumn] wheels.
 * Existing off-step minutes (e.g. `17`) are kept and shown in sorted order.
 */
@Composable
fun Time24WheelDialog(
    title: String,
    initialTime: LocalTime,
    onDismiss: () -> Unit,
    onConfirm: (LocalTime) -> Unit,
    onClear: (() -> Unit)? = null,
) {
    val colors = EverythingThemeTokens.colors
    val hourItems = remember { (0..23).toList() }
    val minuteItems = remember(initialTime.minute) { buildMinuteWheelItems(initialTime.minute) }

    var selectedHourIdx by remember(initialTime) { mutableIntStateOf(initialTime.hour.coerceIn(0, 23)) }
    var selectedMinuteIdx by remember(initialTime, minuteItems) {
        mutableIntStateOf(minuteItems.indexOf(initialTime.minute).coerceAtLeast(0))
    }

    val currentHour = hourItems[selectedHourIdx.coerceIn(0, hourItems.lastIndex)]
    val currentMinute = minuteItems[selectedMinuteIdx.coerceIn(0, minuteItems.lastIndex)]
    val formatted = "${formatTwoDigitWheelValue(currentHour)}:${formatTwoDigitWheelValue(currentMinute)}"

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.sheet,
        titleContentColor = colors.ink,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(text = title, style = MaterialTheme.typography.titleMedium)
                Text(
                    text = formatted,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = colors.accent,
                )
            }
        },
        text = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NumberWheelColumn(
                    items = hourItems,
                    selectedIndex = selectedHourIdx,
                    label = "Hour",
                    format = ::formatTwoDigitWheelValue,
                    onSelectedIndex = { selectedHourIdx = it },
                    modifier = Modifier.width(88.dp),
                )
                Text(
                    text = ":",
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = colors.ink,
                    modifier = Modifier.padding(horizontal = 10.dp),
                )
                NumberWheelColumn(
                    items = minuteItems,
                    selectedIndex = selectedMinuteIdx,
                    label = "Minute",
                    format = ::formatTwoDigitWheelValue,
                    onSelectedIndex = { selectedMinuteIdx = it },
                    modifier = Modifier.width(88.dp),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(LocalTime.of(currentHour, currentMinute)) }) {
                Text("OK", color = colors.accent, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (onClear != null) {
                    TextButton(onClick = onClear) {
                        Text("Clear", color = colors.muted)
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("Cancel", color = Color.Unspecified)
                }
            }
        },
    )
}
