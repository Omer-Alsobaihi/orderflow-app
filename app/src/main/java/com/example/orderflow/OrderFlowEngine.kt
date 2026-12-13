package com.example.orderflow

import com.example.orderflow.data.Candle
import com.example.orderflow.data.Level
import com.example.orderflow.data.UiState
import com.example.orderflow.data.Wall
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.TreeMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

class OrderFlowEngine {

    private companion object {
        const val BANDS = 24
        const val MAX_CANDLES = 200
        const val TAG = "OrderFlow"
    }

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private val wsClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private var session: Job? = null
    private var currentSymbol: String? = null

    private val bids = TreeMap<Double, Double>(reverseOrder())
    private val asks = TreeMap<Double, Double>()

    private val candles = mutableListOf<Candle>()
    private var heat = arrayOf<DoubleArray>()
    private var bandMin = 0.0
    private var bandSpan = 1.0

    private var lastPrice = 0.0
    private var lastTime = 0L
    private var delta = 0.0
    private var volume = 0.0
    private var snapshotId = 0L
    private var bookReady = false
    private var lastPublish = 0L

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    fun start(symbol: String) {
        val clean = symbol.uppercase().replace(" ", "")
        if (clean == currentSymbol && session?.isActive == true) return
        session?.cancel()
        currentSymbol = clean
        reset()
        scope.launch { runSession(clean) }
    }

    private fun reset() {
        bids.clear()
        asks.clear()
        candles.clear()
        heat = arrayOf()
        bandMin = 0.0
        bandSpan = 1.0
        lastPrice = 0.0
        lastTime = 0L
        delta = 0.0
        volume = 0.0
        snapshotId = 0L
        bookReady = false
        lastPublish = 0L
        _state.value = UiState(symbol = currentSymbol ?: "", loading = true)
    }

    private suspend fun runSession(symbol: String) {
        _state.value = UiState(symbol = symbol, loading = true)
        try {
            val klines = fetchKlines(symbol)
            val aggs = fetchAggTrades(symbol)
            val depth = fetchDepth(symbol)
            loadSeed(klines, aggs, depth)
            publish(true)
            listenWs(symbol)
        } catch (t: Throwable) {
            _state.value = UiState(
                symbol = symbol,
                loading = false,
                error = t.message ?: "Network error"
            )
        }
    }

    private suspend fun listenWs(symbol: String) {
        val lower = symbol.lowercase()
        val url = "wss://stream.binance.com:9443/stream?streams=${lower}@trade/${lower}@depth@100ms"
        while (currentSymbol == symbol) {
            try {
                awaitWebSocket(url, symbol)
            } catch (_: Throwable) {
            }
            if (currentSymbol != symbol) break
            delay(2000)
        }
    }

    private suspend fun awaitWebSocket(url: String, symbol: String) {
        val request = Request.Builder().url(url).build()
        suspendCancellableCoroutine<Unit> { cont ->
            val ws = wsClient.newWebSocket(request, object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) {
                    handleMessage(text, symbol)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    cont.resume(Unit)
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    cont.resume(Unit)
                }
            })
            cont.invokeOnCancellation { ws.close(1000, null) }
        }
    }

    private fun handleMessage(text: String, symbol: String) {
        if (symbol != currentSymbol) return
        try {
            val root = JSONObject(text)
            val data = if (root.has("data")) root.getJSONObject("data") else root
            when (data.getString("e")) {
                "trade" -> onTrade(data)
                "depthUpdate" -> onDepth(data)
            }
            publish()
        } catch (_: Throwable) {
        }
    }

    private fun onTrade(d: JSONObject) {
        val price = d.getDouble("p")
        val qty = d.getDouble("q")
        val time = d.getLong("T")
        val maker = d.getBoolean("m")
        val signed = if (maker) -qty else qty
        lastPrice = price
        lastTime = time
        delta += signed
        volume += qty
        addCandle(price, qty, signed, time)
    }

    private fun addCandle(price: Double, qty: Double, signed: Double, time: Long) {
        val minute = time / 60000L * 60000L
        val last = candles.lastOrNull()
        if (last != null && minute < last.openTime) return
        if (last == null || minute != last.openTime) {
            if (candles.size >= MAX_CANDLES) {
                candles.removeAt(0)
                heat = Array(MAX_CANDLES) { i ->
                    if (i < MAX_CANDLES - 1) heat[i + 1] else DoubleArray(BANDS)
                }
            }
            candles.add(Candle(minute, price, price, price, price, qty, signed))
            if (heat.size != candles.size) {
                val copy = Array(candles.size) { i ->
                    if (i < heat.size) heat[i] else DoubleArray(BANDS)
                }
                heat = copy
            }
        }
        val idx = candles.lastIndex
        candles[idx].update(price, qty, signed)
        if (heat.isNotEmpty() && idx in heat.indices) {
            heat[idx][bandIndex(price)] += signed
        }
    }

    private fun onDepth(d: JSONObject) {
        if (!bookReady) return
        val u = d.getLong("u")
        val U = d.getLong("U")
        if (U <= snapshotId + 1 && u >= snapshotId) {
            applyLevels(d.getJSONArray("b"), bids)
            applyLevels(d.getJSONArray("a"), asks)
            snapshotId = u
        }
    }

    private fun applyLevels(arr: JSONArray, target: TreeMap<Double, Double>) {
        for (i in 0 until arr.length()) {
            val row = arr.getJSONArray(i)
            val price = row.getDouble(0)
            val qty = row.getDouble(1)
            if (qty == 0.0) target.remove(price) else target[price] = qty
        }
    }

    private fun loadSeed(klines: JSONArray, aggs: JSONArray, depth: JSONObject) {
        var low = Double.MAX_VALUE
        var high = -Double.MAX_VALUE
        for (i in 0 until klines.length()) {
            val k = klines.getJSONArray(i)
            if (k.getDouble(3) < low) low = k.getDouble(3)
            if (k.getDouble(2) > high) high = k.getDouble(2)
        }
        for (i in 0 until aggs.length()) {
            val a = aggs.getJSONArray(i)
            val p = a.getDouble(1)
            if (p < low) low = p
            if (p > high) high = p
        }
        if (high <= low) {
            low -= 1.0
            high += 1.0
        }
        val pad = (high - low) * 0.05
        bandMin = low - pad
        bandSpan = (high - low + pad * 2.0) / BANDS

        candles.clear()
        for (i in 0 until klines.length()) {
            val k = klines.getJSONArray(i)
            candles.add(
                Candle(
                    openTime = k.getLong(0),
                    open = k.getDouble(1),
                    high = k.getDouble(2),
                    low = k.getDouble(3),
                    close = k.getDouble(4),
                    volume = k.getDouble(5),
                    delta = 0.0
                )
            )
        }
        heat = Array(candles.size) { DoubleArray(BANDS) }
        val index = HashMap<Long, Int>(candles.size * 2)
        candles.forEachIndexed { i, c -> index[c.openTime] = i }

        for (i in 0 until aggs.length()) {
            val a = aggs.getJSONObject(i)
            val price = a.getDouble("p")
            val qty = a.getDouble("q")
            val time = a.getLong("T")
            val maker = a.getBoolean("m")
            val signed = if (maker) -qty else qty
            val minute = time / 60000L * 60000L
            val ci = index[minute]
            if (ci != null) {
                candles[ci].delta += signed
                heat[ci][bandIndex(price)] += signed
            }
            delta += signed
            volume += qty
            lastPrice = price
            lastTime = time
        }
        if (lastTime <= 0L && candles.isNotEmpty()) {
            lastPrice = candles.last().close
            lastTime = candles.last().openTime
        }

        snapshotId = depth.getLong("lastUpdateId")
        bids.clear()
        asks.clear()
        val bidsArr = depth.getJSONArray("bids")
        for (i in 0 until bidsArr.length()) {
            val row = bidsArr.getJSONArray(i)
            bids[row.getDouble(0)] = row.getDouble(1)
        }
        val asksArr = depth.getJSONArray("asks")
        for (i in 0 until asksArr.length()) {
            val row = asksArr.getJSONArray(i)
            asks[row.getDouble(0)] = row.getDouble(1)
        }
        bookReady = true
    }

    private fun publish(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastPublish < 120L) return
        lastPublish = now
        _state.value = buildState()
    }

    private fun buildState(): UiState {
        val bidList = bids.entries.take(15).map { Level(it.key, it.value) }
        val askList = asks.entries.take(15).map { Level(it.key, it.value) }
        val bidTotal = bidList.sumOf { it.qty }
        val askTotal = askList.sumOf { it.qty }
        val walls = buildWalls(bidList, "BID") + buildWalls(askList, "ASK")
        val spread = if (bids.isNotEmpty() && asks.isNotEmpty()) {
            asks.firstKey() - bids.firstKey()
        } else {
            0.0
        }
        val imbalance = if (bidTotal + askTotal > 0.0) {
            (bidTotal - askTotal) / (bidTotal + askTotal)
        } else {
            0.0
        }
        return UiState(
            symbol = currentSymbol ?: "",
            loading = false,
            lastPrice = lastPrice,
            lastTradeTime = lastTime,
            delta = delta,
            cumulativeVolume = volume,
            candles = candles.map { it.copy() },
            heat = heat.map { it.toList() },
            bids = bidList,
            asks = askList,
            walls = walls,
            spread = spread,
            imbalance = imbalance
        )
    }

    private fun buildWalls(list: List<Level>, side: String): List<Wall> {
        if (list.size < 3) return emptyList()
        val total = list.sumOf { it.qty }
        if (total <= 0.0) return emptyList()
        val avg = total / list.size
        var cum = 0.0
        val out = mutableListOf<Wall>()
        for (lvl in list) {
            cum += lvl.qty
            if (lvl.qty > avg * 4.0) {
                out.add(Wall(lvl.price, lvl.qty, side, cum / total * 100.0, true))
            }
        }
        return out
    }

    private fun bandIndex(price: Double): Int {
        if (bandSpan <= 0.0) return 0
        return ((price - bandMin) / bandSpan).toInt().coerceIn(0, BANDS - 1)
    }

    private fun fetchKlines(symbol: String): JSONArray =
        JSONArray(get("/api/v3/klines?symbol=$symbol&interval=1m&limit=200"))

    private fun fetchAggTrades(symbol: String): JSONArray =
        JSONArray(get("/api/v3/aggTrades?symbol=$symbol&limit=1000"))

    private fun fetchDepth(symbol: String): JSONObject =
        JSONObject(get("/api/v3/depth?symbol=$symbol&limit=100"))

    private fun get(path: String): String {
        val request = Request.Builder().url("https://api.binance.com$path").build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            return response.body?.string() ?: throw IOException("Empty response")
        }
    }
}