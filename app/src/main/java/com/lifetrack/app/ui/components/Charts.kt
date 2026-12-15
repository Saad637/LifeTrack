package com.lifetrack.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lifetrack.app.ui.theme.LocalStatusColors
import com.lifetrack.app.util.narrow
import com.lifetrack.app.util.short
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters

/**
 * Line chart of percentages (0..100). Null values are gaps (no data that day) and are not drawn
 * as zero. [labels] are shown under the points, every [labelEvery]-th one.
 */
@Composable
fun LineChart(
    values: List<Int?>,
    labels: List<String>,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    labelEvery: Int = 1
) {
    val measurer = rememberTextMeasurer()
    val axisColor = MaterialTheme.colorScheme.outlineVariant
    val textColor = MaterialTheme.colorScheme.onSurfaceVariant
    val style = TextStyle(fontSize = 10.sp, color = textColor)
    val desc = "Line chart: " + values.zip(labels).joinToString { (v, l) -> "$l ${v?.let { "$it%" } ?: "no data"}" }
    Canvas(modifier.fillMaxWidth().height(180.dp).semantics { contentDescription = desc }) {
        val left = 34.dp.toPx()
        val bottom = 22.dp.toPx()
        val top = 8.dp.toPx()
        val w = size.width - left - 8.dp.toPx()
        val h = size.height - bottom - top
        // Grid lines at 0/50/100%.
        listOf(0, 50, 100).forEach { p ->
            val y = top + h * (1 - p / 100f)
            drawLine(axisColor, Offset(left, y), Offset(left + w, y), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)))
            val t = measurer.measure("$p%", style)
            drawText(t, topLeft = Offset(left - t.size.width - 6.dp.toPx(), y - t.size.height / 2))
        }
        if (values.isEmpty()) return@Canvas
        val step = if (values.size > 1) w / (values.size - 1) else 0f
        fun pt(i: Int, v: Int) = Offset(left + if (values.size > 1) step * i else w / 2, top + h * (1 - v / 100f))

        // Area + line, broken at gaps.
        var segment = mutableListOf<Offset>()
        val segments = mutableListOf<List<Offset>>()
        values.forEachIndexed { i, v ->
            if (v == null) {
                if (segment.isNotEmpty()) segments += segment; segment = mutableListOf()
            } else segment += pt(i, v)
        }
        if (segment.isNotEmpty()) segments += segment
        segments.forEach { seg ->
            if (seg.size > 1) {
                val area = Path().apply {
                    moveTo(seg.first().x, top + h)
                    seg.forEach { lineTo(it.x, it.y) }
                    lineTo(seg.last().x, top + h)
                    close()
                }
                drawPath(area, Brush.verticalGradient(listOf(color.copy(alpha = 0.25f), Color.Transparent), top, top + h))
                val line = Path().apply {
                    moveTo(seg.first().x, seg.first().y)
                    seg.drop(1).forEach { lineTo(it.x, it.y) }
                }
                drawPath(line, color, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
            }
            seg.forEach { drawCircle(color, 4.dp.toPx(), it); drawCircle(Color.White, 2.dp.toPx(), it) }
        }
        labels.forEachIndexed { i, l ->
            if (i % labelEvery != 0 && i != labels.lastIndex) return@forEachIndexed
            val t = measurer.measure(l, style)
            val x = left + if (values.size > 1) step * i else w / 2
            drawText(t, topLeft = Offset((x - t.size.width / 2).coerceIn(0f, size.width - t.size.width), top + h + 6.dp.toPx()))
        }
    }
}

/** Stacked/grouped bar chart of completed vs missed counts. */
@Composable
fun CompletedMissedBarChart(
    completed: List<Int>,
    missed: List<Int>,
    labels: List<String>,
    modifier: Modifier = Modifier,
    labelEvery: Int = 1
) {
    val status = LocalStatusColors.current
    val measurer = rememberTextMeasurer()
    val axisColor = MaterialTheme.colorScheme.outlineVariant
    val style = TextStyle(fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    val max = (completed.zip(missed).maxOfOrNull { (a, b) -> maxOf(a, b) } ?: 0).coerceAtLeast(1)
    val desc = "Bar chart: " + labels.indices.joinToString { "${labels[it]} ${completed[it]} completed ${missed[it]} missed" }
    Column(modifier) {
        Canvas(Modifier.fillMaxWidth().height(170.dp).semantics { contentDescription = desc }) {
            val left = 26.dp.toPx()
            val bottom = 22.dp.toPx()
            val top = 8.dp.toPx()
            val w = size.width - left
            val h = size.height - bottom - top
            listOf(0, max).distinct().forEach { v ->
                val y = top + h * (1 - v / max.toFloat())
                drawLine(axisColor, Offset(left, y), Offset(size.width, y), 1.dp.toPx())
                val t = measurer.measure("$v", style)
                drawText(t, topLeft = Offset(left - t.size.width - 6.dp.toPx(), y - t.size.height / 2))
            }
            val n = labels.size.coerceAtLeast(1)
            val slot = w / n
            val barW = (slot * 0.32f).coerceAtMost(18.dp.toPx())
            for (i in 0 until labels.size) {
                val cx = left + slot * i + slot / 2
                val ch = h * completed[i] / max
                val mh = h * missed[i] / max
                if (ch > 0) drawRoundRect(status.completed, Offset(cx - barW - 1.dp.toPx(), top + h - ch), Size(barW, ch), CornerRadius(4.dp.toPx()))
                if (mh > 0) drawRoundRect(status.missed, Offset(cx + 1.dp.toPx(), top + h - mh), Size(barW, mh), CornerRadius(4.dp.toPx()))
                if (i % labelEvery == 0 || i == labels.lastIndex) {
                    val t = measurer.measure(labels[i], style)
                    drawText(t, topLeft = Offset(cx - t.size.width / 2, top + h + 6.dp.toPx()))
                }
            }
        }
        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Legend("Completed", status.completed)
            Legend("Missed", status.missed)
        }
    }
}

@Composable
fun Legend(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun heatColor(score: Int?): Color {
    val heat = LocalStatusColors.current.heat
    return when {
        score == null -> heat[0]
        score >= 90 -> heat[4]
        score >= 65 -> heat[3]
        score >= 35 -> heat[2]
        else -> heat[1]
    }
}

/** Month calendar heatmap. [cellColor] decides each day's color; null shows an empty/future cell. */
@Composable
fun MonthCalendar(
    month: YearMonth,
    today: LocalDate,
    modifier: Modifier = Modifier,
    cellColor: @Composable (LocalDate) -> Color?,
    cellLabel: (LocalDate) -> String = { "" },
    onDayClick: ((LocalDate) -> Unit)? = null,
    firstDay: DayOfWeek = DayOfWeek.MONDAY
) {
    val first = month.atDay(1)
    val start = first.with(TemporalAdjusters.previousOrSame(firstDay))
    val lead = java.time.temporal.ChronoUnit.DAYS.between(start, first).toInt()
    val weeks = (month.lengthOfMonth() + lead + 6) / 7
    // Cap the width so cells stay compact on tablets and in landscape.
    Column(modifier.widthIn(max = 460.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth()) {
            (0..6).map { firstDay.plus(it.toLong()) }.forEach {
                Text(it.narrow(), Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        for (w in 0 until weeks) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (d in 0 until 7) {
                    val date = start.plusDays((w * 7 + d).toLong())
                    val inMonth = YearMonth.from(date) == month
                    Box(Modifier.weight(1f).aspectRatio(1f), contentAlignment = Alignment.Center) {
                        if (inMonth) {
                            val c = cellColor(date)
                            val bg = c ?: MaterialTheme.colorScheme.surfaceContainer
                            val clickable = onDayClick != null && !date.isAfter(today)
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(bg)
                                    .then(if (clickable) Modifier.clickableNoRipple { onDayClick?.invoke(date) } else Modifier)
                                    .semantics { contentDescription = "${date} ${cellLabel(date)}" },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    "${date.dayOfMonth}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (c != null && c != LocalStatusColors.current.heat[0]) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = if (date == today) 12.sp else 11.sp
                                )
                            }
                            if (date == today) Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(8.dp)).background(Color.Transparent).then(Modifier.borderToday()))
                        }
                    }
                }
            }
        }
    }
}

/** GitHub-style year heatmap: columns are weeks, rows are Monday..Sunday. */
@Composable
fun YearHeatmap(year: Int, today: LocalDate, modifier: Modifier = Modifier, scoreFor: (LocalDate) -> Int?) {
    val start = LocalDate.of(year, 1, 1).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val end = LocalDate.of(year, 12, 31)
    val weeks = ((java.time.temporal.ChronoUnit.DAYS.between(start, end) / 7) + 1).toInt()
    val empty = MaterialTheme.colorScheme.surfaceContainer
    val heat = LocalStatusColors.current.heat
    val measurer = rememberTextMeasurer()
    val style = TextStyle(fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Box(modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
        val cell = 12.dp
        val gap = 3.dp
        Canvas(Modifier.width((cell + gap) * weeks + 4.dp).height((cell + gap) * 7 + 16.dp).semantics { contentDescription = "Year $year consistency heatmap" }) {
            val c = cell.toPx(); val g = gap.toPx()
            var lastMonth = -1
            for (w in 0 until weeks) {
                for (d in 0 until 7) {
                    val date = start.plusDays((w * 7 + d).toLong())
                    if (date.year != year) continue
                    if (d == 0 || date.dayOfMonth == 1) {
                        if (date.monthValue != lastMonth && date.dayOfMonth <= 7) {
                            lastMonth = date.monthValue
                            drawText(measurer.measure(date.month.short(), style), topLeft = Offset(w * (c + g), 0f))
                        }
                    }
                    val score = if (date.isAfter(today)) null else scoreFor(date)
                    val color = when {
                        date.isAfter(today) -> empty.copy(alpha = 0.5f)
                        score == null -> empty
                        score >= 90 -> heat[4]
                        score >= 65 -> heat[3]
                        score >= 35 -> heat[2]
                        else -> heat[1]
                    }
                    drawRoundRect(color, Offset(w * (c + g), 14.dp.toPx() + d * (c + g)), Size(c, c), CornerRadius(3.dp.toPx()))
                }
            }
        }
    }
}

@Composable
fun HeatLegend() {
    val heat = LocalStatusColors.current.heat
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Less", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        heat.forEach { Box(Modifier.size(10.dp).clip(RoundedCornerShape(2.dp)).background(it)) }
        Text("More", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Single-series bar chart with an automatic scale (study minutes, workouts per week, ...). */
@Composable
fun SimpleBarChart(
    values: List<Double>,
    labels: List<String>,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    format: (Double) -> String = { it.toInt().toString() },
    height: androidx.compose.ui.unit.Dp = 150.dp,
    labelEvery: Int = 1,
    showValues: Boolean = true
) {
    val measurer = rememberTextMeasurer()
    val axisColor = MaterialTheme.colorScheme.outlineVariant
    val style = TextStyle(fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    val max = (values.maxOrNull() ?: 0.0).coerceAtLeast(1.0)
    val desc = "Bar chart: " + labels.indices.joinToString { "${labels[it]} ${format(values.getOrElse(it) { 0.0 })}" }
    Canvas(modifier.fillMaxWidth().height(height).semantics { contentDescription = desc }) {
        val bottom = 22.dp.toPx()
        val top = 16.dp.toPx()
        val h = size.height - bottom - top
        drawLine(axisColor, Offset(0f, top + h), Offset(size.width, top + h), 1.dp.toPx())
        val n = labels.size.coerceAtLeast(1)
        val slot = size.width / n
        val barW = (slot * 0.55f).coerceAtMost(28.dp.toPx())
        for (i in labels.indices) {
            val v = values.getOrElse(i) { 0.0 }
            val cx = slot * i + slot / 2
            val bh = (h * (v / max)).toFloat()
            if (bh > 0) drawRoundRect(color, Offset(cx - barW / 2, top + h - bh), Size(barW, bh), CornerRadius(5.dp.toPx()))
            if (v > 0 && showValues) {
                val t = measurer.measure(format(v), style)
                drawText(t, topLeft = Offset((cx - t.size.width / 2).coerceIn(0f, size.width - t.size.width), top + h - bh - t.size.height - 2.dp.toPx()))
            }
            if (i % labelEvery.coerceAtLeast(1) == 0 || i == labels.lastIndex) {
                val l = measurer.measure(labels[i], style)
                drawText(l, topLeft = Offset((cx - l.size.width / 2).coerceIn(0f, size.width - l.size.width), top + h + 6.dp.toPx()))
            }
        }
    }
}

/** Line chart of raw values with an automatic min/max scale (body weight, best lift, savings...). */
@Composable
fun ValueLineChart(
    values: List<Double>,
    labels: List<String>,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    target: Double? = null,
    format: (Double) -> String = { com.lifetrack.app.domain.TrackerStats.format(it) }
) {
    val measurer = rememberTextMeasurer()
    val axisColor = MaterialTheme.colorScheme.outlineVariant
    val targetColor = MaterialTheme.colorScheme.tertiary
    val style = TextStyle(fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    val all = values + listOfNotNull(target)
    var lo = all.minOrNull() ?: 0.0
    var hi = all.maxOrNull() ?: 1.0
    if (hi - lo < 1e-6) { lo -= 1; hi += 1 }
    val pad = (hi - lo) * 0.1
    lo -= pad; hi += pad
    val desc = "Line chart: " + values.zip(labels).joinToString { (v, l) -> "$l ${format(v)}" }
    Canvas(modifier.fillMaxWidth().height(170.dp).semantics { contentDescription = desc }) {
        val left = 40.dp.toPx()
        val bottom = 22.dp.toPx()
        val top = 8.dp.toPx()
        val w = size.width - left - 8.dp.toPx()
        val h = size.height - bottom - top
        fun y(v: Double) = (top + h * (1 - (v - lo) / (hi - lo))).toFloat()
        listOf(lo + pad, hi - pad).forEach { v ->
            drawLine(axisColor, Offset(left, y(v)), Offset(size.width, y(v)), 1.dp.toPx())
            val t = measurer.measure(format(v), style)
            drawText(t, topLeft = Offset(left - t.size.width - 6.dp.toPx(), y(v) - t.size.height / 2))
        }
        target?.let {
            drawLine(targetColor, Offset(left, y(it)), Offset(size.width, y(it)), 1.5.dp.toPx(), pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(12f, 8f)))
        }
        if (values.isEmpty()) return@Canvas
        val step = if (values.size > 1) w / (values.size - 1) else 0f
        fun x(i: Int) = left + if (values.size > 1) step * i else w / 2
        val path = androidx.compose.ui.graphics.Path()
        values.forEachIndexed { i, v -> if (i == 0) path.moveTo(x(i), y(v)) else path.lineTo(x(i), y(v)) }
        drawPath(path, color, style = androidx.compose.ui.graphics.drawscope.Stroke(3.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round))
        values.forEachIndexed { i, v -> drawCircle(color, 4.dp.toPx(), Offset(x(i), y(v))) }
        val every = ((labels.size + 5) / 6).coerceAtLeast(1)
        labels.forEachIndexed { i, l ->
            if (i % every == 0 || i == labels.lastIndex) {
                val t = measurer.measure(l, style)
                drawText(t, topLeft = Offset((x(i) - t.size.width / 2).coerceIn(0f, size.width - t.size.width), top + h + 6.dp.toPx()))
            }
        }
    }
}

/** Donut chart with a legend (subject distribution, difficulty split). Slices with 0 are left out. */
@Composable
fun DonutChart(
    slices: List<Triple<String, Double, Color>>,
    modifier: Modifier = Modifier,
    centerText: String = "",
    format: (Double) -> String = { it.toInt().toString() }
) {
    val data = slices.filter { it.second > 0 }
    val total = data.sumOf { it.second }
    val track = MaterialTheme.colorScheme.surfaceContainer
    val desc = "Donut chart: " + data.joinToString { "${it.first} ${format(it.second)}" }
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(132.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(132.dp).semantics { contentDescription = desc }) {
                val stroke = 22.dp.toPx()
                val inset = stroke / 2
                val arcSize = Size(size.width - stroke, size.height - stroke)
                if (total <= 0) {
                    drawArc(track, 0f, 360f, false, Offset(inset, inset), arcSize, style = androidx.compose.ui.graphics.drawscope.Stroke(stroke))
                } else {
                    var start = -90f
                    data.forEach { (_, v, c) ->
                        val sweep = (v / total * 360f).toFloat()
                        drawArc(c, start, (sweep - 1.5f).coerceAtLeast(0.5f), false, Offset(inset, inset), arcSize, style = androidx.compose.ui.graphics.drawscope.Stroke(stroke))
                        start += sweep
                    }
                }
            }
            if (centerText.isNotEmpty()) Text(centerText, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (data.isEmpty()) Text("No data yet", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            data.forEach { (label, v, c) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(c))
                    Spacer(Modifier.width(8.dp))
                    Text(label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f), maxLines = 1)
                    Text("${format(v)} · ${(v / total * 100).roundToIntSafe()}%", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

private fun Double.roundToIntSafe(): Int = if (isNaN()) 0 else kotlin.math.round(this).toInt()

/** Year heatmap of minutes per day (study time): darker = more minutes, relative to [fullAt]. */
@Composable
fun MinutesHeatmap(year: Int, today: LocalDate, minutesFor: (LocalDate) -> Int, fullAt: Int = 240) {
    YearHeatmap(year, today) { d -> minutesFor(d).takeIf { it > 0 }?.let { (it * 100 / fullAt.coerceAtLeast(1)).coerceIn(1, 100) } }
}
