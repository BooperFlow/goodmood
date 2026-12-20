package dev.goodmood.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.goodmood.data.Dates
import dev.goodmood.data.Entry
import dev.goodmood.data.Profile

@Composable
fun GmCard(modifier: Modifier = Modifier, color: Color? = null, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val ex = LocalExtra.current
    Surface(
        modifier = modifier.fillMaxWidth().let { if (onClick != null) it.clip(RoundedCornerShape(18.dp)).clickable(onClick = onClick) else it },
        shape = RoundedCornerShape(18.dp),
        color = color ?: MaterialTheme.colorScheme.surface,
        border = if (color == null) BorderStroke(1.dp, ex.line) else null,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
    }
}

@Composable
fun H1(text: String) = Text(text, fontSize = 26.sp, fontWeight = FontWeight.Bold)

@Composable
fun H2(text: String, modifier: Modifier = Modifier) = Text(text, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = modifier)

@Composable
fun Muted(text: String, modifier: Modifier = Modifier, size: Int = 14, center: Boolean = false) =
    Text(text, color = LocalExtra.current.muted, fontSize = size.sp, modifier = modifier,
        textAlign = if (center) TextAlign.Center else null)

@Composable
fun MoodCircle(color: Color, size: Int = 44, selected: Boolean = false) {
    Box(
        Modifier.size(size.dp)
            .let { if (selected) it.border(3.dp, color, CircleShape).padding(5.dp) else it }
            .clip(CircleShape).background(color),
    )
}

@Composable
fun PersonDot(hex: String, size: Int = 10) =
    Box(Modifier.size(size.dp).clip(CircleShape).background(parseHex(hex)))

/** Ряд из пяти настроений */
@Composable
fun MoodRow(selected: Int?, onPick: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        MOODS.forEach { m ->
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).clickable { onPick(m.v) }.padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                MoodCircle(m.color, selected = selected == m.v)
                Text(
                    m.label, fontSize = 11.sp, lineHeight = 13.sp, textAlign = TextAlign.Center, letterSpacing = 0.sp,
                    fontWeight = if (selected == m.v) FontWeight.Bold else FontWeight.Normal,
                )
            }
        }
    }
}

@Composable
fun GmChip(text: String, active: Boolean, tone: Color? = null, activeColor: Color? = null, onClick: () -> Unit) {
    val ex = LocalExtra.current
    val bg = when {
        active -> activeColor ?: MaterialTheme.colorScheme.primary
        tone != null -> tone
        else -> MaterialTheme.colorScheme.surface
    }
    Surface(
        shape = RoundedCornerShape(50),
        color = bg,
        border = if (!active && tone == null) BorderStroke(1.dp, ex.line) else null,
        modifier = Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onClick),
    ) {
        Text(text, Modifier.padding(horizontal = 12.dp, vertical = 6.dp), fontSize = 14.sp,
            color = if (active) Color.White else MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
fun Tag(text: String, bg: Color = LocalExtra.current.empty, color: Color = MaterialTheme.colorScheme.onSurface) {
    Text(text, Modifier.clip(RoundedCornerShape(8.dp)).background(bg).padding(horizontal = 8.dp, vertical = 2.dp),
        fontSize = 13.sp, color = color)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Flow(content: @Composable () -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { content() }

@Composable
fun <T> Segmented(value: T, options: List<Pair<T, String>>, onChange: (T) -> Unit) {
    val ex = LocalExtra.current
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(ex.empty).padding(3.dp)) {
        options.forEach { (k, label) ->
            val active = k == value
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                    .background(if (active) MaterialTheme.colorScheme.surface else Color.Transparent)
                    .clickable { onChange(k) }.padding(vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (active) MaterialTheme.colorScheme.onSurface else ex.muted)
            }
        }
    }
}

@Composable
fun Bar(fraction: Float, color: Color, modifier: Modifier = Modifier) {
    Box(modifier.height(10.dp).clip(RoundedCornerShape(50)).background(LocalExtra.current.empty)) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).fillMaxHeight().clip(RoundedCornerShape(50)).background(color))
    }
}

@Composable
fun EntryCard(
    entry: Entry,
    myId: String,
    me: Profile,
    partner: Profile?,
    onEdit: (Entry) -> Unit,
    onReact: (Entry, String) -> Unit,
) {
    val ex = LocalExtra.current
    val mine = entry.userId == myId
    val who = if (mine) me else partner
    val color = moodColor(entry.mood)
    val d = entry.details
    // Плитка подкрашена цветом автора: мои и партнёра различаются с первого взгляда
    val whoHex = personColors(me, partner).let { if (mine) it.first else it.second }
    val whoColor = parseHex(whoHex)
    val surface = MaterialTheme.colorScheme.surface
    Surface(shape = RoundedCornerShape(18.dp), color = androidx.compose.ui.graphics.lerp(surface, whoColor, 0.14f),
        border = BorderStroke(1.dp, androidx.compose.ui.graphics.lerp(ex.line, whoColor, 0.45f)),
        modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.height(IntrinsicSize.Min)) {
            Box(Modifier.width(6.dp).fillMaxHeight().background(color))
            Column(Modifier.padding(12.dp).weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(moodOf(entry.mood.toDouble()).label, Modifier.clip(RoundedCornerShape(50)).background(color)
                        .padding(horizontal = 10.dp, vertical = 3.dp), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Color(0xFF2A2630))
                    PersonDot(whoHex)
                    Text(if (mine) "Я" else who?.displayName ?: "Партнёр", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Spacer(Modifier.weight(1f))
                    Muted(Dates.time(entry.createdAt), size = 13)
                    if (mine) {
                        Text(VISIBILITY.first { it.k == entry.visibility }.icon, fontSize = 14.sp)
                        TextButton(onClick = { onEdit(entry) }) { Text("✎") }
                    }
                }
                if (d != null) {
                    if (d.emotions.isNotEmpty() || d.intensity != null) Flow {
                        d.emotions.forEach { Tag(it, ex.accentSoft) }
                        d.intensity?.let { Tag("сила $it/10", color = ex.muted) }
                    }
                    if (d.tags.isNotEmpty() || d.sleepHours != null) Flow {
                        d.tags.forEach { Tag("#$it") }
                        d.sleepHours?.let { Tag("сон ${fmtHours(it)} ч", color = ex.muted) }
                    }
                    d.note?.let { Text(it, fontSize = 15.sp) }
                } else if (!mine) {
                    Muted("🎨 Детали скрыты, виден только цвет")
                }
                if (mine && entry.reactions.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        entry.reactions.forEach { Tag(reactionEmoji(it.kind), ex.accentSoft) }
                    }
                }
                if (!mine) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        REACTIONS.forEach { r ->
                            val on = entry.reactions.any { it.userId == myId && it.kind == r.k }
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = if (on) ex.accentSoft else MaterialTheme.colorScheme.background,
                                border = BorderStroke(1.dp, if (on) MaterialTheme.colorScheme.primary else ex.line),
                                modifier = Modifier.clip(RoundedCornerShape(50)).clickable { onReact(entry, r.k) },
                            ) {
                                Text(r.emoji, Modifier.padding(horizontal = 10.dp, vertical = 4.dp).alpha(if (on) 1f else 0.55f),
                                    fontSize = 17.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

fun fmtHours(h: Double): String = if (h % 1.0 == 0.0) h.toInt().toString() else h.toString()

@Composable
fun EmptyText(text: String) = Muted(text, Modifier.fillMaxWidth().padding(vertical = 20.dp), center = true)
