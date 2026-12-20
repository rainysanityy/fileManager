// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 rainysanityy

package app.securefiles.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val GroupOuter = 28.dp
private val GroupInner = 6.dp

/**
 * Shape of one row in an expressive "segmented" list: the group reads as one
 * rounded container, split by small gaps. A selected row detaches and becomes
 * fully rounded; the corner change is animated with the spatial motion spec.
 */
@Composable
fun segmentShape(index: Int, count: Int, selected: Boolean = false): Shape {
    val spec = MaterialTheme.motionScheme.fastSpatialSpec<Dp>()
    val top by animateDpAsState(
        targetValue = if (selected || index == 0) GroupOuter else GroupInner,
        animationSpec = spec,
        label = "segmentTop",
    )
    val bottom by animateDpAsState(
        targetValue = if (selected || index == count - 1) GroupOuter else GroupInner,
        animationSpec = spec,
        label = "segmentBottom",
    )
    return RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
}

/** An icon sitting on a Material shape (cookie, flower, gem, ...). */
@Composable
fun ShapeBadge(
    shape: Shape,
    container: Color,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier.size(size).clip(shape).background(container),
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** Pill that states one fact and whether it currently holds. */
@Composable
fun StatusPill(active: Boolean, label: String, stateDescription: String) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = CircleShape,
        color = if (active) colors.primary else colors.surfaceContainerHighest,
        contentColor = if (active) colors.onPrimary else colors.onSurfaceVariant,
    ) {
        Row(
            modifier = Modifier.padding(start = 10.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = if (active) Icons.Filled.Check else Icons.Filled.Close,
                contentDescription = stateDescription,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(label, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/**
 * Draggable scroll thumb for long lists. It sits in the list's end padding, so
 * it never covers a row. Hidden for lists short enough to scroll by hand.
 */
@Composable
fun FastScrollbar(state: LazyListState, itemCount: Int, modifier: Modifier = Modifier) {
    if (itemCount < FAST_SCROLL_MIN_ITEMS) return
    val scope = rememberCoroutineScope()
    val thumbHeight = 56.dp
    val thumbPx = with(LocalDensity.current) { thumbHeight.toPx() }
    var trackPx by remember { mutableIntStateOf(0) }
    val fraction by remember(itemCount) {
        derivedStateOf {
            val scrollable = (itemCount - state.layoutInfo.visibleItemsInfo.size).coerceAtLeast(1)
            (state.firstVisibleItemIndex.toFloat() / scrollable).coerceIn(0f, 1f)
        }
    }
    Box(
        modifier = modifier
            .fillMaxHeight()
            .width(16.dp)
            .onSizeChanged { trackPx = it.height }
            .pointerInput(itemCount) {
                detectVerticalDragGestures { change, _ ->
                    change.consume()
                    val range = (trackPx - thumbPx).coerceAtLeast(1f)
                    val target = ((change.position.y - thumbPx / 2) / range).coerceIn(0f, 1f)
                    scope.launch { state.scrollToItem((target * (itemCount - 1)).roundToInt()) }
                }
            },
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset { IntOffset(0, (fraction * (trackPx - thumbPx).coerceAtLeast(0f)).roundToInt()) }
                .size(width = 6.dp, height = thumbHeight)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary),
        )
    }
}

private const val FAST_SCROLL_MIN_ITEMS = 40
