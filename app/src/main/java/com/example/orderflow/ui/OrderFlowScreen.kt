package com.example.orderflow.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.orderflow.OrderFlowEngine
import com.example.orderflow.data.Level
import com.example.orderflow.data.UiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun OrderFlowScreen() {
    val engine = remember { OrderFlowEngine() }
    var symbolInput by remember { mutableStateOf("BTCUSDT") }
    val state by engine.state.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) { engine.start("BTCUSDT") }

    Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Order Flow", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            if (state.loading) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = symbolInput,
                onValueChange = { symbolInput = it.uppercase().take(20) },
                modifier = Modifier.weight(1f),
                singleLine = true,
                label = { Text("Symbol") }
            )
            Spacer(Modifier.width(8.dp))
            Button(onClick = { engine.start(symbolInput) }) { Text("Go") }
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf("BTCUSDT", "ETHUSDT", "BNBUSDT", "SOLUSDT", "XRPUSDT", "ADAUSDT").forEach { s ->
                FilterChip(
                    selected = state.symbol == s,
                    onClick = {
                        symbolInput = s
                        engine.start(s)
                    },
                    label = { Text(s) }
                )
            }
        }
        if (state.error != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = state.error.orEmpty(),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall
            )
        }
        Spacer(Modifier.height(8.dp))
        StatsRow(state)
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Candles: 1m    Heatmap: buy/sell volume by price band",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        ChartCanvas(
            state = state,
            modifier = Modifier.fillMaxWidth().weight(1f).padding(top = 6.dp)
        )
        Spacer(Modifier.height(8.dp))
        Text("Order book", style = MaterialTheme.typography.labelLarge)
        BookPanel(
            state = state,
            modifier = Modifier.fillMaxWidth().height(230.dp)
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "Binance WebSocket: trades + 100 ms depth. Keep the app open for live data.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun StatsRow(state: UiState) {
    val deltaColor = if (state.delta >= 0) Color(0xFF2E7D32) else Color(0xFFC62828)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            StatCard("Last", fmtPrice(state.lastPrice), Modifier.weight(1f))
            StatCard("Delta", fmtDelta(state.delta), Modifier.weight(1f), deltaColor)
            StatCard("Volume", fmtVolume(state.cumulativeVolume), Modifier.weight(1f))
            StatCard("Spread", if (state.spread > 0) fmtPrice(state.spread) else "-", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            StatCard("Imbalance", "${(state.imbalance * 100).toInt()}%", Modifier.weight(1f))
            StatCard("Walls", "${state.walls.size}", Modifier.weight(1f))
            StatCard("Bids/Asks", "${state.bids.size}/${state.asks.size}", Modifier.weight(1f))
            StatCard("Last trade", fmtTime(state.lastTradeTime), Modifier.weight(1f))
        }
    }
}

@Composable
private fun StatCard(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary
) {
    Card(modifier = modifier) {
        Column(Modifier.padding(8.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleSmall, color = color, maxLines = 1)
        }
    }
}

@Composable
fun BookPanel(state: UiState, modifier: Modifier = Modifier) {
    val maxQty = maxOf(
        state.bids.sumOf { it.qty },
        state.asks.sumOf { it.qty },
        1e-12
    )
    val wallPrices = state.walls.map { it.price }.toSet()
    Card(modifier = modifier.fillMaxWidth()) {
        Column(Modifier.padding(8.dp)) {
            Row(Modifier.fillMaxWidth()) {
                Text("Asks (best at bottom)", style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                Text(
                    "Bids (best at top)",
                    style = MaterialTheme.typography.labelMedium,
                    textAlign = TextAlign.End,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    state.asks.take(10).asReversed().forEach { lvl ->
                        BookRow(lvl, isBid = false, isWall = wallPrices.contains(lvl.price), maxQty = maxQty)
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    state.bids.take(10).forEach { lvl ->
                        BookRow(lvl, isBid = true, isWall = wallPrices.contains(lvl.price), maxQty = maxQty)
                    }
                }
            }
        }
    }
}

@Composable
private fun BookRow(level: Level, isBid: Boolean, isWall: Boolean, maxQty: Double) {
    val color = if (isBid) Color(0xFF2E7D32) else Color(0xFFC62828)
    val fraction = (level.qty / maxQty).toFloat().coerceIn(0f, 1f)
    Box(Modifier.fillMaxWidth().height(20.dp)) {
        Box(
            Modifier.fillMaxWidth(fraction).fillMaxSize().background(color.copy(alpha = 0.12f))
        )
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(fmtPrice(level.price), modifier = Modifier.weight(1.3f), style = MaterialTheme.typography.labelSmall)
            Text(fmtQty(level.qty), modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelSmall)
            if (isWall) {
                Text("WALL", color = Color(0xFFFFA000), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

private fun fmtPrice(v: Double): String {
    return if (v >= 100) "%,.2f".format(v) else "%,.5f".format(v)
}

private fun fmtQty(v: Double): String = "%,.6f".format(v)

private fun fmtDelta(v: Double): String = buildString {
    if (v >= 0) append("+")
    append("%,.4f".format(v))
}

private fun fmtVolume(v: Double): String = "%,.4f".format(v)

private fun fmtTime(ms: Long): String {
    if (ms <= 0L) return "-"
    val sdf = SimpleDateFormat("HH:mm:ss", Locale.US)
    return sdf.format(Date(ms))
}