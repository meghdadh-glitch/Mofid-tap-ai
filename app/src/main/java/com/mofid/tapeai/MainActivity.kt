
package com.mofid.tapeai

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val DarkBg = Color(0xFF10151F)
private val CardBg = Color(0xFF1C2635)
private val Green = Color(0xFF28C889)
private val Red = Color(0xFFFF626C)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Dashboard()
            }
        }
    }
}

@Composable
fun Dashboard() {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = DarkBg
    ) {
        LazyColumn(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Text(
                    "MOFID TAPE AI",
                    color = Green,
                    fontSize = 25.sp,
                    fontWeight = FontWeight.Bold
                )

                Text(
                    "دستیار هوشمند تابلوخوانی بورس تهران",
                    color = Color.LightGray,
                    fontSize = 14.sp
                )
            }

            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = CardBg
                    ),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(Modifier.padding(18.dp)) {
                        Text(
                            "سرمایه معاملاتی",
                            color = Color.White
                        )

                        Text(
                            "۳۰۰,۰۰۰,۰۰۰ تومان",
                            color = Green,
                            fontSize = 23.sp,
                            fontWeight = FontWeight.Bold
                        )

                        Text(
                            "سرمایه شروع: ۳۰ میلیون تومان",
                            color = Color.LightGray
                        )

                        Text(
                            "حالت: معاملات آزمایشی",
                            color = Green
                        )
                    }
                }
            }

            item {
                Text(
                    "نمادهای تحت نظارت",
                    color = Color.White,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            item {
                StockCard(
                    "حفاری",
                    "در انتظار دریافت داده",
                    "—",
                    Green
                )
            }

            item {
                StockCard(
                    "بزاگرس",
                    "در انتظار دریافت داده",
                    "—",
                    Green
                )
            }

            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = CardBg
                    ),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            "موتور تحلیل تابلو",
                            color = Green,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )

                        Spacer(Modifier.height(10.dp))

                        Text(
                            "• قدرت خریدار و فروشنده",
                            color = Color.White
                        )

                        Text(
                            "• ورود و خروج پول حقیقی",
                            color = Color.White
                        )

                        Text(
                            "• حجم غیرعادی معاملات",
                            color = Color.White
                        )

                        Text(
                            "• شکست مقاومت و VWAP",
                            color = Color.White
                        )
                    }
                }
            }

            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = CardBg
                    ),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text(
                            "هشدارها",
                            color = Green,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )

                        Text(
                            "هنوز هشداری ثبت نشده است.",
                            color = Color.LightGray
                        )
                    }
                }
            }

            item {
                Text(
                    "نسخه اولیه | داده‌ها هنوز زنده نیستند",
                    color = Color.Gray,
                    fontSize = 12.sp,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
fun StockCard(
    symbol: String,
    status: String,
    price: String,
    statusColor: Color
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = CardBg
        ),
        shape = RoundedCornerShape(16.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    symbol,
                    color = Color.White,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold
                )

                Text(
                    status,
                    color = statusColor,
                    fontSize = 13.sp
                )
            }

            Text(
                price,
                color = Color.White
            )
        }
    }
}
