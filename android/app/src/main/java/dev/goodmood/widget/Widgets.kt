package dev.goodmood.widget

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.Action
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
import dev.goodmood.QuickMoodActivity
import dev.goodmood.R
import dev.goodmood.data.Dates
import dev.goodmood.data.Details
import dev.goodmood.ui.MOODS
import dev.goodmood.ui.blendMoods
import dev.goodmood.ui.moodOf
import dev.goodmood.work.SyncWorker
import java.time.LocalDate
import java.time.YearMonth

// ---------- Общий стиль ----------

private val Bg = ColorProvider(day = Color(0xFFFBF7F2), night = Color(0xFF1C1A22))
private val Fg = ColorProvider(day = Color(0xFF2A2630), night = Color(0xFFF1EDF4))
private val MutedC = ColorProvider(day = Color(0xFF8A8290), night = Color(0xFFA49CAD))
private val EmptyDay = Color(0xFFE4DDD5)
private val DarkText = FixedColor(Color(0xFF2A2630))

private fun text(size: Int = 14, bold: Boolean = false, color: androidx.glance.unit.ColorProvider = Fg, center: Boolean = false) =
    TextStyle(color = color, fontSize = size.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
        textAlign = if (center) TextAlign.Center else TextAlign.Start)

private fun openApp(tab: String? = null, partnerHistory: Boolean = false) = actionStartActivity<MainActivity>(
    actionParametersOf(
        *listOfNotNull(
            tab?.let { ActionParameters.Key<String>(MainActivity.EXTRA_TAB) to it },
            if (partnerHistory) ActionParameters.Key<Boolean>(MainActivity.EXTRA_PARTNER_HISTORY) to true else null,
        ).toTypedArray(),
    ),
)

/** Маленькое окно выбора настроения поверх домашнего экрана */
private fun openQuick(): Action = actionStartActivity<QuickMoodActivity>()

/** Если данные виджета старше 10 минут — тихо подтянуть свежие (в т.ч. новые записи партнёра) */
private fun ensureFresh(ctx: Context, snap: WidgetSnapshot?) {
    if (snap == null || System.currentTimeMillis() - snap.savedAt > 10 * 60_000) SyncWorker.runOnce(ctx)
}

private fun ready(snap: WidgetSnapshot?) = snap != null && snap.signedIn && snap.paired

@Composable
private fun Shell(onClick: Action? = null, padding: Dp = 12.dp, content: @Composable () -> Unit) {
    Box(
        GlanceModifier.fillMaxSize().background(Bg).cornerRadius(22.dp).padding(padding)
            .let { if (onClick != null) it.clickable(onClick) else it },
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
private fun Circle(color: Color, size: Dp) {
    Image(
        ImageProvider(R.drawable.widget_circle), contentDescription = null,
        colorFilter = ColorFilter.tint(FixedColor(color)),
        modifier = GlanceModifier.size(size),
    )
}

@Composable
private fun NeedsApp(snap: WidgetSnapshot?) {
    Shell(openApp(), padding = 6.dp) {
        Column(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically, horizontalAlignment = Alignment.CenterHorizontally) {
            Text("🌤️", style = text(18, center = true))
            Text(if (snap == null || !snap.signedIn) "Открой GoodMood и войди" else "Соедините дневники в приложении",
                style = text(11, color = MutedC, center = true))
        }
    }
}

/** Отступ по размеру виджета: у маленьких — меньше */
private fun padFor(w: Dp, h: Dp) = if (min(w, h) < 90.dp) 6.dp else 12.dp

// ---------- 1. Быстрая запись: пять цветов, нажал — записано ----------

class QuickMoodWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snap = WidgetData.load(context)
        ensureFresh(context, snap)
        provideContent {
            if (!ready(snap)) { NeedsApp(snap); return@provideContent }
            snap!!
            val size = LocalSize.current
            val pad = padFor(size.width, size.height)
            val w = size.width - pad * 2
            val h = size.height - pad * 2
            val header = h >= 88.dp                 // место для «Как ты сейчас?»
            val labels = h >= 120.dp && w >= 260.dp // место для подписей под кружками
            val circle = min(w / 5 - 6.dp, h - (if (header) 26.dp else 0.dp) - (if (labels) 16.dp else 0.dp)).coerceIn(16.dp, 96.dp)
            val mine = snap.moods(snap.meId, Dates.today())

            Shell(padding = pad) {
                Column(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                    if (header) {
                        Text(
                            if (mine.isEmpty()) "Как ты сейчас?" else "Сегодня: ${mine.size} ${plural(mine.size)}",
                            style = text(13, bold = true), maxLines = 1,
                            modifier = GlanceModifier.fillMaxWidth().padding(bottom = 6.dp),
                        )
                    }
                    Row(GlanceModifier.fillMaxWidth().defaultWeight(), verticalAlignment = Alignment.CenterVertically) {
                        MOODS.forEach { m ->
                            Column(
                                GlanceModifier.defaultWeight().fillMaxHeight().clickable(
                                    actionRunCallback<LogMoodAction>(actionParametersOf(LogMoodAction.MOOD to m.v)),
                                ),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Circle(m.color, circle)
                                if (labels) Text(m.label, style = text(10, color = MutedC, center = true), maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun plural(n: Int) = when {
        n % 10 == 1 && n % 100 != 11 -> "запись"
        n % 10 in 2..4 && n % 100 !in 12..14 -> "записи"
        else -> "записей"
    }
}

/** Нажатие на цвет: сразу сохраняем запись, не открывая приложение */
class LogMoodAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val mood = parameters[MOOD] ?: return
        val app = context.applicationContext as GoodMoodApp
        val main = Handler(Looper.getMainLooper())
        if (app.supabase.session == null) return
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

// ---------- 2. Мы сегодня: мой кружок + кружок партнёра ----------
// Цвет кружка — смесь всех настроений человека за сегодня.
// Свой кружок → быстро добавить настроение. Кружок партнёра → его история.

class TodayWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snap = WidgetData.load(context)
        ensureFresh(context, snap)
        provideContent {
            if (!ready(snap)) { NeedsApp(snap); return@provideContent }
            snap!!
            val today = Dates.today()
            val hasPartner = snap.partnerId != null
            val size = LocalSize.current
            val pad = padFor(size.width, size.height)
            val w = size.width - pad * 2
            val h = size.height - pad * 2
            val vertical = hasPartner && h > w * 1.3f            // вытянут вверх — кружки друг под другом
            val slotW = if (vertical || !hasPartner) w else w / 2
            val slotH = if (vertical) h / 2 else h
            val labels = slotH >= 100.dp && slotW >= 76.dp        // хватает места на подписи
            val circle = min(slotW - 8.dp, slotH - (if (labels) 36.dp else 4.dp)).coerceIn(20.dp, 200.dp)

            @Composable
            fun mePerson(m: GlanceModifier) = Person(if (labels) "Я" else null, snap.moods(snap.meId, today), circle,
                openQuick(), "нажми, чтобы отметить", m)

            @Composable
            fun partnerPerson(m: GlanceModifier) = Person(if (labels) snap.partnerName ?: "Партнёр" else null,
                snap.moods(snap.partnerId, today), circle, openApp(partnerHistory = true), "ещё нет записей", m)

            Shell(padding = pad) {
                when {
                    !hasPartner -> mePerson(GlanceModifier.fillMaxSize())
                    vertical -> Column(GlanceModifier.fillMaxSize()) {
                        mePerson(GlanceModifier.fillMaxWidth().defaultWeight())
                        partnerPerson(GlanceModifier.fillMaxWidth().defaultWeight())
                    }
                    else -> Row(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                        mePerson(GlanceModifier.defaultWeight().fillMaxHeight())
                        partnerPerson(GlanceModifier.defaultWeight().fillMaxHeight())
                    }
                }
            }
        }
    }

    @Composable
    private fun Person(label: String?, moods: List<Int>, size: Dp, onClick: Action, emptyHint: String, modifier: GlanceModifier) {
        Column(modifier.clickable(onClick), horizontalAlignment = Alignment.CenterHorizontally, verticalAlignment = Alignment.CenterVertically) {
            Box(contentAlignment = Alignment.Center) {
                Circle(blendMoods(moods) ?: EmptyDay, size)
                if (moods.isEmpty() && size >= 36.dp) {
                    Text("+", style = TextStyle(fontSize = (size.value * 0.4f).sp, color = MutedC, textAlign = TextAlign.Center))
                }
            }
            if (label != null) {
                Text(label, style = text(12, bold = true, center = true), maxLines = 1)
                Text(
                    when {
                        moods.isEmpty() -> emptyHint
                        moods.size == 1 -> moodOf(moods[0].toDouble()).label.lowercase()
                        else -> "смесь из ${moods.size}"
                    },
                    style = text(10, color = MutedC, center = true), maxLines = 1,
                )
            }
        }
    }
}

// ---------- 3. Месяц ----------

class MonthWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snap = WidgetData.load(context)
        ensureFresh(context, snap)
        provideContent {
            if (!ready(snap)) { NeedsApp(snap); return@provideContent }
            snap!!
            val month = YearMonth.now()
            val today = LocalDate.now()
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
                                        val a = blendMoods(snap.moods(snap.meId, s))
                                        val b = snap.partnerId?.let { blendMoods(snap.moods(it, s)) }
                                        // Левая половина — я, правая — партнёр
                                        Row(GlanceModifier.fillMaxSize().cornerRadius(6.dp)) {
                                            Box(GlanceModifier.defaultWeight().fillMaxHeight().background(a ?: EmptyDay)) {}
                                            if (snap.partnerId != null) Box(GlanceModifier.defaultWeight().fillMaxHeight().background(b ?: EmptyDay)) {}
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
        ensureFresh(context, snap)
        provideContent {
            if (!ready(snap)) { NeedsApp(snap); return@provideContent }
            snap!!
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
