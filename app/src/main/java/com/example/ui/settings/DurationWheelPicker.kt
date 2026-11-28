package com.example.ui.settings

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.OrbAmber
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.abs

private val ITEM_HEIGHT = 40.dp
private val VISIBLE_ITEMS = 5
private val PICKER_HEIGHT = ITEM_HEIGHT * VISIBLE_ITEMS

@Composable
fun DurationWheelPicker(
    totalSeconds: Long,
    onDurationChange: (Long) -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    val clampedTotal = totalSeconds.coerceIn(5L, 86399L)
    val hours = (clampedTotal / 3600).toInt().coerceIn(0, 23)
    val minutes = ((clampedTotal % 3600) / 60).toInt().coerceIn(0, 59)
    val seconds = (clampedTotal % 60).toInt().coerceIn(0, 59)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("duration_wheel_picker"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Quick Presets Chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val presets = listOf(
                "15m" to 900L,
                "30m" to 1800L,
                "1h" to 3600L,
                "2h" to 7200L,
                "3h 30m" to 12600L,
                "4h" to 14400L
            )

            presets.forEach { (label, presetSec) ->
                val isSelected = clampedTotal == presetSec
                Surface(
                    onClick = {
                        if (enabled) {
                            onDurationChange(presetSec)
                        }
                    },
                    shape = RoundedCornerShape(8.dp),
                    color = if (isSelected) OrbAmber else Color(0xFF1E1E24),
                    modifier = Modifier.height(28.dp)
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            color = if (isSelected) Color(0xFF101010) else TextSecondary,
                            fontSize = 11.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }
        }

        // Columns: Hours : Minutes : Seconds
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(PICKER_HEIGHT + 64.dp), // Extra space for top/bottom steppers
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Hours Column (0..23)
            NumberWheelColumn(
                range = 0..23,
                selectedValue = hours,
                onValueChange = { newH ->
                    val newTotal = (newH * 3600L) + (minutes * 60L) + seconds
                    onDurationChange(newTotal.coerceIn(5L, 86399L))
                },
                enabled = enabled,
                tag = "wheel_hours"
            )

            // Colon separator
            Text(
                text = ":",
                color = if (enabled) OrbAmber else Color(0x66FFFFFF),
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.padding(horizontal = 6.dp)
            )

            // Minutes Column (0..59)
            NumberWheelColumn(
                range = 0..59,
                selectedValue = minutes,
                onValueChange = { newM ->
                    val newTotal = (hours * 3600L) + (newM * 60L) + seconds
                    onDurationChange(newTotal.coerceIn(5L, 86399L))
                },
                enabled = enabled,
                tag = "wheel_minutes"
            )

            // Colon separator
            Text(
                text = ":",
                color = if (enabled) OrbAmber else Color(0x66FFFFFF),
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier.padding(horizontal = 6.dp)
            )

            // Seconds Column (0..59)
            NumberWheelColumn(
                range = 0..59,
                selectedValue = seconds,
                onValueChange = { newS ->
                    val newTotal = (hours * 3600L) + (minutes * 60L) + newS
                    onDurationChange(newTotal.coerceIn(5L, 86399L))
                },
                enabled = enabled,
                tag = "wheel_seconds"
            )
        }

        Spacer(modifier = Modifier.height(4.dp))

        // Column Labels (Hours, Minutes, Seconds)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "HOURS",
                color = TextMuted,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 1.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.width(68.dp)
            )
            Spacer(modifier = Modifier.width(20.dp))
            Text(
                text = "MIN",
                color = TextMuted,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 1.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.width(68.dp)
            )
            Spacer(modifier = Modifier.width(20.dp))
            Text(
                text = "SEC",
                color = TextMuted,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 1.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.width(68.dp)
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Duration Slider (from 1 minute to 8 hours) for direct scrubbing
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "QUICK SCRUB SLIDER",
                    color = TextMuted,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp
                )
                Text(
                    text = "${clampedTotal / 60} min total",
                    color = OrbAmber,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Slider(
                value = clampedTotal.coerceIn(60L, 28800L).toFloat(),
                onValueChange = { newSecFloat ->
                    if (enabled) {
                        // Round to nearest 5 minutes if > 15m, else 1 minute
                        val rawSec = newSecFloat.toLong()
                        val roundedSec = if (rawSec > 900L) {
                            (rawSec / 300L) * 300L
                        } else {
                            (rawSec / 60L) * 60L
                        }
                        onDurationChange(roundedSec.coerceIn(60L, 28800L))
                    }
                },
                valueRange = 60f..28800f,
                enabled = enabled,
                colors = SliderDefaults.colors(
                    thumbColor = OrbAmber,
                    activeTrackColor = OrbAmber,
                    inactiveTrackColor = Color(0xFF24242A)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("duration_slider")
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NumberWheelColumn(
    range: IntRange,
    selectedValue: Int,
    onValueChange: (Int) -> Unit,
    enabled: Boolean,
    tag: String,
    modifier: Modifier = Modifier
) {
    val items = remember(range) { range.toList() }
    val density = LocalDensity.current
    val itemHeightPx = with(density) { ITEM_HEIGHT.toPx() }

    // displayItems includes 2 null spacers at the start and 2 at the end
    // so item k is exactly at index (k + 2) in displayItems
    // When displayItems[k] is at the top of the container, displayItems[k + 2] (item k) is perfectly centered!
    val displayItems = remember(items) {
        listOf<Int?>(null, null) + items + listOf<Int?>(null, null)
    }

    val initialIndex = remember(selectedValue, items) {
        val idx = items.indexOf(selectedValue)
        if (idx >= 0) idx else 0
    }

    val listState = rememberLazyListState(initialFirstVisibleItemIndex = initialIndex)
    val snapFlingBehavior = rememberSnapFlingBehavior(lazyListState = listState)
    val coroutineScope = rememberCoroutineScope()

    // Real-time calculation of which real item is closest to the center line
    val centerIndex by remember {
        derivedStateOf {
            val offset = listState.firstVisibleItemScrollOffset
            val baseIndex = listState.firstVisibleItemIndex
            val resolved = if (offset > itemHeightPx / 2f) baseIndex + 1 else baseIndex
            resolved.coerceIn(0, items.lastIndex)
        }
    }

    // Programmatically align when selectedValue changes externally and user is not actively dragging this column
    LaunchedEffect(selectedValue) {
        val targetIdx = items.indexOf(selectedValue)
        if (targetIdx in items.indices && !listState.isScrollInProgress) {
            if (centerIndex != targetIdx) {
                listState.scrollToItem(targetIdx)
            }
        }
    }

    // Dynamically emit onValueChange frame-by-frame while scrolling!
    LaunchedEffect(listState) {
        snapshotFlow { centerIndex }
            .distinctUntilChanged()
            .collect { resolvedIdx ->
                if (resolvedIdx in items.indices) {
                    val resolvedValue = items[resolvedIdx]
                    if (resolvedValue != selectedValue) {
                        onValueChange(resolvedValue)
                    }
                }
            }
    }

    Column(
        modifier = modifier
            .width(68.dp)
            .testTag(tag),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Step Up button
        IconButton(
            onClick = {
                if (enabled) {
                    val nextIdx = (centerIndex + 1).coerceAtMost(items.lastIndex)
                    coroutineScope.launch {
                        listState.animateScrollToItem(nextIdx)
                        onValueChange(items[nextIdx])
                    }
                }
            },
            enabled = enabled && centerIndex < items.lastIndex,
            modifier = Modifier.size(32.dp)
        ) {
            Icon(
                imageVector = Icons.Default.KeyboardArrowUp,
                contentDescription = "Increase value",
                tint = if (enabled && centerIndex < items.lastIndex) OrbAmber else Color(0x33FFFFFF),
                modifier = Modifier.size(20.dp)
            )
        }

        Box(
            modifier = Modifier
                .width(68.dp)
                .height(PICKER_HEIGHT),
            contentAlignment = Alignment.Center
        ) {
            // Subtle center highlight bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(ITEM_HEIGHT)
                    .background(Color(0xFF1E1E26), RoundedCornerShape(8.dp))
            )

            LazyColumn(
                state = listState,
                flingBehavior = snapFlingBehavior,
                userScrollEnabled = enabled,
                modifier = Modifier.fillMaxWidth()
            ) {
                items(count = displayItems.size, key = { it }) { displayIndex ->
                    val itemValue = displayItems[displayIndex]

                    if (itemValue == null) {
                        // Top or bottom spacer item
                        Spacer(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(ITEM_HEIGHT)
                        )
                    } else {
                        val realIndex = displayIndex - 2
                        val dist = abs(realIndex - centerIndex)

                        val (fontSize, fontWeight, textColor) = when (dist) {
                            0 -> Triple(
                                26.sp,
                                FontWeight.Bold,
                                if (enabled) Color.White else Color(0xFF9E9E9E)
                            )
                            1 -> Triple(
                                19.sp,
                                FontWeight.Normal,
                                if (enabled) Color(0x88FFFFFF) else Color(0x449E9E9E)
                            )
                            2 -> Triple(
                                14.sp,
                                FontWeight.Light,
                                if (enabled) Color(0x38FFFFFF) else Color(0x229E9E9E)
                            )
                            else -> Triple(
                                12.sp,
                                FontWeight.Light,
                                Color.Transparent
                            )
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(ITEM_HEIGHT)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    enabled = enabled
                                ) {
                                    coroutineScope.launch {
                                        listState.animateScrollToItem(realIndex)
                                        onValueChange(itemValue)
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = String.format("%02d", itemValue),
                                fontSize = fontSize,
                                fontWeight = fontWeight,
                                color = textColor,
                                fontFamily = FontFamily.Monospace,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
        }

        // Step Down button
        IconButton(
            onClick = {
                if (enabled) {
                    val prevIdx = (centerIndex - 1).coerceAtLeast(0)
                    coroutineScope.launch {
                        listState.animateScrollToItem(prevIdx)
                        onValueChange(items[prevIdx])
                    }
                }
            },
            enabled = enabled && centerIndex > 0,
            modifier = Modifier.size(32.dp)
        ) {
            Icon(
                imageVector = Icons.Default.KeyboardArrowDown,
                contentDescription = "Decrease value",
                tint = if (enabled && centerIndex > 0) OrbAmber else Color(0x33FFFFFF),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}
