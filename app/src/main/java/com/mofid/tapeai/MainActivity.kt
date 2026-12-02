
package com.mofid.tapeai

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

private val bg = Color(0xFF101820)
private val panel = Color(0xFF1B2833)
private val green = Color(0xFF25C685)
private val red = Color(0xFFFF6262)
private val orange = Color(0xFFFFB74D)
private val white = Color(0xFFF1F5F9)
private val muted = Color(0xFF9EADB9)

private const val PREFS = "watchlist"
private const val WORK_NAME = "mofid_background_alert"
private const val CHANNEL_ID = "mofid_stock_alerts"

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
        createNotificationChannel(this)

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(
                arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1001
            )
        }

        setContent { Dashboard() }
    }
}

private fun createNotificationChannel(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "هشدارهای بورس",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "هشدار تغییر وضعیت نمادهای دیده‌بان"
            enableVibration(true)
            setSound(
                android.provider.Settings.System.DEFAULT_NOTIFICATION_URI,
                android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION)
                    .build()
            )
        }
        val manager = context.getSystemService(
            Context.NOTIFICATION_SERVICE
        ) as NotificationManager
        manager.createNotificationChannel(channel)
    }
}

private fun sendStockNotification(
    context: Context,
    symbol: String,
    signal: TradeSignal
) {
    createNotificationChannel(context)

    if (Build.VERSION.SDK_INT >= 33 &&
        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
        PackageManager.PERMISSION_GRANTED
    ) return

    val notification = Notification.Builder(context)
        .setSmallIcon(android.R.drawable.ic_dialog_info)
        .setContentTitle("$symbol: ${signal.title}")
        .setContentText("امتیاز ${signal.score} از ۱۰ — ${signal.reason}")
        .setAutoCancel(true)
        .setDefaults(Notification.DEFAULT_SOUND or Notification.DEFAULT_VIBRATE)
        .build()

    val manager = context.getSystemService(
        Context.NOTIFICATION_SERVICE
    ) as NotificationManager

    manager.notify(symbol.hashCode(), notification)
}

class StockAlertWorker(
    context: Context,
    params: WorkerParameters
) : Worker(context, params) {

    override fun doWork(): Result {
        val prefs = applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

        if (!prefs.getBoolean("alarm_enabled", true)) return Result.success()

        val symbols = prefs.getString("symbols", "حفاری,بزاگرس")
            .orEmpty().split(",").map { it.trim() }.filter { it.isNotBlank() }

        for (symbol in symbols) {
            try {
                val quote = fetchQuote(symbol)
                if (quote.error.isNotBlank()) continue

                val signal = signalFor(quote)
                val state = when {
                    signal.score >= 5 -> "BUY"
                    signal.score <= -5 -> "SELL"
                    else -> "NONE"
                }

                val key = "last_alert_$symbol"
                val previous = prefs.getString(key, "NONE")

                if (state != "NONE" && state != previous) {
                    sendStockNotification(applicationContext, symbol, signal)
                }

                prefs.edit().putString(key, state).apply()
            } catch (_: Exception) {
                // خطای یک نماد نباید بررسی نمادهای دیگر را متوقف کند.
            }
        }

        return Result.success()
    }
}

private fun scheduleBackgroundAlerts(context: Context) {
    val constraints = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()

    val request = PeriodicWorkRequestBuilder<StockAlertWorker>(
        15, TimeUnit.MINUTES
    ).setConstraints(constraints).build()

    WorkManager.getInstance(context).enqueueUniquePeriodicWork(
        WORK_NAME,
        ExistingPeriodicWorkPolicy.KEEP,
        request
    )
}

private fun cancelBackgroundAlerts(context: Context) {
    WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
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

        val body = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        if (code !in 200..299) throw Exception("خطای سرور: $code")
        return JSONObject(body)
    } finally {
        connection.disconnect()
    }
}

private fun findInstrumentCode(symbol: String): String {
    val encoded = URLEncoder.encode(symbol, "UTF-8")
    
private fun normalizeSymbol(value: String): String {
    return value.trim()
        .replace('ي', 'ی')
        .replace('ك', 'ک')
        .replace("ـ", "")
        .replace("\u200c", "")
        .replace(Regex("\\s+"), "")
        .replace(Regex("[\\u064B-\\u065F\\u0670]"), "")
}

private fun findInstrumentCode(symbol: String): String {
    val cleanSymbol = symbol.trim()
    if (cleanSymbol.isBlank()) {
        throw Exception("نام نماد خالی است")
    }

    val encoded = URLEncoder.encode(cleanSymbol, "UTF-8")
    val json = getJson(
        "https://cdn.tsetmc.com/api/Instrument/GetInstrumentSearch/$encoded"
    )

    val instruments = json.optJSONArray("instrumentSearch")
        ?: throw Exception("نماد در TSETMC پیدا نشد")

    val wanted = normalizeSymbol(cleanSymbol)

    for (i in 0 until instruments.length()) {
        val item = instruments.optJSONObject(i) ?: continue
        val listedSymbol = item.optString("lVal18AFC")
        val code = item.optString("insCode")

        if (code.isNotBlank() &&
            normalizeSymbol(listedSymbol) == wanted
        ) {
            return code
        }
    }

    throw Exception("نماد دقیق پیدا نشد؛ املای نماد را بررسی کن")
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

        val percent = if (yesterday > 0)
            (closing - yesterday) / yesterday * 100 else 0.0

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
        return StockQuote(symbol = symbol, error = e.message ?: "خطا در دریافت اطلاعات")
    }
}

private fun signalFor(q: StockQuote): TradeSignal {
    if (q.error.isNotBlank() || q.power == "—" || q.change == "—") {
        return TradeSignal(0, "داده ناکافی", "اطلاعات کافی نیست", muted)
    }

    val power = q.power.toDoubleOrNull() ?: 0.0
    val change = q.change.replace("%", "").toDoubleOrNull() ?: 0.0
    val flow = q.moneyFlow.replace(" میلیارد تومان", "")
        .replace(",", "").toDoubleOrNull() ?: 0.0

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
        score >= 5 -> TradeSignal(score, "فرصت خرید", "نشانه‌های مثبت تابلو", green)
        score >= 2 -> TradeSignal(score, "تمایل به خرید", "نیازمند تأیید بیشتر", green)
        score <= -5 -> TradeSignal(score, "هشدار فروش", "فشار فروش و نشانه‌های منفی", red)
        score <= -2 -> TradeSignal(score, "احتیاط", "ضعف تقاضا", orange)
        else -> TradeSignal(score, "نگهداری / صبر", "سیگنال قوی دیده نمی‌شود", muted)
    }
}

private fun shareForChatGPT(context: Context, q: StockQuote) {
    val signal = signalFor(q)
    val message = """
تحلیل نماد بورس ایران: ${q.symbol}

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

لطفاً خرید، نگهداری، احتیاط یا فروش را بررسی کن.
ورود و خروج پول، قدرت خریدار و فروشنده و ریسک تحلیل را توضیح بده.
قیمت یا داده‌ای را که در اختیار نداری حدس نزن.
""".trimIndent()

    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, message)
    }

    try {
        context.startActivity(Intent.createChooser(intent, "ارسال تحلیل به ChatGPT"))
    } catch (_: Exception) {
        Toast.makeText(context, "اشتراک‌گذاری در دسترس نیست", Toast.LENGTH_LONG).show()
    }
}

@Composable
private fun SignalGauge(score: Int, color: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            for (i in 0 until 20) {
                val active = if (score < 0) i >= 10 + score && i < 10
                else i >= 10 && i < 10 + score

                Box(
                    Modifier.weight(1f).height(10.dp).background(
                        if (active) color else Color(0xFF34434F),
                        RoundedCornerShape(3.dp)
                    )
                )
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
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
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    var symbols by remember {
        mutableStateOf(
            prefs.getString("symbols", "حفاری,بزاگرس")!!
                .split(",").map { it.trim() }.filter { it.isNotBlank() }
        )
    }
    var quotes by remember { mutableStateOf(symbols.map { StockQuote(it) }) }
    var newSymbol by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var alarmEnabled by remember {
        mutableStateOf(prefs.getBoolean("alarm_enabled", true))
    }
    var status by remember { mutableStateOf("آماده دریافت اطلاعات") }
    var lastUpdate by remember { mutableStateOf("هنوز به‌روزرسانی نشده") }

    val liveAlerts = remember(quotes) {
        quotes.flatMap { q ->
            if (q.error.isNotBlank() || q.power == "—" || q.change == "—") {
                emptyList()
            } else {
                val power = q.power.replace(",", "").toDoubleOrNull() ?: 0.0
                val flow = q.moneyFlow
                    .replace(" میلیارد تومان", "")
                    .replace(",", "").toDoubleOrNull() ?: 0.0
                val signal = signalFor(q)

                buildList {
                    if (signal.score <= -5) {
                        add("${q.symbol}: فشار فروش قوی؛ احتمال عرضه سنگین")
                    }
                    if (power in 0.01..0.90) {
                        add("${q.symbol}: کاهش قدرت خریدار؛ قدرت فعلی ${q.power}")
                    }
                    if (flow <= -1.0) {
                        add("${q.symbol}: خروج پول حقیقی؛ خالص جریان ${q.moneyFlow}")
                    }
                }
            }
        }
    }

    fun saveSymbols(list: List<String>) {
        prefs.edit().putString("symbols", list.joinToString(",")).apply()
    }

    fun refresh(target: List<String>) {
        if (loading || target.isEmpty()) return
        loading = true
        status = "در حال دریافت اطلاعات..."

        thread {
            val results = target.map { fetchQuote(it) }
            android.os.Handler(context.mainLooper).post {
                quotes = results
                loading = false
                status = if (results.any { it.error.isNotBlank() })
                    "برخی اطلاعات دریافت نشد" else "اطلاعات دریافت شد"
                lastUpdate = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
            }
        }
    }

    fun addSymbol() {
        val symbol = newSymbol.trim()
        if (symbol.isBlank()) return
        if (symbols.any { it.equals(symbol, true) }) {
            status = "این نماد قبلاً اضافه شده است"
            return
        }
        symbols = symbols + symbol
        quotes = quotes + StockQuote(symbol)
        saveSymbols(symbols)
        newSymbol = ""
        refresh(symbols)
    }

    fun removeSymbol(symbol: String) {
        symbols = symbols.filterNot { it == symbol }
        quotes = quotes.filterNot { it.symbol == symbol }
        saveSymbols(symbols)
        status = "نماد حذف شد"
    }

    LaunchedEffect(Unit) {
        if (alarmEnabled) scheduleBackgroundAlerts(context)
        refresh(symbols)
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        MaterialTheme(
            colorScheme = darkColorScheme(
                background = bg,
                surface = panel,
                primary = green,
                onBackground = white,
                onSurface = white
            )
        ) {
            Surface(Modifier.fillMaxSize(), color = bg) {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text("MOFID TAPE AI", color = green, fontSize = 23.sp, fontWeight = FontWeight.Bold)
                    Text("سامانه هوشمند تابلوخوانی بورس تهران", color = muted)

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = Color.White),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Column(
                            Modifier.fillMaxWidth().padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Text(
                                "هشدارهای تابلوخوانی",
                                color = Color(0xFFB71C1C),
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp
                            )
                            if (liveAlerts.isEmpty()) {
                                Text(
                                    "در داده‌های فعلی هشدار معتبری ثبت نشده است.",
                                    color = Color(0xFFB71C1C),
                                    fontSize = 13.sp
                                )
                            } else {
                                liveAlerts.forEach { alert ->
                                    Text(
                                        "● $alert",
                                        color = Color(0xFFB71C1C),
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 13.sp
                                    )
                                }
                            }
                        }
                    }

                    Card(colors = CardDefaults.cardColors(containerColor = panel)) {
                        Column(Modifier.padding(16.dp)) {
                            Text("سرمایه کل: ۳۰۰ میلیون تومان")
                            Text("سرمایه شروع آزمایشی: ۳۰ میلیون تومان")
                            Text("حالت: تحلیل و هشدار؛ بدون ثبت سفارش", color = green)
                        }
                    }

                    Card(colors = CardDefaults.cardColors(containerColor = panel)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("هشدار خودکار پس‌زمینه", fontWeight = FontWeight.Bold)
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(if (alarmEnabled) "روشن" else "خاموش")
                                Switch(
                                    checked = alarmEnabled,
                                    onCheckedChange = {
                                        alarmEnabled = it
                                        prefs.edit().putBoolean("alarm_enabled", it).apply()
                                        if (it) scheduleBackgroundAlerts(context)
                                        else cancelBackgroundAlerts(context)
                                        status = if (it) "بررسی خودکار فعال شد" else "هشدار خودکار خاموش شد"
                                    }
                                )
                            }
                            Text(
                                "بررسی در بازه‌های حداقل ۱۵ دقیقه‌ای؛ ممکن است اندروید اجرای آن را به تأخیر بیندازد.",
                                color = muted,
                                fontSize = 12.sp
                            )
                            Text(
                                "هشدار فقط هنگام تغییر وضعیت به خرید قوی یا فروش قوی ارسال می‌شود.",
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
                    ) { Text("افزودن به دیده‌بان") }

                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("دیده‌بان نمادها", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Button(onClick = { refresh(symbols) }, enabled = !loading) {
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
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            Text("وضعیت اتصال", fontWeight = FontWeight.Bold)
                            Text(status, color = muted)
                            Text("آخرین بررسی: $lastUpdate", color = muted)
                        }
                    }

                    Text(
                        "اطلاعات از سرویس عمومی TSETMC دریافت می‌شود و ممکن است ناقص یا با تأخیر باشد. امتیاز مدل اولیه است و تضمین سود نیست. تحلیل ChatGPT از طریق اشتراک‌گذاری متن انجام می‌شود، نه اتصال مستقیم API.",
                        color = muted,
                        fontSize = 11.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun StockCard(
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
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = panel),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(q.symbol, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(q.change, color = changeColor, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = onRemove) { Text("حذف", color = red) }
                }
            }

            HorizontalDivider(color = Color.DarkGray)
            Text("شاخص قدرت معاملاتی", fontWeight = FontWeight.Bold)
            Row(
                Modifier.fillMaxWidth(),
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
                Modifier.fillMaxWidth(),
                enabled = q.error.isBlank() && q.power != "—"
            ) { Text("تحلیل با ChatGPT") }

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
            Text("خالص پول حقیقی: ${q.moneyFlow}", color = if (q.moneyFlow.startsWith("-")) red else green)
            Text("حجم خرید حقوقی: ${q.legalBuy}")
            Text("حجم فروش حقوقی: ${q.legalSell}")

            if (q.error.isNotBlank()) {
                Text(q.error, color = red, fontSize = 12.sp)
            }
        }
    }
}

