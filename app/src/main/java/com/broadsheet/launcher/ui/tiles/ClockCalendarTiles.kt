package com.broadsheet.launcher.ui.tiles

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.broadsheet.launcher.data.UpcomingEvent
import com.broadsheet.launcher.data.WeekStart
import com.broadsheet.launcher.ui.FitText
import com.broadsheet.launcher.ui.Fonts
import com.broadsheet.launcher.ui.LocalPalette
import com.broadsheet.launcher.ui.NBSP
import com.broadsheet.launcher.ui.tap
import com.broadsheet.launcher.ui.tightStyle
import com.broadsheet.launcher.ui.vertical
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle as JTextStyle
import java.util.Locale

/** "9:41 PM" with AM/PM joined by a no-break space so it can never drop to a new line. */
fun formatTime(ms: Long, use24h: Boolean): Pair<String, String?> {
    val t = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalTime()
    return if (use24h) t.format(DateTimeFormatter.ofPattern("HH:mm")) to null
    else t.format(DateTimeFormatter.ofPattern("h:mm")) to t.format(DateTimeFormatter.ofPattern("a", Locale.US)).uppercase()
}

fun timeString(ms: Long, use24h: Boolean): String {
    val (t, ampm) = formatTime(ms, use24h)
    return if (ampm == null) t else "$t$NBSP$ampm"
}

@Composable
fun ClockTile(onClick: () -> Unit, onLongClick: () -> Unit) {
    val p = LocalPalette.current
    val s = LocalSettings.current
    val now by rememberNow()
    val date = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate()
    val (time, ampm) = formatTime(now, s.use24h)
    val timeText = buildAnnotatedString {
        append(time)
        if (ampm != null) {
            // The no-break space sits inside the small span: tight, and it can never wrap.
            withStyle(SpanStyle(fontSize = 0.32.em, fontWeight = FontWeight.SemiBold, baselineShift = BaselineShift(0.42f))) { append(NBSP); append(ampm) }
        }
    }
    TileFrame(onClick = onClick, onLongClick = onLongClick, padding = 12.dp) {
        Row(Modifier.fillMaxSize()) {
            Column(Modifier.weight(1f).fillMaxHeight()) {
                FitText(timeText, tightStyle(Fonts.condensed, FontWeight.Bold, p.ink), Modifier.weight(0.72f).fillMaxWidth())
                Spacer(Modifier.height(4.dp))
                FitText(
                    date.format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.getDefault())),
                    tightStyle(Fonts.serif, FontWeight.Normal, p.ink, FontStyle.Italic),
                    Modifier.weight(0.2f).fillMaxWidth(),
                    maxSize = 30.sp,
                )
            }
            Spacer(Modifier.width(10.dp))
            Box(Modifier.width(1.5.dp).fillMaxHeight().background(p.ink))
            Spacer(Modifier.width(8.dp))
            // MONDAY, running down the side.
            FitText(
                date.dayOfWeek.getDisplayName(JTextStyle.FULL, Locale.getDefault()).uppercase(),
                tightStyle(Fonts.condensed, FontWeight.Bold, p.accent, letterSpacing = 0.08.em),
                Modifier.fillMaxHeight().vertical(),
                align = Alignment.Center,
            )
        }
    }
}

@Composable
fun CalendarTile(
    nextUp: UpcomingEvent?,
    onOpenCalendar: () -> Unit,
    onOpenEvent: (UpcomingEvent) -> Unit,
    onDismissEvent: (UpcomingEvent) -> Unit,
    onLongClick: () -> Unit,
) {
    if (nextUp != null) NextUp(nextUp, onOpenEvent, onDismissEvent, onLongClick)
    else MonthGrid(onOpenCalendar, onLongClick)
}

@Composable
private fun MonthGrid(onClick: () -> Unit, onLongClick: () -> Unit) {
    val p = LocalPalette.current
    val s = LocalSettings.current
    val now by rememberNow()
    val today = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate()
    val weeks = remember(today, s.weekStart) { monthWeeks(today, s.weekStart) }
    val firstDow = DayOfWeek.of(s.weekStart.isoDay)
    TileFrame(onClick = onClick, onLongClick = onLongClick, padding = 8.dp) {
        Column(Modifier.fillMaxSize()) {
            FitText(
                today.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault())).uppercase(),
                tightStyle(Fonts.condensed, FontWeight.Bold, p.ink, letterSpacing = 0.05.em),
                Modifier.fillMaxWidth().weight(1.2f),
                align = Alignment.CenterStart,
            )
            Row(Modifier.fillMaxWidth().weight(0.8f)) {
                for (i in 0 until 7) {
                    val d = firstDow.plus(i.toLong())
                    FitText(d.getDisplayName(JTextStyle.NARROW, Locale.getDefault()),
                        tightStyle(Fonts.condensed, FontWeight.Medium, p.inkSoft),
                        Modifier.weight(1f).fillMaxHeight().padding(1.dp), align = Alignment.Center)
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(p.ink))
            for (week in weeks) {
                Row(Modifier.fillMaxWidth().weight(1f)) {
                    for (day in week) {
                        val isToday = day == today
                        val inMonth = day?.month == today.month
                        Box(Modifier.weight(1f).fillMaxHeight().padding(1.dp), contentAlignment = Alignment.Center) {
                            if (day != null && inMonth) {
                                FitText(
                                    day.dayOfMonth.toString(),
                                    tightStyle(Fonts.condensed, if (isToday) FontWeight.Bold else FontWeight.Normal,
                                        if (isToday) p.accent else p.ink).let {
                                        if (isToday) it.copy(textDecoration = TextDecoration.Underline) else it
                                    },
                                    Modifier.fillMaxSize(),
                                    align = Alignment.Center,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Weeks (rows of 7 dates, null = blank) for the month of [today], starting on [start]. */
fun monthWeeks(today: LocalDate, start: WeekStart): List<List<LocalDate?>> {
    val first = today.withDayOfMonth(1)
    val lead = Math.floorMod(first.dayOfWeek.value - start.isoDay, 7)
    val days = today.lengthOfMonth()
    val cells = (0 until lead).map { null } + (1..days).map { first.withDayOfMonth(it) }
    return cells.chunked(7).map { row -> row + List(7 - row.size) { null } }
}

/** Takeover shown when an event is under way or starts within the hour. */
@Composable
private fun NextUp(e: UpcomingEvent, onOpen: (UpcomingEvent) -> Unit, onDismiss: (UpcomingEvent) -> Unit, onLongClick: () -> Unit) {
    val p = LocalPalette.current
    val s = LocalSettings.current
    val now by rememberNow(30_000L)
    val mins = ((e.begin - now) / 60_000L).toInt()
    val soon = when {
        e.begin <= now -> "NOW"
        mins < 1 -> "IN${NBSP}<1${NBSP}MIN"
        else -> "IN$NBSP$mins${NBSP}MIN"
    }
    TileFrame(onClick = { onOpen(e) }, onLongClick = onLongClick, padding = 10.dp) {
        Column(Modifier.fillMaxSize()) {
            BasicText("NEXT UP", style = tightStyle(Fonts.condensed, FontWeight.SemiBold, p.accent, letterSpacing = 0.12.em)
                .copy(fontSize = 12.sp))
            Spacer(Modifier.height(4.dp))
            FitParagraph(e.title, tightStyle(Fonts.serif, FontWeight.SemiBold, p.ink), Modifier.fillMaxWidth().weight(1.3f), maxSp = 40f, maxLines = 3)
            Box(Modifier.fillMaxWidth().height(1.dp).background(p.ink))
            Row(Modifier.fillMaxWidth().weight(0.7f), verticalAlignment = Alignment.CenterVertically) {
                FitText(timeString(e.begin, s.use24h), tightStyle(Fonts.condensed, FontWeight.Bold, p.ink), Modifier.weight(1f).fillMaxHeight().padding(vertical = 4.dp))
                Spacer(Modifier.width(8.dp))
                FitText(soon, tightStyle(Fonts.condensed, FontWeight.Bold, p.accent), Modifier.weight(1f).fillMaxHeight().padding(vertical = 4.dp), align = Alignment.CenterEnd)
            }
        }
        // × — hides the takeover for this one occurrence only.
        Box(
            Modifier.align(Alignment.TopEnd).size(32.dp).tap { onDismiss(e) },
            contentAlignment = Alignment.TopEnd,
        ) {
            BasicText("×", style = tightStyle(Fonts.condensed, FontWeight.Bold, p.ink)
                .copy(fontSize = 22.sp))
        }
    }
}

