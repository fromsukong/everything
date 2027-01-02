package com.fromsukong.everything.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.fromsukong.everything.data.PlanBlockDto
import com.fromsukong.everything.domain.DAY_TOTAL_MINUTES
import com.fromsukong.everything.domain.DragTimeRange
import com.fromsukong.everything.domain.MIN_BLOCK_DURATION_MINUTES
import com.fromsukong.everything.domain.computeDraggedBlockRange
import com.fromsukong.everything.domain.computeResizedBlockRange
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.spaceColorFor

@Composable
internal fun DraggableTimelineBlock(
    block: PlanBlockDto,
    projectLabel: String?,
    origStartMin: Int,
    origEndMin: Int,
    leftDp: Dp,
    colWidth: Dp,
    hourHeightDp: Dp,
    hourHeightPx: Float,
    onClick: () -> Unit,
    onMoveOrResize: (DragTimeRange) -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val haptics = LocalHapticFeedback.current
    val currentOnMoveOrResize by rememberUpdatedState(onMoveOrResize)
    val currentOnClick by rememberUpdatedState(onClick)
    val baseRange = remember(origStartMin, origEndMin) {
        val start = origStartMin.coerceIn(0, DAY_TOTAL_MINUTES - MIN_BLOCK_DURATION_MINUTES)
        val end = origEndMin.coerceIn(start + MIN_BLOCK_DURATION_MINUTES, DAY_TOTAL_MINUTES)
        DragTimeRange(start, end)
    }
    var activeRange by remember(block.id, block.date, block.startIso, block.endIso) {
        mutableStateOf<DragTimeRange?>(null)
    }
    var dragDeltaY by remember(block.id, block.date, block.startIso, block.endIso) {
        mutableFloatStateOf(0f)
    }

    val shownRange = activeRange ?: baseRange
    val topDp = hourHeightDp * (shownRange.startMinute / 60f)
    val heightDp = (hourHeightDp * (shownRange.durationMinutes / 60f)).coerceAtLeast(24.dp)
    val isInteracting = activeRange != null
    val accent = block.paraItemId?.let(::spaceColorFor) ?: colors.accent
    val handleTouchHeight = if (heightDp >= 36.dp) 12.dp else 8.dp

    Box(
        modifier = Modifier
            .offset(x = leftDp, y = topDp)
            .width(colWidth)
            .height(heightDp)
            .zIndex(if (isInteracting) 10f else 1f)
            .pointerInput(block.id, block.date, block.startIso, block.endIso, hourHeightPx, baseRange) {
                // One long-press detector for both: starting near the bottom edge resizes, elsewhere
                // moves. A plain swipe over the block must stay a scroll and change nothing.
                var resizing = false
                detectDragGesturesAfterLongPress(
                    onDragStart = { offset ->
                        resizing = offset.y >= size.height - minOf(16.dp.toPx(), size.height / 3f)
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        dragDeltaY = 0f
                        activeRange = baseRange
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        dragDeltaY += dragAmount.y
                        val compute = if (resizing) ::computeResizedBlockRange else ::computeDraggedBlockRange
                        activeRange = compute(baseRange.startMinute, baseRange.endMinute, dragDeltaY, hourHeightPx)
                    },
                    onDragEnd = {
                        val finalRange = activeRange
                        activeRange = null
                        dragDeltaY = 0f
                        if (finalRange != null && finalRange != baseRange) {
                            currentOnMoveOrResize(finalRange)
                        }
                    },
                    onDragCancel = {
                        activeRange = null
                        dragDeltaY = 0f
                    },
                )
            },
    ) {
        TimelineBlockCard(
            block = block,
            projectLabel = projectLabel,
            isDragging = isInteracting,
            showPeople = heightDp >= 44.dp,
            modifier = Modifier.matchParentSize(),
            onClick = { if (!isInteracting) currentOnClick() },
        )

        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(handleTouchHeight),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .width(28.dp)
                    .height(3.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(accent.copy(alpha = if (isInteracting) 0.9f else 0.55f)),
            )
        }
    }

    if (isInteracting) {
        val labelTopDp = if (topDp >= 24.dp) topDp - 22.dp else topDp + heightDp + 3.dp
        Box(
            modifier = Modifier
                .offset(x = leftDp, y = labelTopDp)
                .zIndex(20f)
                .clip(RoundedCornerShape(6.dp))
                .background(colors.ink)
                .padding(horizontal = 7.dp, vertical = 2.dp),
        ) {
            Text(
                text = shownRange.formatLabel(),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                ),
                color = colors.bg,
                maxLines = 1,
            )
        }
    }
}
