package fansirsqi.xposed.sesame.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * 通用快速滚动条组件（基于 LazyListState + 自定义手势拖拽追踪）
 */
@Composable
fun FastScrollbar(
    lazyListState: LazyListState,
    totalItems: Int,
    modifier: Modifier = Modifier
) {
    if (totalItems <= 0) return
    var trackHeightPx by remember { mutableIntStateOf(0) }

    val firstVisibleIndex = lazyListState.firstVisibleItemIndex
    val layoutInfo = lazyListState.layoutInfo
    val visibleItemsInfo = layoutInfo.visibleItemsInfo
    val visibleItemsCount = visibleItemsInfo.size

    if (visibleItemsCount >= totalItems && !lazyListState.canScrollForward && !lazyListState.canScrollBackward) {
        return
    }

    // 像素级滚动偏移 + 末尾精确判定，避免“页面到底但滑块未到底”
    val scrollFraction = run {
        if (visibleItemsInfo.isEmpty() || totalItems <= 1) return@run 0f

        val lastItem = visibleItemsInfo.last()
        val viewportEnd = layoutInfo.viewportEndOffset

        if (lastItem.index == totalItems - 1 && lastItem.offset + lastItem.size <= viewportEnd) {
            return@run 1f
        }

        val firstItem = visibleItemsInfo.first()
        val itemFraction = if (firstItem.size > 0) {
            (-firstItem.offset).toFloat() / firstItem.size.toFloat()
        } else 0f

        val maxScrollIndex = (totalItems - visibleItemsCount).coerceAtLeast(1)
        val exactIndex = firstVisibleIndex.toFloat() + itemFraction.coerceIn(0f, 1f)
        (exactIndex / maxScrollIndex).coerceIn(0f, 1f)
    }

    var isDragging by remember { mutableStateOf(false) }
    var showScrollbar by remember { mutableStateOf(true) }

    LaunchedEffect(lazyListState.isScrollInProgress, isDragging) {
        if (lazyListState.isScrollInProgress || isDragging) {
            showScrollbar = true
        } else {
            delay(2000L)
            showScrollbar = false
        }
    }

    val alpha by animateFloatAsState(
        targetValue = if (showScrollbar || isDragging) 0.85f else 0f,
        animationSpec = tween(durationMillis = if (showScrollbar || isDragging) 150 else 600),
        label = "scrollbar_alpha"
    )

    val minThumbHeightPx = 40f
    // 使用相对稳定的视野容量计算滑块高度，避免高度随可见项数剧烈抖动
    val thumbHeightPx = (trackHeightPx * (20f / totalItems.coerceAtLeast(20)))
        .coerceIn(minThumbHeightPx, maxOf(minThumbHeightPx, trackHeightPx / 2f))
    val maxThumbOffset = (trackHeightPx - thumbHeightPx).coerceAtLeast(0f)

    var localDragOffset by remember { mutableFloatStateOf(0f) }

    val thumbOffset = if (isDragging) {
        localDragOffset.coerceIn(0f, maxThumbOffset)
    } else {
        scrollFraction * maxThumbOffset
    }

    LaunchedEffect(scrollFraction, maxThumbOffset, isDragging) {
        if (!isDragging) {
            localDragOffset = scrollFraction * maxThumbOffset
        }
    }

    val currentTotalItems by rememberUpdatedState(totalItems)
    val currentMaxThumbOffset by rememberUpdatedState(maxThumbOffset)
    val currentThumbHeightPx by rememberUpdatedState(thumbHeightPx)

    var dragTargetIndex by remember { mutableIntStateOf(-1) }

    // 单个长期协程驱动滚动，避免拖拽期间每帧 cancel/launch
    LaunchedEffect(isDragging) {
        if (!isDragging) return@LaunchedEffect
        var lastScrolledIndex = -1
        while (isDragging) {
            val target = dragTargetIndex
            if (target >= 0 && target != lastScrolledIndex) {
                lastScrolledIndex = target
                lazyListState.scrollToItem(target)
            }
            delay(16L)
        }
    }

    Box(
        modifier = modifier
            .width(24.dp)
            .fillMaxHeight()
            .onSizeChanged { trackHeightPx = it.height }
            .alpha(alpha)
            .pointerInput(Unit) {
                awaitEachGesture {
                    try {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        isDragging = true
                        showScrollbar = true

                        val initialY = down.position.y
                        val halfThumb = currentThumbHeightPx / 2
                        var currentY = (initialY - halfThumb).coerceIn(0f, currentMaxThumbOffset)
                        localDragOffset = currentY

                        val fraction = if (currentMaxThumbOffset > 0) currentY / currentMaxThumbOffset else 0f
                        dragTargetIndex = (fraction * (currentTotalItems - 1)).roundToInt().coerceIn(0, currentTotalItems - 1)
                        down.consume()

                        var dragEvent = down
                        while (true) {
                            val event = awaitPointerEvent()
                            val anyPressed = event.changes.any { it.pressed }
                            if (!anyPressed) break

                            val pointerChange = event.changes.firstOrNull { it.id == dragEvent.id } ?: event.changes.first()
                            if (pointerChange.pressed) {
                                if (pointerChange.positionChanged()) {
                                    pointerChange.consume()
                                    val diffY = pointerChange.position.y - dragEvent.position.y
                                    currentY = (currentY + diffY).coerceIn(0f, currentMaxThumbOffset)
                                    localDragOffset = currentY

                                    val currentFraction = if (currentMaxThumbOffset > 0) currentY / currentMaxThumbOffset else 0f
                                    dragTargetIndex = (currentFraction * (currentTotalItems - 1)).roundToInt().coerceIn(0, currentTotalItems - 1)
                                }
                                dragEvent = pointerChange
                            } else {
                                break
                            }
                        }
                    } finally {
                        isDragging = false
                        dragTargetIndex = -1
                    }
                }
            }
    ) {
        // 轨道背景
        Box(
            modifier = Modifier
                .width(3.dp)
                .fillMaxHeight()
                .align(Alignment.Center)
                .background(
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(1.5.dp)
                )
        )

        // 滑块
        val density = LocalDensity.current

        Box(
            modifier = Modifier
                .width(if (isDragging) 8.dp else 4.dp)
                .height(with(density) { thumbHeightPx.toDp() })
                .offset(y = with(density) { thumbOffset.toDp() })
                .align(Alignment.TopCenter)
                .background(
                    color = MaterialTheme.colorScheme.primary.copy(
                        alpha = if (isDragging) 0.95f else 0.6f
                    ),
                    shape = RoundedCornerShape(4.dp)
                )
        )
    }
}
