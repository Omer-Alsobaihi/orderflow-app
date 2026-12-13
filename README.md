# Order Flow

Android app for live Binance order-flow analysis. Pick a symbol (for example
BTCUSDT), and the app streams trades and 100 ms order-book deltas from Binance
and shows:

- 1-minute candlestick chart with volume
- an order-flow heatmap (buy/sell volume per price band and candle)
- cumulative delta and observed volume
- top bid/ask levels with large levels marked as walls

The app uses the Binance public market-data WebSocket and REST endpoints; no API
key is needed. Calculations run on the CPU (Kotlin); chart rendering uses the
GPU through Compose. The NPU is not used because order-flow math is simple
arithmetic, not neural-network inference, and NNAPI would add overhead without
reducing latency.

## Build

GitHub Actions builds a debug APK on every push to main. Download the
`orderflow-debug-apk` artifact from the Actions run, or build locally with the
Android SDK and JDK 17:

```
./gradlew assembleDebug
```

The debug APK is for sideloading and is not Play Store ready.