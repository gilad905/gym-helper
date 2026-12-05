package gymhelper.app.ui

import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex

/**
 * A column whose items can be reordered by dragging a handle. [item] gets the index, the item and
 * the Modifier to put on its drag handle (null when [enabled] is false). The dragged item follows
 * the finger; when it passes half of its neighbour, [onMove] swaps them.
 */
@Composable
fun <T> ReorderableColumn(
    items: List<T>,
    onMove: (from: Int, to: Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    spacing: Dp = 8.dp,
    item: @Composable (index: Int, item: T, handle: Modifier?) -> Unit,
) {
    var dragging by remember { mutableStateOf<Int?>(null) }
    var offset by remember { mutableFloatStateOf(0f) }
    val heights = remember { mutableStateMapOf<Int, Int>() }
    val spacingPx = with(LocalDensity.current) { spacing.toPx() }
    val count by rememberUpdatedState(items.size)
    val move by rememberUpdatedState(onMove)

    Column(modifier, verticalArrangement = Arrangement.spacedBy(spacing)) {
        items.forEachIndexed { i, it ->
            val isDragged = dragging == i
            val handle = if (!enabled) null else Modifier.pointerInput(i) {
                detectDragGestures(
                    onDragStart = { dragging = i; offset = 0f },
                    onDragEnd = { dragging = null; offset = 0f },
                    onDragCancel = { dragging = null; offset = 0f },
                    onDrag = { change, amount ->
                        change.consume()
                        offset += amount.y
                        val d = dragging ?: return@detectDragGestures
                        if (offset > 0 && d < count - 1) {
                            val next = (heights[d + 1] ?: 0) + spacingPx
                            if (offset > next / 2) {
                                move(d, d + 1); dragging = d + 1; offset -= next
                            }
                        } else if (offset < 0 && d > 0) {
                            val prev = (heights[d - 1] ?: 0) + spacingPx
                            if (-offset > prev / 2) {
                                move(d, d - 1); dragging = d - 1; offset += prev
                            }
                        }
                    },
                )
            }
            Box(
                Modifier
                    .onSizeChanged { s -> heights[i] = s.height }
                    .zIndex(if (isDragged) 1f else 0f)
                    .graphicsLayer {
                        translationY = if (isDragged) offset else 0f
                        alpha = if (isDragged) 0.85f else 1f
                    },
            ) { item(i, it, handle) }
        }
    }
}
