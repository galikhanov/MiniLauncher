package com.galikhanov.minilauncher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.core.content.ContextCompat

data class BatteryStatus(val level: Int, val charging: Boolean)

private fun BatteryStatus(intent: Intent): BatteryStatus {
    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
    return BatteryStatus(
        level = if (level >= 0 && scale > 0) level * 100 / scale else 100,
        charging = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0,
    )
}

// Read in the draw block, so a level change repaints and recomposes nothing
@Composable
private fun rememberBatteryStatus(): State<BatteryStatus> {
    val status = remember { mutableStateOf(BatteryStatus(level = 70, charging = false)) }
    if (LocalInspectionMode.current) return status
    val context = LocalContext.current
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                status.value = BatteryStatus(intent)
            }
        }
        // Sticky: registering hands back the current state at once
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )?.let { status.value = BatteryStatus(it) }
        onDispose { context.unregisterReceiver(receiver) }
    }
    return status
}

/**
 * Terminal on the left, filled from the base on the right; while plugged in, a bolt cut into
 * the base end hides the lowest part of the level.
 */
@Composable
fun BatteryIcon(modifier: Modifier = Modifier) {
    val status = rememberBatteryStatus()
    Canvas(
        modifier
            .size(MenuDimens.BatteryIconSize)
            // BlendMode.Clear cuts a transparent gap rather than painting black over the pill
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen },
    ) {
        val current = status.value
        val h = size.height
        val stroke = h / 9
        val nubWidth = h / 11
        val bodyWidth = size.width - nubWidth

        drawRoundRect(
            color = MenuColors.Content,
            topLeft = Offset(0f, h * 0.28f),
            size = Size(nubWidth + stroke, h * 0.44f),
            cornerRadius = CornerRadius(nubWidth / 3),
        )
        drawRoundRect(
            color = MenuColors.Content,
            topLeft = Offset(nubWidth + stroke / 2, stroke / 2),
            size = Size(bodyWidth - stroke, h - stroke),
            cornerRadius = CornerRadius(h * 0.14f),
            style = Stroke(stroke),
        )

        val inset = stroke * 1.8f
        val inner = Size(bodyWidth - inset * 2, h - inset * 2)
        val fillWidth = inner.width * current.level / 100
        val drawFill = {
            drawRoundRect(
                color = MenuColors.Content,
                topLeft = Offset(size.width - inset - fillWidth, inset),
                size = Size(fillWidth, inner.height),
                cornerRadius = CornerRadius(h * 0.05f),
            )
        }
        if (!current.charging) {
            drawFill()
            return@Canvas
        }
        clipPath(fillLimit(size, gap = stroke)) { drawFill() }
        val clearance = boltShape(BoltClearance, size)
        drawPath(clearance, Color.Black, blendMode = BlendMode.Clear)
        drawPath(
            clearance,
            Color.Black,
            style = Stroke(stroke * 2, join = StrokeJoin.Round),
            blendMode = BlendMode.Clear,
        )
        drawPath(boltShape(Bolt, size), MenuColors.Content)
    }
}

// Material Symbols' battery_android_frame_bolt, in its 960 grid: the frame spans y -720..-240
// and the bolt ends at x 920, the icon's right edge.
private val Bolt = floatArrayOf(
    707f, -280f, 735f, -440f, 600f, -440f, 792f, -680f,
    813f, -680f, 785f, -520f, 920f, -520f, 728f, -280f,
)

// The bolt and everything right of it, with its left edges run on past the frame so that the
// outline ends on the bolt's slant
private val BoltClearance = floatArrayOf(
    888f, -800f, 1000f, -800f, 1000f, -160f, 686f, -160f,
    707f, -280f, 735f, -440f, 600f, -440f, 792f, -680f,
)

// Smaller than Material's bolt, so that it hides less of the level
private const val BoltScale = 0.8f

private fun boltUnit(size: Size) = size.height / 480f * BoltScale

// Material ends the fill on one straight line along the bolt's upper-left edge, a gap away,
// rather than around the bolt's notch
private fun fillLimit(size: Size, gap: Float): Path {
    // The edge runs 0.8 across per 1 down, so a gap measured square to it is 1.28 times as wide across
    val shift = gap / boltUnit(size) * 1.28f
    fun x(y: Float) = 792f - shift - 0.8f * (y + 680f)
    return boltShape(floatArrayOf(-4000f, -1000f, x(-1000f), -1000f, x(40f), 40f, -4000f, 40f), size)
}

private fun boltShape(points: FloatArray, size: Size): Path {
    val unit = boltUnit(size)
    return Path().apply {
        for (i in points.indices step 2) {
            val x = size.width - (920f - points[i]) * unit
            val y = size.height / 2 + (points[i + 1] + 480f) * unit
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
        close()
    }
}
