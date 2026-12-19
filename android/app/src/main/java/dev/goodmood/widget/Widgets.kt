package dev.goodmood.widget

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider as FixedColor
import dev.goodmood.GoodMoodApp
import dev.goodmood.MainActivity
import dev.goodmood.R
import dev.goodmood.data.Dates
import dev.goodmood.data.Details
import dev.goodmood.ui.MOODS
import dev.goodmood.ui.moodColor
import dev.goodmood.ui.moodOf
import dev.goodmood.ui.parseHex
import java.time.LocalDate
import java.time.YearMonth

// ---------- Общий стиль ----------

private val Bg = ColorProvider(day = Color(0xFFFBF7F2), night = Color(0xFF1C1A22))
private val Fg = ColorProvider(day = Color(0xFF2A2630), night = Color(0xFFF1EDF4))
private val MutedC = ColorProvider(day = Color(0xFF8A8290), night = Color(0xFFA49CAD))
private val EmptyC = Color(0xFFE4DDD5)
private val DarkText = FixedColor(Color(0xFF2A2630))

private fun text(size: Int = 14, bold: Boolean = false, color: androidx.glance.unit.ColorProvider = Fg, center: Boolean = false) =
    TextStyle(color = color, fontSize = size.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
        textAlign = if (center) TextAlign.Center else TextAlign.Start)

private fun openApp(tab: String? = null, mood: Int? = null) = actionStartActivity<MainActivity>(
    actionParametersOf(
        *listOfNotNull(
            tab?.let { ActionParameters.Key<String>(MainActivity.EXTRA_TAB) to it },
            mood?.let { ActionParameters.Key<Int>(MainActivity.EXTRA_MOOD) to it },
        ).toTypedArray(),
    ),
)

@Composable
private fun Shell(onClick: androidx.glance.action.Action? = null, content: @Composable () -> Unit) {
    Box(
        GlanceModifier.fillMaxSize().background(Bg).cornerRadius(22.dp).padding(12.dp)
            .let { if (onClick != null) it.clickable(onClick) else it },
    ) { content() }
}

@Composable
private fun Circle(color: Color, size: Int, modifier: GlanceModifier = GlanceModifier) {
    Image(
        ImageProvider(R.drawable.widget_circle), contentDescription = null,
        colorFilter = ColorFilter.tint(FixedColor(color)),
        modifier = modifier.size(size.dp),
    )
}

@Composable
private fun NeedsApp(snap: WidgetSnapshot?) {
    Shell(openApp()) {
        Column(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, horizontalAlignment = Alignment.CenterHorizontally) {
            Text("🌤️ GoodMood", style = text(15, bold = true))
            Text(if (snap == null || !snap.signedIn) "Открой приложение и войди" else "Соедините дневники в приложении",
                style = text(12, color = MutedC, center = true))
        }
    }
}

private fun latest(snap: WidgetSnapshot, uid: String?, day: String) =
    snap.entries.filter { it.userId == uid && it.day == day }.maxByOrNull { it.createdAt }

// ---------- 1. Быстрая запись ----------

class QuickMoodWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snap = WidgetData.load(context)
        provideContent {
            if (snap == null || !snap.signedIn || !snap.paired) { NeedsApp(snap); return@provideContent }
            val mine = latest(snap, snap.meId, Dates.today())
            val narrow = LocalSize.current.width < 220.dp
            Shell {
                Column(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                    Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (mine == null) "Как ты сейчас?" else "Сейчас: ${moodOf(mine.mood.toDouble()).label.lowercase()} · ${Dates.time(mine.createdAt)}",
                            style = text(13, bold = true), modifier = GlanceModifier.defaultWeight(), maxLines = 1)
                        Text("✎", style = text(16, color = MutedC), modifier = GlanceModifier.padding(horizontal = 6.dp).clickable(openApp()))
                    }
                    Spacer(GlanceModifier.height(8.dp))
                    Row(GlanceModifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        MOODS.forEach { m ->
                            Column(
                                GlanceModifier.defaultWeight().clickable(
                                    actionRunCallback<LogMoodAction>(actionParametersOf(LogMoodAction.MOOD to m.v)),
                                ),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Circle(m.color, if (narrow) 30 else 38)
                                if (!narrow) Text(m.label, style = text(10, color = MutedC, center = true), maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Нажатие на кружок: сразу сохраняем запись, не открывая приложение */
class LogMoodAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val mood = parameters[MOOD] ?: return
        val app = context.applicationContext as GoodMoodApp
        val snap = WidgetData.load(context)
        val main = Handler(Looper.getMainLooper())
        if (app.supabase.session == null || snap == null) return
        try {
            val c = app.repo.loadCouple() // заодно загружает ключи шифрования
            app.repo.saveEntry(null, Dates.today(), mood, c.me.defaultVisibility, Details(), c.me.shareLowAlerts)
            main.post { Toast.makeText(context, "Записано: ${moodOf(mood.toDouble()).label.lowercase()} 🌿", Toast.LENGTH_SHORT).show() }
            WidgetData.refreshFromServer(context)
        } catch (e: Exception) {
            main.post { Toast.makeText(context, e.message ?: "Не удалось записать", Toast.LENGTH_SHORT).show() }
        }
    }

    companion object {
        val MOOD = ActionParameters.Key<Int>("mood")
    }
}

// ---------- 2. Мы сегодня ----------

class TodayWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snap = WidgetData.load(context)
        provideContent {
            if (snap == null || !snap.signedIn || !snap.paired) { NeedsApp(snap); return@provideContent }
            val today = Dates.today()
            Shell(openApp()) {
                Column(GlanceModifier.fillMaxSize()) {
                    Text("Сегодня", style = text(12, color = MutedC))
                    Spacer(GlanceModifier.height(6.dp))
                    Row(GlanceModifier.fillMaxWidth().defaultWeight(), verticalAlignment = Alignment.CenterVertically) {
                        Person("Я", snap.meColor, latest(snap, snap.meId, today), GlanceModifier.defaultWeight())
                        if (snap.partnerId != null) {
                            Person(snap.partnerName ?: "Партнёр", snap.partnerColor ?: "#999999", latest(snap, snap.partnerId, today), GlanceModifier.defaultWeight())
                        } else {
                            Column(GlanceModifier.defaultWeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("💌", style = text(22, center = true))
                                Text("ждём партнёра", style = text(11, color = MutedC, center = true))
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun Person(name: String, color: String, e: WEntry?, modifier: GlanceModifier) {
        Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
            Box(contentAlignment = Alignment.Center) {
                Circle(e?.let { moodColor(it.mood) } ?: EmptyC, 46)
            }
            Spacer(GlanceModifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Circle(parseHex(color), 8)
                Text(" $name", style = text(13, bold = true), maxLines = 1)
            }
            Text(e?.let { "${moodOf(it.mood.toDouble()).label.lowercase()} · ${Dates.time(it.createdAt)}" } ?: "ещё нет записи",
                style = text(11, color = MutedC, center = true), maxLines = 1)
        }
    }
}

// ---------- 3. Месяц ----------

class MonthWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snap = WidgetData.load(context)
        provideContent {
            if (snap == null || !snap.signedIn || !snap.paired) { NeedsApp(snap); return@provideContent }
            val month = YearMonth.now()
            val today = LocalDate.now()
            val byDay = snap.entries.groupBy { it.day }
            fun avg(day: String, uid: String?) = byDay[day]?.filter { it.userId == uid }?.map { it.mood }?.takeIf { it.isNotEmpty() }?.average()
            val offset = month.atDay(1).dayOfWeek.value - 1
            val cells = List(offset) { null } + (1..month.lengthOfMonth()).map { month.atDay(it) }
            Shell(openApp(tab = "Calendar")) {
                Column(GlanceModifier.fillMaxSize()) {
                    Text("${Dates.MONTHS[month.monthValue - 1]} ${month.year}", style = text(13, bold = true))
                    Spacer(GlanceModifier.height(4.dp))
                    Row(GlanceModifier.fillMaxWidth()) {
                        Dates.WEEKDAYS.forEach { Text(it, style = text(9, color = MutedC, center = true), modifier = GlanceModifier.defaultWeight()) }
                    }
                    cells.chunked(7).forEach { week ->
                        Row(GlanceModifier.fillMaxWidth().defaultWeight().padding(vertical = 1.dp)) {
                            for (i in 0 until 7) {
                                val day = week.getOrNull(i)
                                Box(GlanceModifier.defaultWeight().fillMaxHeight().padding(horizontal = 1.dp)) {
                                    if (day != null) {
                                        val s = day.toString()
                                        val a = avg(s, snap.meId)?.let(::moodColor)
                                        val b = snap.partnerId?.let { avg(s, it) }?.let(::moodColor)
                                        // Левая половина — я, правая — партнёр
                                        Row(GlanceModifier.fillMaxSize().cornerRadius(6.dp)) {
                                            Box(GlanceModifier.defaultWeight().fillMaxHeight().background(a ?: EmptyC)) {}
                                            if (snap.partnerId != null) Box(GlanceModifier.defaultWeight().fillMaxHeight().background(b ?: EmptyC)) {}
                                        }
                                        Text("${day.dayOfMonth}", style = TextStyle(fontSize = 9.sp, color = DarkText,
                                            fontWeight = if (day == today) FontWeight.Bold else FontWeight.Normal),
                                            modifier = GlanceModifier.padding(start = 3.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------- 4. Вопрос дня ----------

class QuestionWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snap = WidgetData.load(context)
        provideContent {
            if (snap == null || !snap.signedIn || !snap.paired) { NeedsApp(snap); return@provideContent }
            val today = Dates.today()
            val iAnswered = snap.answers.any { it.first == snap.meId && it.second == today }
            val theyAnswered = snap.partnerId != null && snap.answers.any { it.first == snap.partnerId && it.second == today }
            Shell(openApp(tab = "Question")) {
                Column(GlanceModifier.fillMaxSize()) {
                    Text("💬 Вопрос дня", style = text(12, color = MutedC))
                    Spacer(GlanceModifier.height(4.dp))
                    Text(Dates.question(today), style = text(15, bold = true), modifier = GlanceModifier.defaultWeight(), maxLines = 4)
                    Text(
                        when {
                            iAnswered && theyAnswered -> "Вы оба ответили — посмотри ответ"
                            iAnswered -> "Ты ответил(а) ✓"
                            else -> "Ответить →"
                        },
                        style = text(12, bold = !iAnswered, color = MutedC),
                    )
                }
            }
        }
    }
}

// ---------- Receivers ----------

class QuickMoodWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = QuickMoodWidget() }
class TodayWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = TodayWidget() }
class MonthWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = MonthWidget() }
class QuestionWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = QuestionWidget() }
