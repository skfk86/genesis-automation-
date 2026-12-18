package com.genesis.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.genesis.app.agent.ChatItem
import com.genesis.app.agent.Status
import com.genesis.app.agent.StepKind
import com.genesis.app.agent.StepLine
import com.genesis.app.agent.StepState
import kotlinx.coroutines.delay

/**
 * The agent's thinking, shown live like modern AI agents do: a header that shimmers while it works
 * ("يفكّر ويعمل · ٣ ث") and a timeline of what it thought and did. When the work ends it folds into
 * one line ("فكّر لمدة ٤ ث · ٣ خطوات") that opens on tap.
 */
@Composable
internal fun ThinkingPanel(item: ChatItem) {
    val working = item.status == Status.WORKING || item.status == Status.THINKING
    var open by remember(item.id) { mutableStateOf<Boolean?>(null) }
    val expanded = open ?: working
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(working) { while (working) { now = System.currentTimeMillis(); delay(250) } }
    val end = if (item.endedAt > 0) item.endedAt else now
    val seconds = ((end - item.startedAt) / 1000).coerceAtLeast(1)
    val actions = item.steps.count { it.kind != StepKind.THOUGHT }

    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Calm.Surface)
            .border(1.dp, Calm.Border.copy(alpha = 0.55f), RoundedCornerShape(18.dp)),
    ) {
        Row(
            Modifier.fillMaxWidth().clickable { open = !expanded }.padding(horizontal = 14.dp, vertical = 11.dp)
                .semantics { contentDescription = if (expanded) "إخفاء التفكير" else "عرض التفكير" },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (working) Spinner(16.dp) else DoneMark(item.status)
            Spacer(Modifier.width(10.dp))
            val title = when {
                working -> "يفكّر ويعمل"
                else -> "فكّر لمدة ${arabic(seconds)} ث" + if (actions > 0) " · ${com.genesis.extensions.ArabicCount.of(actions, com.genesis.extensions.ArabicCount.STEP)}" else ""
            }
            if (working) ShimmerText(title) else Text(title, color = Calm.Muted, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            if (working) Text("  ${arabic(seconds)} ث", color = Calm.Muted.copy(alpha = 0.7f), fontSize = 12.sp)
            Spacer(Modifier.weight(1f))
            Chevron(expanded)
        }
        AnimatedVisibility(expanded && item.steps.isNotEmpty(), enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp)) {
                item.steps.forEachIndexed { i, s -> TimelineRow(s, last = i == item.steps.lastIndex) }
            }
        }
    }
}

@Composable
private fun TimelineRow(s: StepLine, last: Boolean) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Column(Modifier.width(18.dp).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.padding(top = 4.dp).size(14.dp), contentAlignment = Alignment.Center) { Node(s) }
            if (!last) Box(Modifier.width(1.5.dp).weight(1f).background(Calm.Border))
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f).padding(bottom = if (last) 0.dp else 12.dp)) {
            if (s.kind == StepKind.THOUGHT) {
                Text(s.label, color = Calm.Muted, fontSize = 13.sp, lineHeight = 20.sp, fontStyle = FontStyle.Italic)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    s.detail?.let { src ->
                        Text(src, color = Calm.Accent, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                            modifier = Modifier.background(Calm.Accent.copy(alpha = 0.12f), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 1.dp))
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        s.label,
                        color = when (s.state) { StepState.PENDING -> Calm.Muted; StepState.FAILED -> Calm.Danger; else -> Calm.Text },
                        fontSize = 13.sp, lineHeight = 20.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun Node(s: StepLine) {
    when {
        s.kind == StepKind.THOUGHT -> Box(Modifier.size(7.dp).background(Calm.Muted.copy(alpha = 0.6f), CircleShape))
        s.state == StepState.RUNNING -> Spinner(13.dp)
        s.state == StepState.DONE -> Canvas(Modifier.size(13.dp)) {
            drawCircle(Calm.Accent)
            val w = size.width
            drawLine(Calm.OnAccent, Offset(w * 0.28f, w * 0.52f), Offset(w * 0.44f, w * 0.68f), strokeWidth = w * 0.13f, cap = StrokeCap.Round)
            drawLine(Calm.OnAccent, Offset(w * 0.44f, w * 0.68f), Offset(w * 0.74f, w * 0.36f), strokeWidth = w * 0.13f, cap = StrokeCap.Round)
        }
        s.state == StepState.FAILED -> Canvas(Modifier.size(13.dp)) {
            drawCircle(Calm.Stop)
            val w = size.width
            drawLine(Calm.Text, Offset(w * 0.33f, w * 0.33f), Offset(w * 0.67f, w * 0.67f), strokeWidth = w * 0.13f, cap = StrokeCap.Round)
            drawLine(Calm.Text, Offset(w * 0.67f, w * 0.33f), Offset(w * 0.33f, w * 0.67f), strokeWidth = w * 0.13f, cap = StrokeCap.Round)
        }
        else -> Canvas(Modifier.size(12.dp)) { drawCircle(Calm.Border, style = Stroke(width = size.width * 0.14f)) }
    }
}

/** A mint arc that turns: the agent is busy with this step. */
@Composable
internal fun Spinner(size: androidx.compose.ui.unit.Dp) {
    val t = rememberInfiniteTransition(label = "spin")
    val angle by t.animateFloat(0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "angle")
    Canvas(Modifier.size(size).rotate(angle)) {
        val stroke = size.toPx() * 0.14f
        drawCircle(Calm.Accent.copy(alpha = 0.18f), style = Stroke(stroke))
        drawArc(Calm.Accent, 0f, 110f, false, style = Stroke(stroke, cap = StrokeCap.Round))
    }
}

@Composable
private fun DoneMark(status: Status?) {
    val c = when (status) { Status.FAILED -> Calm.Stop; Status.NEEDS_YOU -> Calm.Amber; Status.STOPPED -> Calm.Muted; else -> Calm.Accent }
    Box(Modifier.size(16.dp).background(c.copy(alpha = 0.18f), CircleShape), contentAlignment = Alignment.Center) {
        Box(Modifier.size(7.dp).background(c, CircleShape))
    }
}

@Composable
private fun ShimmerText(text: String) {
    val t = rememberInfiniteTransition(label = "shimmer")
    val x by t.animateFloat(-200f, 600f, infiniteRepeatable(tween(1600, easing = LinearEasing), RepeatMode.Restart), label = "x")
    val brush = Brush.linearGradient(
        colors = listOf(Calm.Muted, Calm.Text, Calm.Accent, Calm.Muted),
        start = Offset(x, 0f), end = Offset(x + 220f, 0f),
    )
    Text(text, style = TextStyle(brush = brush, fontSize = 13.sp, fontWeight = FontWeight.Medium, fontFamily = Calm.Font))
}

@Composable
private fun Chevron(open: Boolean) {
    Canvas(Modifier.size(14.dp).rotate(if (open) 180f else 0f)) {
        val w = size.width
        drawLine(Calm.Muted, Offset(w * 0.2f, w * 0.38f), Offset(w * 0.5f, w * 0.66f), strokeWidth = w * 0.12f, cap = StrokeCap.Round)
        drawLine(Calm.Muted, Offset(w * 0.5f, w * 0.66f), Offset(w * 0.8f, w * 0.38f), strokeWidth = w * 0.12f, cap = StrokeCap.Round)
    }
}

internal fun arabic(n: Long): String = n.toString().map { c -> if (c in '0'..'9') '٠' + (c - '0') else c }.joinToString("")

/**
 * The agent's plan as a live checklist (like Manus): what it will do, what it is doing now and
 * what is done. The model writes it with update_plan and ticks steps as they finish.
 */
@Composable
internal fun PlanCard(item: ChatItem) {
    val steps = item.plan.toList()
    if (steps.isEmpty()) return
    val working = item.status == Status.WORKING || item.status == Status.THINKING
    val done = steps.count { it.state == com.genesis.extensions.PlanState.DONE }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Calm.Surface)
            .border(1.dp, Calm.Accent.copy(alpha = 0.28f), RoundedCornerShape(18.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .semantics { contentDescription = "الخطة: ${arabic(done.toLong())} من ${arabic(steps.size.toLong())} خطوات تمت" },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("الخطة", color = Calm.Text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.weight(1f))
            Text("${arabic(done.toLong())}/${arabic(steps.size.toLong())}", color = Calm.Muted, fontSize = 12.sp)
        }
        Box(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(Calm.Border)) {
            Box(Modifier.fillMaxWidth(done.toFloat() / steps.size).fillMaxHeight().background(Calm.Accent))
        }
        steps.forEach { s ->
            Row(verticalAlignment = Alignment.Top) {
                Box(Modifier.padding(top = 3.dp).size(15.dp), contentAlignment = Alignment.Center) {
                    when (s.state) {
                        com.genesis.extensions.PlanState.DONE -> Box(Modifier.size(15.dp).background(Calm.Accent, CircleShape), contentAlignment = Alignment.Center) {
                            Text("✓", color = Calm.OnAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                        com.genesis.extensions.PlanState.DOING -> if (working) Spinner(13.dp)
                            else Box(Modifier.size(9.dp).background(Calm.Amber, CircleShape))
                        com.genesis.extensions.PlanState.TODO -> Box(Modifier.size(11.dp).border(1.5.dp, Calm.Muted.copy(alpha = 0.6f), CircleShape))
                    }
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    s.text,
                    color = when (s.state) {
                        com.genesis.extensions.PlanState.DONE -> Calm.Muted
                        com.genesis.extensions.PlanState.DOING -> Calm.Text
                        com.genesis.extensions.PlanState.TODO -> Calm.Muted.copy(alpha = 0.85f)
                    },
                    fontSize = 13.sp, lineHeight = 20.sp,
                    fontWeight = if (s.state == com.genesis.extensions.PlanState.DOING) FontWeight.Medium else FontWeight.Normal,
                )
            }
        }
    }
}
