package com.screener.app

import android.graphics.Color
import android.os.Bundle
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {

    private lateinit var btnScan: Button
    private lateinit var progressBar: ProgressBar
    private lateinit var resultContainer: LinearLayout
    private lateinit var etRsiMin: EditText
    private lateinit var etRsiMax: EditText

    private val cryptoList = listOf("BTCUSDT", "ETHUSDT", "SOLUSDT", "BNBUSDT", "XRPUSDT", "SUIUSDT")
    private val idxList = listOf("BBCA.JK", "BBRI.JK", "BMRI.JK", "TLKM.JK", "ASII.JK", "ENRG.JK", "BUMI.JK")
    private val usList = listOf("AAPL", "MSFT", "NVDA", "TSLA", "AMZN", "META", "AMD")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val rootScroll = ScrollView(this)
        val mainLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 40, 40, 40)
        }

        val title = TextView(this).apply {
            text = "📊 Multi-Market Screener"
            textSize = 22f
            setTextColor(Color.BLACK)
        }

        val filterRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 24, 0, 24)
        }

        etRsiMin = EditText(this).apply {
            hint = "RSI Min (40)"
            setText("40")
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        etRsiMax = EditText(this).apply {
            hint = "RSI Max (70)"
            setText("70")
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        filterRow.addView(etRsiMin)
        filterRow.addView(etRsiMax)

        btnScan = Button(this).apply {
            text = "🚀 Jalankan Screening"
            setBackgroundColor(Color.parseColor("#1976D2"))
            setTextColor(Color.WHITE)
        }

        progressBar = ProgressBar(this).apply {
            visibility = ProgressBar.GONE
        }

        resultContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 30, 0, 0)
        }

        mainLayout.addView(title)
        mainLayout.addView(filterRow)
        mainLayout.addView(btnScan)
        mainLayout.addView(progressBar)
        mainLayout.addView(resultContainer)
        rootScroll.addView(mainLayout)
        setContentView(rootScroll)

        btnScan.setOnClickListener {
            runScreening()
        }
    }

    private fun runScreening() {
        val rsiMin = etRsiMin.text.toString().toDoubleOrNull() ?: 40.0
        val rsiMax = etRsiMax.text.toString().toDoubleOrNull() ?: 70.0

        btnScan.isEnabled = false
        progressBar.visibility = ProgressBar.VISIBLE
        resultContainer.removeAllViews()

        CoroutineScope(Dispatchers.IO).launch {
            val results = mutableListOf<String>()

            for (sym in cryptoList) {
                fetchBinance(sym)?.let { (closes, vols) ->
                    evaluate("CRYPTO", sym, closes, vols, rsiMin, rsiMax)?.let { results.add(it) }
                }
            }

            for (sym in idxList) {
                fetchYahoo(sym)?.let { (closes, vols) ->
                    evaluate("SAHAM IDX", sym.replace(".JK", ""), closes, vols, rsiMin, rsiMax)?.let { results.add(it) }
                }
            }

            for (sym in usList) {
                fetchYahoo(sym)?.let { (closes, vols) ->
                    evaluate("SAHAM US", sym, closes, vols, rsiMin, rsiMax)?.let { results.add(it) }
                }
            }

            withContext(Dispatchers.Main) {
                btnScan.isEnabled = true
                progressBar.visibility = ProgressBar.GONE

                if (results.isEmpty()) {
                    addCard("Tidak ada aset yang memenuhi kriteria saat ini.")
                } else {
                    results.forEach { addCard(it) }
                }
            }
        }
    }

    private fun addCard(text: String) {
        val card = TextView(this).apply {
            this.text = text
            textSize = 15f
            setTextColor(Color.BLACK)
            setBackgroundColor(Color.parseColor("#F1F3F4"))
            setPadding(32, 28, 32, 28)
            val params = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            params.setMargins(0, 0, 0, 20)
            layoutParams = params
        }
        resultContainer.addView(card)
    }

    private fun evaluate(market: String, ticker: String, closes: List<Double>, vols: List<Double>, rsiMin: Double, rsiMax: Double): String? {
        if (closes.size < 60) return null
        val ema20 = calcEma(closes, 20)
        val ema50 = calcEma(closes, 50)
        val rsi = calcRsi(closes, 14)
        val avgVol = vols.takeLast(20).average()
        val lastClose = closes.last()
        val lastVol = vols.last()

        if (lastClose > ema20 && ema20 > ema50 && rsi in rsiMin..rsiMax && lastVol > avgVol) {
            val volRatio = ((lastVol / avgVol) * 100).roundToInt() / 100.0
            val rsiRound = (rsi * 10).roundToInt() / 10.0
            return "[$market] $ticker\nHarga: $lastClose | RSI: $rsiRound | Vol: ${volRatio}x"
        }
        return null
    }

    private fun calcEma(data: List<Double>, period: Int): Double {
        val k = 2.0 / (period + 1)
        var ema = data.take(period).average()
        for (i in period until data.size) {
            ema = data[i] * k + ema * (1 - k)
        }
        return ema
    }

    private fun calcRsi(data: List<Double>, period: Int): Double {
        var gains = 0.0
        var losses = 0.0
        for (i in data.size - period until data.size) {
            val diff = data[i] - data[i - 1]
            if (diff >= 0) gains += diff else losses -= diff
        }
        if (losses == 0.0) return 100.0
        val rs = (gains / period) / (losses / period)
        return 100.0 - (100.0 / (1.0 + rs))
    }

    private fun fetchBinance(symbol: String): Pair<List<Double>, List<Double>>? {
        return try {
            val url = URL("https://api.binance.com/api/v3/klines?symbol=$symbol&interval=4h&limit=100")
            val json = JSONArray(url.readText())
            val closes = mutableListOf<Double>()
            val vols = mutableListOf<Double>()
            for (i in 0 until json.length()) {
                val candle = json.getJSONArray(i)
                closes.add(candle.getString(4).toDouble())
                vols.add(candle.getString(5).toDouble())
            }
            Pair(closes, vols)
        } catch (e: Exception) { null }
    }

    private fun fetchYahoo(symbol: String): Pair<List<Double>, List<Double>>? {
        return try {
            val url = URL("https://query1.finance.yahoo.com/v8/finance/chart/$symbol?interval=1d&range=6mo")
            val conn = url.openConnection() as HttpURLConnection
            conn.setRequestProperty("User-Agent", "Mozilla/5.0")
            val root = JSONObject(conn.inputStream.bufferedReader().readText())
            val result = root.getJSONObject("chart").getJSONArray("result").getJSONObject(0)
            val quote = result.getJSONObject("indicators").getJSONArray("quote").getJSONObject(0)
            val closeArr = quote.getJSONArray("close")
            val volArr = quote.getJSONArray("volume")
            val closes = mutableListOf<Double>()
            val vols = mutableListOf<Double>()
            for (i in 0 until closeArr.length()) {
                if (!closeArr.isNull(i) && !volArr.isNull(i)) {
                    closes.add(closeArr.getDouble(i))
                    vols.add(volArr.getDouble(i))
                }
            }
            Pair(closes, vols)
        } catch (e: Exception) { null }
    }
}
