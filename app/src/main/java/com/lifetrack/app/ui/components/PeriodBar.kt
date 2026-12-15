package com.lifetrack.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import com.lifetrack.app.domain.Period
import com.lifetrack.app.domain.PeriodRange
import java.time.LocalDate
import java.time.format.DateTimeFormatter

fun PeriodRange.title(): String = when (period) {
    Period.WEEK -> "${start.format(DateTimeFormatter.ofPattern("d MMM"))} – ${end.format(DateTimeFormatter.ofPattern("d MMM yyyy"))}"
    Period.MONTH -> start.format(DateTimeFormatter.ofPattern("MMMM yyyy"))
    Period.YEAR -> start.year.toString()
}

/** Week / Month / Year switch with previous / next arrows. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PeriodBar(range: PeriodRange, today: LocalDate, onPeriod: (Period) -> Unit, onShift: (Int) -> Unit) {
    Column {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            Period.entries.forEachIndexed { i, p ->
                SegmentedButton(
                    selected = range.period == p, onClick = { onPeriod(p) },
                    shape = SegmentedButtonDefaults.itemShape(i, Period.entries.size)
                ) { Text(p.name.lowercase().replaceFirstChar { it.uppercase() }) }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            IconButton(onClick = { onShift(-1) }) { Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous") }
            Text(range.title(), style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
            IconButton(onClick = { onShift(1) }, enabled = range.end.isBefore(today)) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next")
            }
        }
    }
}
