package com.example.orderflow.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp
import com.example.orderflow.data.UiState
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

@Composable
fun ChartCanvas(state: UiState, modifier: Modifier = Modifier) {
    val candles = state.candles
    val heat = state.heat
    Canvas(modifier = modifier) {
        if (candles.size < 2) return@Canvas

        val w = size.width
        val h = size.height
        val left = 8f
        val right = 8f
        val top = 8f
        val bottom = 8f
        val volumeH = 38f
        val plotH = h - top - bottom - volumeH
        if (plotH <= 10f) return@Canvas

        var minP = Double.MAX_VALUE
        var maxP = -Double.MAX_VALUE
        var maxV = 0.0
        candles.forEach { c ->
            minP = min(minP, c.low)
            maxP = max(maxP, c.high)
            maxV = max(maxV, c.volume)
        }
        if (maxP <= minP) maxP = minP + 1.0
        val pad = (maxP - minP) * 0.08
        minP -= pad
        maxP += pad

        val n = candles.size
        val plotW = w - left - right
        val step = plotW / n

        fun y(price: Double): Float {
            val f = ((price - minP) / (maxP - minP)).toFloat()
            return top + (1f - f) * plotH
        }

        val heatRows = min(heat.size, n)
        if (heatRows > 0 && heat[0].isNotEmpty()) {
            val bands = heat[0].size
            val bandH = plotH / bands
            var maxAbs = 0.0
            for (i in 0 until heatRows) {
                for (b in 0 until bands) maxAbs = max(maxAbs, abs(heat[i][b]))
            }
            maxAbs = max(maxAbs, 1e-12)
            for (i in 0 until heatRows) {
                val x = left + i * step
                val cw = max(step * 0.92f, 1f)
                for (b in 0 until bands) {
                    val v = heat[i][b]
                    if (v == 0.0) continue
                    val inten = min(abs(v) / maxAbs, 1.0).toFloat()
                    val alpha = 0.10f + 0.45f * inten
                    val color = if (v >= 0) Color.Green else Color.Red
                    val y0 = top + (bands - 1 - b) * bandH
                    drawRect(
                        color = color.copy(alpha = alpha * 0.35f),
                        topLeft = Offset(x, y0),
                        size = Size(cw, bandH + 0.5f)
                    )
                }
            }
        }

        val grid = Color(0x22000000)
        for (i in 0..4) {
            val gy = top + plotH * i / 4f
            drawLine(grid, Offset(left, gy), Offset(w - right, gy), 1f)
        }

        val bodyW = max(step * 0.55f, 1f)
        candles.forEachIndexed { i, c ->
            val cx = left + i * step + step / 2f
            val up = c.close >= c.open
            val color = if (up) Color(0xFF2E7D32) else Color(0xFFC62828)
            val yHigh = y(c.high)
            val yLow = y(c.low)
            val yOpen = y(c.open)
            val yClose = y(c.close)
            drawLine(color, Offset(cx, yHigh), Offset(cx, yLow), 1f)
            val topY = min(yOpen, yClose)
            val bodyH = max(abs(yClose - yOpen), 1f)
            drawRect(
                color = color,
                topLeft = Offset(cx - bodyW / 2f, topY),
                size = Size(bodyW, bodyH)
            )
        }

        val volTop = top + plotH + 6f
        candles.forEachIndexed { i, c ->
            val x = left + i * step + step * 0.15f
            val cw = max(step * 0.7f, 1f)
            val bh = if (maxV > 0.0) (c.volume / maxV).toFloat() * volumeH else 0f
            val color = if (c.close >= c.open) Color(0xFF2E7D32) else Color(0xFFC62828)
            drawRect(
                color = color.copy(alpha = 0.55f),
                topLeft = Offset(x, volTop + volumeH - bh),
                size = Size(cw, bh)
            )
        }
        drawLine(Color(0x44000000), Offset(left, volTop + volumeH), Offset(w - right, volTop + volumeH), 1f)
    }
}