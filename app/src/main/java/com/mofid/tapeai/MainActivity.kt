

package com.mofid.tapeai

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.content.Intent
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Vibrator
import android.os.VibrationEffect
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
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
import androidx.compose.ui.platform.LocalContext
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
private val orange = Color(0xFFFFB74D)
private val white = Color(0xFFF1F5F9)
private val muted = Color(0xFF9EADB9)

data class StockQuote(
    val symbol: String,
    val last: String = "—",
    val closing: String = "—",
    val change: String = "—",
    val volume: String = "—",
    val value: String = "—",
    val realBuyCount: String = "—",
    val realSellCount: String = "—",
    val realBuyAvg: String = "—",
    val realSellAvg: String = "—",
    val power: String = "—",
    val moneyFlow: String = "—",
    val legalBuy: String = "—",
    val legalSell: String = "—",
    val error: String = ""
)

data class TradeSignal(
    val score: Int,
    val title: String,
    val reason: String,
    val color: Color
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { Dashboard() }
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
        if (result != null) return result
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
        val stream = if (code in 200..299) connection.inputStream
        else connection.errorStream
        val body = stream.bufferedReader(Charsets.UTF_8).use {
            it.readText()
        }
        if (code !in 200..299) throw Exception("خطای سرور: $code")
        return JSONObject(body)
    } finally {
        connection.disconnect()
    }
}

private fun findInstrumentCode(symbol: String): String {
    val encoded = URLEncoder.encode(symbol, "UTF-8")
    val json = getJson(
        "https://cdn.tsetmc.com/api/Instrument/GetInstrumentSearch/$encoded"
    )
    val instruments = json.optJSONArray("instrumentSearch")
        ?: throw Exception("نماد پیدا نشد")

    for (i in 0 until instruments.length()) {
        val item = instruments.optJSONObject(i) ?: continue
        if (item.optString("lVal18AFC") == symbol) {
            return item.optString("insCode")
        }
    }
    throw Exception("نماد دقیق پیدا نشد")
}

private fun fetchQuote(symbol: String): StockQuote {
    try {
        val code = findInstrumentCode(symbol)

        val quoteJson = getJson(
            "https://cdn.tsetmc.com/api/ClosingPrice/GetClosingPriceInfo/$code"
        )
        val info = quoteJson.optJSONObject("closingPriceInfo")
            ?: throw Exception("اطلاعات قیمت موجود نیست")

        val last = number(info, "pDrCotVal", "pl")
        val closing = number(info, "pClosing", "pc")
        val yesterday = number(info, "priceYesterday", "py")
        val volume = number(info, "qTotTran", "qTotTran5J")
        val value = number(info, "qTotCap")

        val percent = if (yesterday > 0) {
            (closing - yesterday) / yesterday * 100
        } else 0.0

        val clientJson = getJson(
            "https://cdn.tsetmc.com/api/ClientType/GetClientType/$code/1/0"
        )
        val client = clientJson.optJSONObject("clientType")
            ?: throw Exception("اطلاعات حقیقی و حقوقی موجود نیست")

        val buyIVol = number(client, "buy_I_Volume")
        val sellIVol = number(client, "sell_I_Volume")
        val buyNVol = number(client, "buy_N_Volume")
        val sellNVol = number(client, "sell_N_Volume")
        val buyCount = number(client, "buy_CountI", "buy_I_Count")
        val sellCount = number(client, "sell_CountI", "sell_I_Count")

        val buyAvg = if (buyCount > 0) buyIVol / buyCount else 0.0
        val sellAvg = if (sellCount > 0) sellIVol / sellCount else 0.0
        val power = if (sellAvg > 0) buyAvg / sellAvg else 0.0

        val buyValue = number(client, "buy_I_Value")
        val sellValue = number(client, "sell_I_Value")
        val netFlow = if (buyValue > 0 || sellValue > 0) {
            (buyValue - sellValue) / 10_000_000_000.0
        } else {
            (buyIVol - sellIVol) * closing / 10_000_000_000.0
        }

        return StockQuote(
            symbol = symbol,
            last = formatted(last),
            closing = formatted(closing),
            change = if (yesterday > 0)
                String.format(Locale.US, "%.2f%%", percent) else "—",
            volume = formatted(volume),
            value = formatted(value),
            realBuyCount = formatted(buyCount),
            realSellCount = formatted(sellCount),
            realBuyAvg = formatted(buyAvg),
            realSellAvg = formatted(sellAvg),
            power = if (power > 0)
                String.format(Locale.US, "%.2f", power) else "—",
            moneyFlow = String.format(Locale.US, "%.2f میلیارد تومان", netFlow),
            legalBuy = formatted(buyNVol),
            legalSell = formatted(sellNVol)
        )
    } catch (e: Exception) {
        return StockQuote(
            symbol = symbol,
            error = e.message ?: "خطا در دریافت اطلاعات"
        )
    }
}

private fun signalFor(q: StockQuote): TradeSignal {
    if (q.error.isNotBlank() || q.power == "—" || q.change == "—") {
        return TradeSignal(
            0, "داده ناکافی",
            "برای صدور هشدار اطلاعات کافی نیست", muted
        )
    }

    val power = q.power.toDoubleOrNull() ?: 0.0
    val change = q.change.replace("%", "").toDoubleOrNull() ?: 0.0
    val flow = q.moneyFlow
        .replace(" میلیارد تومان", "")
        .replace(",", "")
        .toDoubleOrNull() ?: 0.0

    var score = 0

    score += when {
        power >= 2.0 -> 4
        power >= 1.5 -> 3
        power >= 1.2 -> 2
        power < 0.7 -> -4
        power < 0.9 -> -3
        power < 1.0 -> -2
        else -> 0
    }

    score += when {
        flow >= 5 -> 3
        flow >= 1 -> 2
        flow > 0 -> 1
        flow <= -5 -> -3
        flow <= -1 -> -2
        flow < 0 -> -1
        else -> 0
    }

    score += when {
        change >= 2 -> 3
        change > 0 -> 2
        change <= -2 -> -3
        change < 0 -> -2
        else -> 0
    }

    score = score.coerceIn(-10, 10)

    return when {
        score >= 5 -> TradeSignal(
            score, "فرصت خرید",
            "قدرت خریدار و نشانه‌های مثبت", green
        )
        score >= 2 -> TradeSignal(
            score, "تمایل به خرید",
            "شرایط مثبت؛ نیازمند تأیید", green
        )
        score <= -5 -> TradeSignal(
            score, "هشدار فروش",
            "فشار فروش و نشانه‌های خروج پول", red
        )
        score <= -2 -> TradeSignal(
            score, "احتیاط",
            "ضعف تقاضا و احتمال افزایش فشار فروش", orange
        )
        else -> TradeSignal(
            score, "نگهداری / صبر",
            "سیگنال قوی خرید یا فروش دیده نمی‌شود", muted
        )
    }
}

private fun shareForChatGPT(context: Context, q: StockQuote) {
    val signal = signalFor(q)

    val message = """
تحلیل تخصصی نماد بورس ایران: ${q.symbol}

اطلاعات تابلو:
آخرین معامله: ${q.last} ریال
قیمت پایانی: ${q.closing} ریال
درصد تغییر: ${q.change}
حجم معاملات: ${q.volume}
ارزش معاملات: ${q.value}
تعداد خریداران حقیقی: ${q.realBuyCount}
تعداد فروشندگان حقیقی: ${q.realSellCount}
سرانه خرید حقیقی: ${q.realBuyAvg}
سرانه فروش حقیقی: ${q.realSellAvg}
قدرت خریدار به فروشنده: ${q.power}
خالص پول حقیقی: ${q.moneyFlow}
حجم خرید حقوقی: ${q.legalBuy}
حجم فروش حقوقی: ${q.legalSell}

امتیاز اولیه برنامه: ${signal.score} از ۱۰
وضعیت اولیه: ${signal.title}

لطفاً اطلاعات را مستقل بررسی کن و مشخص کن:
۱. خرید، نگهداری، احتیاط یا فروش؟
۲. آیا نشانه ورود یا خروج پول وجود دارد؟
۳. قدرت خریدار و فروشنده چگونه است؟
۴. نقاط حمایت و مقاومت احتمالی چیست؟
۵. چه اطلاعات دیگری برای تأیید تحلیل لازم است؟

اگر داده‌ها کافی نیستند صریح بگو. از ساختن قیمت یا اطلاعات لحظه‌ای خودداری کن.
""".trimIndent()

    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, message)
    }

    try {
        context.startActivity(
            Intent.createChooser(intent, "ارسال تحلیل به ChatGPT")
        )
    } catch (e: Exception) {
        Toast.makeText(context, "برنامه اشتراک‌گذاری در دسترس نیست", Toast.LENGTH_LONG).show()
    }
}

private fun playAlert(context: Context, score: Int) {
    try {
        val tone = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 90)
        tone.startTone(
            if (score >= 5) ToneGenerator.TONE_PROP_ACK
            else ToneGenerator.TONE_PROP_NACK,
            700
        )

        val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        if (vibrator.hasVibrator()) {
            vibrator.vibrate(
                VibrationEffect.createOneShot(
                    400,
                    VibrationEffect.DEFAULT_AMPLITUDE
                )
            )
        }
    } catch (_: Exception) {
    }
}

@Composable
fun SignalGauge(score: Int, color: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            for (i in 0 until 20) {
                val active = if (score < 0) {
                    i < 10 + score
                } else {
                    i in 10 until (10 + score)
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(10.dp)
                        .background(
                            if (active) color else Color(0xFF34434F),
                            RoundedCornerShape(3.dp)
                        )
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("۱۰-", color = red, fontSize = 11.sp)
            Text("۰", color = muted, fontSize = 11.sp)
            Text("۱۰+", color = green, fontSize = 11.sp)
        }
    }
}

@Composable
fun Dashboard() {
    val context = LocalContext.current
    val prefs = remember {
        context.getSharedPreferences("watchlist", Context.MODE_PRIVATE)
    }

    var symbols by remember {
        mutableStateOf(
            prefs.getString("symbols", "حفاری,بزاگرس")!!
                .split(",").map { it.trim() }.filter { it.isNotBlank() }
        )
    }

    var quotes by remember {
        mutableStateOf(symbols.map { StockQuote(it) })
    }
    var newSymbol by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var alarmEnabled by remember {
        mutableStateOf(prefs.getBoolean("alarm_enabled", true))
    }
    var status by remember { mutableStateOf("آماده دریافت اطلاعات") }
    var lastUpdate by remember { mutableStateOf("هنوز به‌روزرسانی نشده") }

    val handler = remember { Handler(Looper.getMainLooper()) }

    fun saveSymbols(list: List<String>) {
        prefs.edit().putString("symbols", list.joinToString(",")).apply()
    }

    fun refresh(targetSymbols: List<String>) {
        if (loading) return
        if (targetSymbols.isEmpty()) {
            status = "هنوز نمادی اضافه نشده است"
            return
        }

        loading = true
        status = "در حال دریافت اطلاعات..."

        thread {
            val results = targetSymbols.map { fetchQuote(it) }
            handler.post {
                quotes = results
                loading = false

                if (alarmEnabled) {
                    results.forEach { q ->
                        val signal = signalFor(q)
                        if (q.error.isBlank() &&
                            (signal.score >= 5 || signal.score <= -5)
                        ) {
                            playAlert(context, signal.score)
                        }
                    }
                }

                status = if (results.any { it.error.isNotBlank() })
                    "برخی اطلاعات دریافت نشد"
                else "اطلاعات دریافت شد"

                lastUpdate = SimpleDateFormat(
                    "HH:mm:ss", Locale.getDefault()
                ).format(Date())
            }
        }
    }

    fun addSymbol() {
        val symbol = newSymbol.trim()
        if (symbol.isBlank()) {
            status = "نام نماد را وارد کن"
            return
        }
        if (symbols.any { it.equals(symbol, ignoreCase = true) }) {
            status = "این نماد قبلاً اضافه شده است"
            return
        }

        val updated = symbols + symbol
        symbols = updated
        quotes = quotes + StockQuote(symbol)
        saveSymbols(updated)
        newSymbol = ""
        refresh(updated)
    }

    fun removeSymbol(symbol: String) {
        val updated = symbols.filterNot { it == symbol }
        symbols = updated
        quotes = quotes.filterNot { it.symbol == symbol }
        saveSymbols(updated)
        status = "نماد $symbol حذف شد"
    }

    LaunchedEffect(Unit) {
        refresh(symbols)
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
                        color = muted
                    )

                    Card(colors = CardDefaults.cardColors(containerColor = panel)) {
                        Column(Modifier.padding(16.dp)) {
                            Text("سرمایه کل: ۳۰۰ میلیون تومان")
                            Text("سرمایه شروع: ۳۰ میلیون تومان")
                            Text("حالت: آزمایشی و هشدار", color = green)
                        }
                    }

                    Card(colors = CardDefaults.cardColors(containerColor = panel)) {
                        Column(
                            Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("تنظیم هشدار صوتی", fontWeight = FontWeight.Bold)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(if (alarmEnabled) "آلارم روشن است" else "آلارم خاموش است")
                                Switch(
                                    checked = alarmEnabled,
                                    onCheckedChange = {
                                        alarmEnabled = it
                                        prefs.edit().putBoolean("alarm_enabled", it).apply()
                                    }
                                )
                            }
                            Text(
                                "در صورت امتیاز ۵+ یا ۵- هنگام به‌روزرسانی هشدار می‌دهد.",
                                color = muted,
                                fontSize = 12.sp
                            )
                        }
                    }

                    Text("افزودن نماد جدید", fontSize = 18.sp, fontWeight = FontWeight.Bold)

                    OutlinedTextField(
                        value = newSymbol,
                        onValueChange = { newSymbol = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("نام نماد، مثل فولاد") },
                        singleLine = true,
                        enabled = !loading
                    )

                    Button(
                        onClick = { addSymbol() },
                        enabled = !loading && newSymbol.isNotBlank(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("افزودن به دیده‌بان")
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("دیده‌بان نمادها", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Button(
                            onClick = { refresh(symbols) },
                            enabled = !loading
                        ) {
                            Text(if (loading) "در حال دریافت..." else "به‌روزرسانی")
                        }
                    }

                    quotes.forEach { quote ->
                        StockCard(
                            quote,
                            onRemove = { removeSymbol(quote.symbol) },
                            onAnalyze = { shareForChatGPT(context, quote) }
                        )
                    }

                    Card(colors = CardDefaults.cardColors(containerColor = panel)) {
                        Column(
                            Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Text("وضعیت اتصال", fontWeight = FontWeight.Bold)
                            Text(status, color = muted)
                            Text("آخرین بررسی: $lastUpdate", color = muted)
                        }
                    }

                    Card(colors = CardDefaults.cardColors(containerColor = panel)) {
                        Column(
                            Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Text("استراتژی تابلوخوانی", fontWeight = FontWeight.Bold)
                            Text("• قدرت خریدار و فروشنده")
                            Text("• ورود و خروج پول حقیقی")
                            Text("• بررسی تغییرات قیمت")
                            Text("• هشدار صوتی و لرزش")
                            Text("• تحلیل تکمیلی با ChatGPT")
                        }
                    }

                    Text(
                        "داده‌ها از سرویس عمومی TSETMC دریافت می‌شوند و ممکن است ناقص یا با تأخیر باشند. " +
                            "امتیاز فعلی مدل اولیه است و تضمین سود نیست. " +
                            "آلارم فقط هنگام به‌روزرسانی بررسی می‌شود و سفارش خرید یا فروش ثبت نمی‌کند.",
                        color = muted,
                        fontSize = 11.sp
                    )
                }
            }
        }
    }
}

@Composable
fun StockCard(
    q: StockQuote,
    onRemove: () -> Unit,
    onAnalyze: () -> Unit
) {
    val signal = signalFor(q)

    val changeColor = when {
        q.change.startsWith("-") -> red
        q.change != "—" -> green
        else -> muted
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = panel),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(q.symbol, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(q.change, color = changeColor, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(10.dp))
                    TextButton(onClick = onRemove) {
                        Text("حذف", color = red)
                    }
                }
            }

            HorizontalDivider(color = Color.DarkGray)

            Text("شاخص قدرت معاملاتی", fontWeight = FontWeight.Bold)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    if (signal.score > 0) "+${signal.score}" else signal.score.toString(),
                    color = signal.color,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(signal.title, color = signal.color, fontWeight = FontWeight.Bold)
            }

            SignalGauge(signal.score, signal.color)
            Text(signal.reason, color = muted, fontSize = 12.sp)

            Button(
                onClick = onAnalyze,
                modifier = Modifier.fillMaxWidth(),
                enabled = q.error.isBlank() && q.power != "—"
            ) {
                Text("تحلیل با ChatGPT")
            }

            HorizontalDivider(color = Color.DarkGray)

            Text("آخرین معامله: ${q.last} ریال")
            Text("قیمت پایانی: ${q.closing} ریال")
            Text("حجم معاملات: ${q.volume}")
            Text("ارزش معاملات: ${q.value}")

            HorizontalDivider(color = Color.DarkGray)

            Text("خریداران حقیقی: ${q.realBuyCount}")
            Text("فروشندگان حقیقی: ${q.realSellCount}")
            Text("سرانه خرید حقیقی: ${q.realBuyAvg}")
            Text("سرانه فروش حقیقی: ${q.realSellAvg}")
            Text("قدرت خریدار به فروشنده: ${q.power}")

            Text(
                "خالص پول حقیقی: ${q.moneyFlow}",
                color = if (q.moneyFlow.startsWith("-")) red else green
            )

            Text("حجم خرید حقوقی: ${q.legalBuy}")
            Text("حجم فروش حقوقی: ${q.legalSell}")

            if (q.error.isNotBlank()) {
                Text(q.error, color = red, fontSize = 12.sp)
            }
        }
    }
}
