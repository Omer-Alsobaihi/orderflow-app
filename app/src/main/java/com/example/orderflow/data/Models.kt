package com.example.orderflow.data

data class Trade(
    val price: Double,
    val qty: Double,
    val buyerIsMaker: Boolean,
    val time: Long
) {
    val signedQty: Double get() = if (buyerIsMaker) -qty else qty
}

data class Candle(
    val openTime: Long,
    var open: Double,
    var high: Double,
    var low: Double,
    var close: Double,
    var volume: Double,
    var delta: Double
) {
    fun update(price: Double, qty: Double, signed: Double) {
        if (price > high) high = price
        if (price < low) low = price
        close = price
        volume += qty
        delta += signed
    }
}

data class Level(val price: Double, val qty: Double)

data class Wall(
    val price: Double,
    val qty: Double,
    val side: String,
    val cumPct: Double,
    val isWall: Boolean
)

data class UiState(
    val symbol: String = "",
    val loading: Boolean = true,
    val error: String? = null,
    val lastPrice: Double = 0.0,
    val lastTradeTime: Long = 0L,
    val delta: Double = 0.0,
    val cumulativeVolume: Double = 0.0,
    val candles: List<Candle> = emptyList(),
    val heat: List<List<Double>> = emptyList(),
    val bids: List<Level> = emptyList(),
    val asks: List<Level> = emptyList(),
    val walls: List<Wall> = emptyList(),
    val spread: Double = 0.0,
    val imbalance: Double = 0.0
)