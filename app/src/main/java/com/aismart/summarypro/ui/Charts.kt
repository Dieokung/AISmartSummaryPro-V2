package com.aismart.summarypro.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * กราฟแท่งแบบเบา: วาดด้วย Canvas ครั้งเดียว (ไม่มีไลบรารีกราฟ, ไม่มีแอนิเมชันวนซ้ำ จึงไม่กิน CPU/แบตเตอรี่)
 * axisLabels แสดงใต้กราฟกระจายเท่า ๆ กัน (เช่น วันแรก/กลาง/สุดท้าย)
 */
@Composable
fun BarChart(
    values: List<Int>,
    axisLabels: List<String>,
    modifier: Modifier = Modifier,
    height: Dp = 120.dp,
    color: Color = Purple,
    highlightIndex: Int = -1
) {
    val max = (values.maxOrNull() ?: 0).coerceAtLeast(1)
    Column(modifier) {
        Canvas(Modifier.fillMaxWidth().height(height)) {
            val n = values.size
            if (n == 0) return@Canvas
            val slot = size.width / n
            val bw = (slot * 0.72f).coerceAtLeast(1f)
            values.forEachIndexed { i, v ->
                val h = if (v == 0) 3f else (size.height * v / max).coerceAtLeast(6f)
                drawRoundRect(
                    color = when {
                        v == 0 -> color.copy(alpha = 0.18f)
                        i == highlightIndex -> Blue
                        else -> color
                    },
                    topLeft = Offset(i * slot + (slot - bw) / 2f, size.height - h),
                    size = Size(bw, h),
                    cornerRadius = CornerRadius(bw / 3f, bw / 3f)
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            axisLabels.forEach { Text(it, color = Muted, fontSize = 10.sp) }
        }
    }
}

/** แถบสัดส่วนหลายสี (เช่น สัดส่วนหมวดข้อความ) */
@Composable
fun ProportionBar(parts: List<Pair<Color, Int>>, modifier: Modifier = Modifier) {
    val nz = parts.filter { it.second > 0 }
    Row(modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(7.dp)).background(SurfaceHi)) {
        nz.forEach { (c, v) -> Box(Modifier.weight(v.toFloat()).fillMaxHeight().background(c)) }
    }
}

/** แท่งแนวนอน 1 แถว (เช่น แอปที่ส่งข้อความมากที่สุด) */
@Composable
fun HBarRow(label: String, value: Int, max: Int, color: Color = Purple) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(96.dp))
        Box(Modifier.weight(1f).height(10.dp).clip(RoundedCornerShape(5.dp)).background(SurfaceHi)) {
            Box(
                Modifier.fillMaxWidth(fraction = (value.toFloat() / max.coerceAtLeast(1)).coerceIn(0.03f, 1f))
                    .fillMaxHeight().background(color)
            )
        }
        Text(value.toString(), fontSize = 12.sp, color = Muted, textAlign = TextAlign.End, modifier = Modifier.width(40.dp))
    }
}
