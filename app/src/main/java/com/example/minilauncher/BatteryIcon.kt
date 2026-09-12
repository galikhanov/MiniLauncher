package com.example.minilauncher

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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.core.content.ContextCompat

/*
 * The battery indicator in every screen's title row (MenuScaffold): an
 * outlined body filled to the charge level from its base, terminal on the
 * left, a grey bolt over the fill while the device is plugged in. Its state comes
 * straight from the system's battery broadcast, so the launcher and the
 * overlay service - two windows with nothing else in common - draw the same
 * thing without either owning it.
 */

data class BatteryStatus(val level: Int, val charging: Boolean)

private fun BatteryStatus(intent: Intent): BatteryStatus {
    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
    return BatteryStatus(
        level = if (level >= 0 && scale > 0) level * 100 / scale else 100,
        charging = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0,
    )
}

// Returned as State rather than a value: the icon reads it in its draw block,
// so a level change repaints the icon and recomposes nothing.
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
        // ACTION_BATTERY_CHANGED is sticky: registering hands back the current
        // state at once, so the first frame already shows the real level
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

@Composable
fun BatteryIcon(modifier: Modifier = Modifier) {
    val status = rememberBatteryStatus()
    Canvas(modifier.size(MenuDimens.BatteryIconSize)) {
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

        // The fill sits inside the outline with a gap of half a stroke and
        // grows from the base, away from the terminal
        val inset = stroke * 1.8f
        val inner = Size(bodyWidth - inset * 2, h - inset * 2)
        val fillWidth = inner.width * current.level / 100
        drawRoundRect(
            color = MenuColors.Content,
            topLeft = Offset(size.width - inset - fillWidth, inset),
            size = Size(fillWidth, inner.height),
            cornerRadius = CornerRadius(h * 0.05f),
        )
        if (current.charging) {
            drawPath(bolt(Offset(nubWidth + inset, inset), inner), MenuColors.BatteryBolt)
        }
    }
}

// A lightning bolt centred in [box], nearly as tall as the box and about half
// as wide
private fun bolt(topLeft: Offset, box: Size): Path {
    val h = box.height * 0.85f
    val w = h * 0.55f
    val x = topLeft.x + (box.width - w) / 2
    val y = topLeft.y + (box.height - h) / 2
    return Path().apply {
        moveTo(x + w * 0.6f, y)
        lineTo(x, y + h * 0.58f)
        lineTo(x + w * 0.45f, y + h * 0.58f)
        lineTo(x + w * 0.4f, y + h)
        lineTo(x + w, y + h * 0.42f)
        lineTo(x + w * 0.55f, y + h * 0.42f)
        close()
    }
}
