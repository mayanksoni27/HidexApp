package com.privacyvault.app.ui.browser

import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

private const val COLUMNS = 4

/** Home: shortcut card with any number of shortcuts. Hold for a menu beside the icon; drag to move (the menu closes). */
@Composable
internal fun HomePage(
    theme: ThemeState,
    shortcuts: List<Site>,
    onOpen: (Site) -> Unit,
    onHold: (Int?) -> Unit,
    holdMenu: @Composable (Int) -> Unit,
    onReorder: (List<Site>) -> Unit,
    onAdd: () -> Unit
) {
    val scroll = rememberScrollState()
    var viewport by remember { mutableIntStateOf(0) }
    Box(Modifier.fillMaxSize().onSizeChanged { viewport = it.height }) {
        Wallpaper(theme, Modifier.fillMaxSize())
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(12.dp)) {
            val card = if (theme.wall == 0) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .45f)
            else Color.Black.copy(alpha = .45f)
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(card).padding(vertical = 10.dp)) {
                ShortcutGrid(
                    shortcuts, scroll, viewport,
                    textColor = if (theme.wall == 0) MaterialTheme.colorScheme.onSurface else Color.White,
                    onOpen, onHold, holdMenu, onReorder, onAdd
                )
            }
        }
    }
}

@Composable
private fun ShortcutGrid(
    shortcuts: List<Site>,
    scroll: ScrollState,
    viewport: Int,
    textColor: Color,
    onOpen: (Site) -> Unit,
    onHold: (Int?) -> Unit,
    holdMenu: @Composable (Int) -> Unit,
    onReorder: (List<Site>) -> Unit,
    onAdd: () -> Unit
) {
    val density = LocalDensity.current
    // Same site can be added twice, so number the repeats to get unique keys.
    val keyed = remember(shortcuts) {
        val seen = HashMap<String, Int>()
        shortcuts.map { site ->
            val base = site.url + "|" + site.title
            val n = (seen[base] ?: 0) + 1
            seen[base] = n
            "$base|$n" to site
        }
    }
    var order by remember(shortcuts) { mutableStateOf(keyed) }
    var dragging by remember { mutableStateOf<String?>(null) }
    var dragAt by remember { mutableStateOf(Offset.Zero) }
    var moved by remember { mutableFloatStateOf(0f) }
    var startAt by remember { mutableStateOf(Offset.Zero) }
    var pulled by remember { mutableStateOf(Offset.Zero) }
    val haptic = LocalHapticFeedback.current
    // Finger wobble below this is not a drag
    val slop = with(density) { 16.dp.toPx() }

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val cellW = constraints.maxWidth / COLUMNS
        val cellH = with(density) { 96.dp.roundToPx() }
        val rows = (shortcuts.size + 1 + COLUMNS - 1) / COLUMNS
        fun slot(i: Int) = IntOffset((i % COLUMNS) * cellW, (i / COLUMNS) * cellH)

        fun reorderTo(position: Offset) {
            val col = ((position.x + cellW / 2) / cellW).toInt().coerceIn(0, COLUMNS - 1)
            val row = ((position.y + cellH / 2) / cellH).toInt().coerceAtLeast(0)
            val target = (row * COLUMNS + col).coerceIn(0, (order.size - 1).coerceAtLeast(0))
            val from = order.indexOfFirst { it.first == dragging }
            if (from >= 0 && from != target) {
                order = order.toMutableList().also { it.add(target, it.removeAt(from)) }
            }
        }

        // Scrolls by itself while an icon is held near the top or bottom edge.
        LaunchedEffect(dragging, viewport) {
            val edge = cellH * 0.8f
            while (dragging != null) {
                val y = dragAt.y - scroll.value
                val step = when {
                    y < edge * 0.3f -> -14f
                    y + cellH > viewport - edge * 0.3f -> 14f
                    else -> 0f
                }
                if (step != 0f && moved > slop) {
                    val used = scroll.scrollBy(step)
                    dragAt += Offset(0f, used)
                    reorderTo(dragAt)
                }
                delay(16)
            }
        }

        Box(Modifier.fillMaxWidth().height(with(density) { (rows * cellH).toDp() })) {
            // Composition order never changes, so a running drag is not cancelled when items swap.
            keyed.forEach { (id, site) ->
                key(id) {
                    val index = order.indexOfFirst { it.first == id }.coerceAtLeast(0)
                    val isDragged = dragging == id
                    val rest by animateIntOffsetAsState(slot(index), label = "slot")
                    val latestOpen by rememberUpdatedState(onOpen)
                    val latestHold by rememberUpdatedState(onHold)
                    val latestReorder by rememberUpdatedState(onReorder)
                    Column(
                        Modifier
                            .offset { if (dragging == id) IntOffset(dragAt.x.roundToInt(), dragAt.y.roundToInt()) else rest }
                            .zIndex(if (isDragged) 1f else 0f)
                            .width(with(density) { cellW.toDp() })
                            .height(96.dp)
                            .graphicsLayer {
                                val s = if (isDragged) 1.15f else 1f
                                scaleX = s; scaleY = s
                            }
                            .pointerInput(id, shortcuts) {
                                detectTapGestures(onTap = { latestOpen(site) }, onLongPress = {})
                            }
                            .pointerInput(id, shortcuts, cellW) {
                                detectDragGesturesAfterLongPress(
                                    onDragStart = {
                                        dragging = id
                                        moved = 0f
                                        val at = slot(order.indexOfFirst { it.first == id })
                                        dragAt = Offset(at.x.toFloat(), at.y.toFloat())
                                        startAt = dragAt
                                        pulled = Offset.Zero
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        latestHold(shortcuts.indexOf(site))
                                    },
                                    onDrag = { change, amount ->
                                        change.consume()
                                        dragAt += amount
                                        pulled += amount
                                        if (moved <= slop && pulled.getDistance() > slop) latestHold(null)
                                        moved = maxOf(moved, pulled.getDistance())
                                        if (moved > slop) reorderTo(dragAt)
                                    },
                                    onDragEnd = {
                                        dragging = null
                                        if (moved > slop) latestReorder(order.map { it.second })
                                    },
                                    onDragCancel = {
                                        dragging = null
                                        order = keyed
                                    }
                                )
                            },
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        SiteIcon(site)
                        holdMenu(shortcuts.indexOf(site))
                        Text(
                            site.title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = textColor,
                            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp)
                        )
                    }
                }
            }
            Column(
                Modifier.offset { slot(shortcuts.size) }.width(with(density) { cellW.toDp() }).height(96.dp)
                    .pointerInput(Unit) { detectTapGestures { onAdd() } },
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(Modifier.size(56.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Add, "Add shortcut")
                }
                Text("Add new", color = textColor, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(vertical = 6.dp))
            }
        }
    }
}
