
package com.mofid.tapeai

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

private val bg = Color(0xFF101820)
private val panel = Color(0xFF1B2833)
private val green = Color(0xFF25C685)
private val red = Color(0xFFFF6262)
private val white = Color(0xFFF1F5F9)
private val muted = Color(0xFF9EADB9)

data class StockQuote(
    val symbol: String,
    val last: String = "—",
    val closing: String = "—",
    val change: String = "—",
    val volume: String = "—",
    val value: String = "—",
    val error: String = ""
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            Dashboard()
        }
    }
}

private fun number(obj: JSONObject, vararg keys: String): Double {
    for (key in keys) {
        val value = obj.opt(key)
        val result = when (value) {
            is Number -> value.toDouble()
            is String -> value.toDoubleOrNull()
            else -> null
        }
        if (result != null && result != 0.0) return result
    }
    return 0.0
}

private fun formatted(value: Double): String {
    if (value == 0.0) return "—"
    return String.format(Locale.US, "%,.0f", value)
}

private fun getJson(address: String): JSONObject {
    val connection = URL(address).openConnection() as HttpURLConnection
    connection.requestMethod = "GET"
    connection.connectTimeout = 12000
    connection.readTimeout = 12000
    connection.setRequestProperty("User-Agent", "Mozilla/5.0")
    connection.setRequestProperty("Accept", "application/json")

    try {
        val code = connection.responseCode
        val stream = if (code in 200..299) {
            connection.inputStream
        } else {
            connection.errorStream
        }
        val body = stream.bufferedReader(Charsets.UTF_8).use {
            it.readText()
        }
        if (code !in 200..299) {
            throw Exception("خطای سرور: $code")
        }
        return JSONObject(body)
    } finally {
        connection.disconnect()
    }
}

private fun fetchQuote(symbol: String): StockQuote {
    try {
        val encoded = URLEncoder.encode(symbol, "UTF-8")
        val searchUrl =
            "https://cdn.tsetmc.com/api/Instrument/GetInstrumentSearch/$encoded"

        val searchJson = getJson(searchUrl)
        val instruments = searchJson.optJSONArray("instrumentSearch")
            ?: throw Exception("نماد پیدا نشد")

        var instrumentCode = ""

        for (i in 0 until instruments.length()) {
            val item = instruments.optJSONObject(i) ?: continue
            if (item.optString("lVal18AFC") == symbol) {
                instrumentCode = item.optString("insCode")
                break
            }
        }

        if (instrumentCode.isBlank() && instruments.length() > 0) {
            instrumentCode = instruments.optJSONObject(0)
                ?.optString("insCode") ?: ""
        }

        if (instrumentCode.isBlank()) {
            throw Exception("کد نماد دریافت نشد")
        }

        val quoteUrl =
            "https://cdn.tsetmc.com/api/ClosingPrice/GetClosingPriceInfo/$instrumentCode"

        val quoteJson = getJson(quoteUrl)
        val info = quoteJson.optJSONObject("closingPriceInfo")
            ?: throw Exception("اطلاعات قیمت موجود نیست")

        val last = number(info, "pDrCotVal", "pl")
        val closing = number(info, "pClosing", "pc")
        val yesterday = number(info, "priceYesterday", "py")
        val volume = number(info, "qTotTran", "qTotTran5J")
        val value = number(info, "qTotCap")

        val percent = if (yesterday > 0) {
            ((closing - yesterday) / yesterday) * 100
        } else {
            number(info, "priceChangePercent")
        }

        val changeText = if (yesterday > 0 || percent != 0.0) {
            String.format(Locale.US, "%.2f%%", percent)
        } else {
            "—"
        }

        return StockQuote(
            symbol = symbol,
            last = formatted(last),
            closing = formatted(closing),
            change = changeText,
            volume = formatted(volume),
            value = formatted(value)
        )
    } catch (e: Exception) {
        return StockQuote(
            symbol = symbol,
            error = e.message ?: "خطا در دریافت اطلاعات"
        )
    }
}

@Composable
fun Dashboard() {
    var quotes by remember {
        mutableStateOf(
            listOf(
                StockQuote("حفاری"),
                StockQuote("بزاگرس")
            )
        )
    }

    var loading by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("آماده دریافت اطلاعات") }
    var lastUpdate by remember { mutableStateOf("هنوز به‌روزرسانی نشده") }

    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    fun refresh() {
        if (loading) return

        loading = true
        status = "در حال دریافت اطلاعات از TSETMC..."

        thread {
            val results = listOf(
                fetchQuote("حفاری"),
                fetchQuote("بزاگرس")
            )

            mainHandler.post {
                quotes = results
                loading = false

                val hasError = results.any { it.error.isNotBlank() }

                status = if (hasError) {
                    "دریافت اطلاعات با خطا مواجه شد"
                } else {
                    "اطلاعات دریافت شد"
                }

                lastUpdate = SimpleDateFormat(
                    "HH:mm:ss",
                    Locale.getDefault()
                ).format(Date())
            }
        }
    }

    LaunchedEffect(Unit) {
        refresh()
    }

    CompositionLocalProvider(
        LocalLayoutDirection provides LayoutDirection.Rtl
    ) {
        MaterialTheme(
            colorScheme = darkColorScheme(
                background = bg,
                surface = panel,
                primary = green,
                onBackground = white,
                onSurface = white
            )
        ) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = bg
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text(
                        "MOFID TAPE AI",
                        color = green,
                        fontSize = 23.sp,
                        fontWeight = FontWeight.Bold
                    )

                    Text(
                        "سامانه هوشمند تابلوخوانی بورس تهران",
                        color = muted,
                        fontSize = 13.sp
                    )

                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = panel
                        ),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("سرمایه کل: ۳۰۰ میلیون تومان")
                            Text("سرمایه شروع: ۳۰ میلیون تومان")
                            Text(
                                "حالت معاملات: آزمایشی و هشدار",
                                color = green
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "دیده‌بان نمادها",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )

                        Button(
                            onClick = { refresh() },
                            enabled = !loading
                        ) {
                            Text(if (loading) "در حال دریافت..." else "به‌روزرسانی")
                        }
                    }

                    quotes.forEach { quote ->
                        StockCard(quote)
                    }

                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = panel
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                "وضعیت اتصال",
                                fontWeight = FontWeight.Bold
                            )
                            Text(status, color = muted)
                            Text(
                                "آخرین بررسی: $lastUpdate",
                                color = muted,
                                fontSize = 12.sp
                            )
                        }
                    }

                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = panel
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                "استراتژی تابلوخوانی",
                                fontWeight = FontWeight.Bold
                            )
                            Text("• بررسی قدرت خریدار و فروشنده")
                            Text("• بررسی ورود و خروج پول حقیقی")
                            Text("• شناسایی حجم غیرعادی")
                            Text("• بررسی شکست مقاومت و VWAP")
                            Text("• صدور هشدار برای تصمیم‌گیری دستی")
                        }
                    }

                    Text(
                        "توجه: اطلاعات از سرویس عمومی TSETMC دریافت می‌شود. " +
                                "ممکن است خارج از ساعات بازار یا به دلیل محدودیت شبکه در دسترس نباشد. " +
                                "این برنامه سفارش خرید یا فروش ثبت نمی‌کند.",
                        color = muted,
                        fontSize = 11.sp
                    )
                }
            }
        }
    }
}

@Composable
fun StockCard(quote: StockQuote) {
    val changeColor = when {
        quote.change.startsWith("-") -> red
        quote.change != "—" -> green
        else -> muted
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = panel
        ),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    quote.symbol,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    quote.change,
                    color = changeColor,
                    fontWeight = FontWeight.Bold
                )
            }

            HorizontalDivider(color = Color.DarkGray)

            Text("آخرین معامله: ${quote.last} ریال")
            Text("قیمت پایانی: ${quote.closing} ریال")
            Text("حجم معاملات: ${quote.volume}")
            Text("ارزش معاملات: ${quote.value}")

            if (quote.error.isNotBlank()) {
                Text(
                    quote.error,
                    color = red,
                    fontSize = 12.sp
                )
            }
        }
    }
}
