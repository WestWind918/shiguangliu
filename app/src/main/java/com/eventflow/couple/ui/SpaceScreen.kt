package com.eventflow.couple.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.eventflow.couple.data.db.CheckinEntity
import com.eventflow.couple.data.db.MemberProfileEntity
import com.eventflow.couple.data.db.SessionEntity
import com.eventflow.couple.domain.DayStar
import com.eventflow.couple.domain.StarSky
import com.eventflow.couple.domain.StarSummary
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

// 夜空固定深色（无论系统深浅都像夜里），星星两色区分「我」和「TA」
private val NIGHT_TOP = Color(0xFF131A33)
private val NIGHT_MID = Color(0xFF272146)
private val NIGHT_BOTTOM = Color(0xFF4A3049)
private val MY_STAR = Color(0xFFFFD48F)
private val TA_STAR = Color(0xFFB4D2FF)
private val MY_STAR_INK = Color(0xFFE2953F)
private val TA_STAR_INK = Color(0xFF6E9BD6)
private val PAPER_CREAM = Color(0xFFFFF2DF)
private val PAPER_INK = Color(0xFF5A3520)

private data class SkyDot(val nx: Float, val ny: Float, val radiusDp: Float, val alpha: Float)

private val DECOR_STARS: List<SkyDot> = run {
    val rnd = Random(20261217)
    List(34) {
        SkyDot(
            nx = 0.04f + rnd.nextFloat() * 0.92f,
            ny = 0.12f + rnd.nextFloat() * 0.58f,
            radiusDp = 0.6f + rnd.nextFloat() * 0.9f,
            alpha = 0.10f + rnd.nextFloat() * 0.22f
        )
    }
}

/**
 * 「空间」页 = 我们的星空（v4.2.1）：
 * 上半屏是一整片顶到状态栏的大夜空（下方留空给 v4.3 的纸片小人站位）；
 * 每天点一下「点亮今晚的星」= 想你；一个人点亮 = 一颗暗淡的星，两人同一天点亮 = 两颗靠在一起的亮星。
 */
@Composable
fun SpaceScreen(
    session: SessionEntity,
    profiles: List<MemberProfileEntity>,
    partnerNickname: String,
    checkins: List<CheckinEntity>,
    state: SpaceUiState,
    onLightToday: () -> Unit,
    onRefresh: () -> Unit
) {
    val today = rememberToday()
    val myUid = session.uid
    val partnerUid = remember(session.memberUids, myUid) {
        session.memberUids.split(',')
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() && it != myUid }
            .orEmpty()
    }
    val summary = remember(checkins, partnerUid, myUid, today) {
        StarSky.summarize(checkins, myUid, partnerUid, today)
    }
    val dayMap = remember(checkins, partnerUid, myUid) {
        StarSky.dayMap(checkins, myUid, partnerUid)
    }
    val litDates = remember(dayMap) { dayMap.keys.sorted() }
    val partnerLabel = partnerNickname.ifBlank { "TA" }
    val myProfile = remember(profiles, myUid) { profiles.firstOrNull { it.uid == myUid } }
    val partnerProfile = remember(profiles, partnerUid) { profiles.firstOrNull { it.uid == partnerUid } }
    var month by remember { mutableStateOf(YearMonth.from(today)) }
    val context = LocalContext.current
    var celebrateDays by remember { mutableStateOf<Int?>(null) }
    val skyHeight = (LocalConfiguration.current.screenHeightDp * 0.70f).dp

    // 同框里程碑：当天双方都点亮后检查是否刚好达成；每个档位当天只播一次
    LaunchedEffect(summary.todayBoth, summary.togetherDays, today) {
        if (!summary.todayBoth) return@LaunchedEffect
        val milestone = StarSky.milestoneFor(summary.togetherDays) ?: return@LaunchedEffect
        if (UiPrefs.markStarMilestoneSeen(context, today.toString(), milestone)) {
            celebrateDays = milestone
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "sky") {
            NightSkyHero(
                today = today,
                litDates = litDates,
                dayMap = dayMap,
                summary = summary,
                partnerLabel = partnerLabel,
                myGender = myProfile?.gender.orEmpty(),
                myHeightCm = myProfile?.heightCm ?: 0,
                partnerGender = partnerProfile?.gender.orEmpty(),
                partnerHeightCm = partnerProfile?.heightCm ?: 0,
                lighting = state.lighting,
                celebrateDays = celebrateDays,
                onCelebrationFinished = { celebrateDays = null },
                onRefresh = onRefresh,
                onLightToday = onLightToday,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(skyHeight)
            )
        }
        item(key = "stats") {
            StatsCard(
                summary = summary,
                partnerLabel = partnerLabel,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            )
        }
        item(key = "calendar") {
            MonthCalendarCard(
                month = month,
                dayMap = dayMap,
                today = today,
                onPrev = { month = month.minusMonths(1) },
                onNext = { month = month.plusMonths(1) },
                canGoNext = month < YearMonth.from(today),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            )
        }
        item(key = "footnote") {
            Text(
                text = "同框 = 同一天两个人都点亮了；点一下夜空里的小人，会牵手、拥抱、击掌或摸摸头。今天没人来也没关系，星星只增不减。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp)
            )
        }
    }
}

@Composable
private fun NightSkyHero(
    today: LocalDate,
    litDates: List<LocalDate>,
    dayMap: Map<LocalDate, DayStar>,
    summary: StarSummary,
    partnerLabel: String,
    myGender: String,
    myHeightCm: Int,
    partnerGender: String,
    partnerHeightCm: Int,
    lighting: Boolean,
    celebrateDays: Int?,
    onCelebrationFinished: () -> Unit,
    onRefresh: () -> Unit,
    onLightToday: () -> Unit,
    modifier: Modifier = Modifier
) {
    var prevMine by remember { mutableStateOf(summary.todayMine) }
    var flyingStar by remember { mutableStateOf(false) }
    LaunchedEffect(summary.todayMine) {
        if (summary.todayMine && !prevMine) flyingStar = true
        prevMine = summary.todayMine
    }
    val todayIndex = remember(litDates, today) {
        val found = litDates.indexOf(today)
        if (found >= 0) found else (litDates.size - 1).coerceAtLeast(0)
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(bottomStart = 36.dp, bottomEnd = 36.dp))
            .background(Brush.verticalGradient(listOf(NIGHT_TOP, NIGHT_MID, NIGHT_BOTTOM)))
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawSky(litDates = litDates, dayMap = dayMap, today = today)
        }
        if (flyingStar) {
            FlyingStar(todayIndex = todayIndex, color = MY_STAR, onFinished = { flyingStar = false })
        }
        CoupleStage(
            myGender = myGender,
            myHeightCm = myHeightCm,
            partnerGender = partnerGender,
            partnerHeightCm = partnerHeightCm,
            // 当天两人都点亮（同框）后，小人默认就常驻牵着手
            holdingHands = summary.todayBoth,
            modifier = Modifier.fillMaxSize()
        )
        if (celebrateDays != null) {
            SkyMilestoneOverlay(
                days = celebrateDays,
                onFinished = onCelebrationFinished,
                modifier = Modifier.matchParentSize()
            )
        }
        // 页头直接压在夜空上
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(start = 22.dp, end = 10.dp, top = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "我们的星空",
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White
                )
                Text(
                    text = "每晚点一颗星，两颗星靠近就是同框",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.62f)
                )
            }
            TextButton(onClick = onRefresh) {
                Text("刷新", color = Color.White.copy(alpha = 0.86f))
            }
        }
        // 底部文案与按钮（下方区域留给 v4.3 纸片小人）
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp)
        ) {
            Text(
                text = skyTitle(summary, partnerLabel),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = Color.White
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = skySubtitle(summary, partnerLabel),
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.72f)
            )
            Spacer(Modifier.height(12.dp))
            if (!summary.todayMine) {
                Button(
                    onClick = onLightToday,
                    enabled = !lighting,
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFFFDCA8),
                        contentColor = Color(0xFF4A2A14),
                        disabledContainerColor = Color.White.copy(alpha = 0.22f),
                        disabledContentColor = Color.White.copy(alpha = 0.7f)
                    )
                ) {
                    if (lighting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = Color(0xFF4A2A14),
                            strokeWidth = 2.dp
                        )
                        Spacer(Modifier.size(8.dp))
                        Text("点亮中…", fontWeight = FontWeight.SemiBold)
                    } else {
                        Text("点亮今晚的星", fontWeight = FontWeight.SemiBold)
                    }
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SkyPill(text = "我的星已亮", accent = false)
                    SkyPill(
                        text = if (summary.todayBoth) "今晚同框 · 双星亮起" else "等${partnerLabel}也来点亮",
                        accent = summary.todayBoth
                    )
                }
            }
        }
    }
}

@Composable
private fun SkyPill(text: String, accent: Boolean) {
    Surface(
        color = if (accent) Color(0xFFFFDCA8) else Color.White.copy(alpha = 0.16f),
        shape = RoundedCornerShape(50)
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (accent) Color(0xFF4A2A14) else Color.White
        )
    }
}

private fun skyTitle(summary: StarSummary, partnerLabel: String): String = when {
    summary.todayBoth -> "今晚你们同框了"
    summary.todayMine -> "今晚你想${partnerLabel}了"
    summary.todayPartner -> "今晚${partnerLabel}已经点亮了"
    else -> "今晚的星空还黑着"
}

private fun skySubtitle(summary: StarSummary, partnerLabel: String): String = when {
    summary.todayBoth -> "两颗星靠在一起亮了 · 这是你们的第 ${summary.togetherDays} 天同框"
    summary.todayMine -> "等${partnerLabel}也来点亮，两颗星就会靠近"
    summary.todayPartner -> "TA 在等你点亮自己的那颗星"
    else -> "点一下，让${partnerLabel}知道你想 TA 了"
}

/**
 * 夜空里的已点亮星星（v4.2.1）：
 * - 每个日子按先后占一个固定星位（StarSky.starSlot），星多了也不会叠在一起、也不会移动；
 * - 只有一个人点亮 = 一颗暗淡的星；两个人都点亮 = 两颗靠在一起的亮星（不画连线）；
 * - 星星越多单颗半径越小（3.1dp → 1.55dp），超过 [StarSky.STAR_CAPACITY] 天的旧星退化成极暗远星，仍保留。
 */
private fun DrawScope.drawSky(
    litDates: List<LocalDate>,
    dayMap: Map<LocalDate, DayStar>,
    today: LocalDate
) {
    for (dot in DECOR_STARS) {
        drawCircle(
            color = Color.White.copy(alpha = dot.alpha),
            radius = dot.radiusDp.dp.toPx(),
            center = Offset(size.width * dot.nx, size.height * dot.ny)
        )
    }
    val capacity = StarSky.STAR_CAPACITY
    val shown = litDates.size.coerceAtMost(capacity)
    val density = shown / capacity.toFloat()
    val baseRadius = (3.1f - 1.55f * density).dp.toPx()

    // 超过容量的旧星：不丢弃，变成极暗的远星
    if (litDates.size > capacity) {
        for (i in capacity until litDates.size) {
            val p = farStarPosition(litDates[i], size.width, size.height)
            drawCircle(Color.White.copy(alpha = 0.14f), radius = baseRadius * 0.32f, center = p)
        }
    }
    for (i in 0 until shown) {
        val date = litDates[i]
        val star = dayMap[date] ?: continue
        val slot = StarSky.starSlot(i)
        val center = Offset(size.width * slot.nx, size.height * slot.ny)
        val isToday = date == today
        if (star.both) {
            // 两颗星靠近：方向按序号用黄金角错开，避免整片星空排成一条条横排
            val offset = baseRadius * 1.26f
            val angle = i * 2.39996f
            val dx = cos(angle) * offset
            val dy = sin(angle) * offset
            drawStar(Offset(center.x - dx, center.y - dy), baseRadius, MY_STAR, bright = true, isToday = isToday)
            drawStar(Offset(center.x + dx, center.y + dy), baseRadius, TA_STAR, bright = true, isToday = isToday)
        } else {
            drawStar(
                center,
                baseRadius,
                if (star.mine) MY_STAR else TA_STAR,
                bright = false,
                isToday = isToday
            )
        }
    }
}

private fun DrawScope.drawStar(center: Offset, radius: Float, color: Color, bright: Boolean, isToday: Boolean) {
    if (isToday) {
        drawCircle(
            color.copy(alpha = if (bright) 0.13f else 0.08f),
            radius = radius * 3.4f,
            center = center
        )
    }
    if (bright) {
        drawCircle(color.copy(alpha = 0.10f), radius = radius * 2.2f, center = center)
        drawCircle(color.copy(alpha = 0.34f), radius = radius * 1.45f, center = center)
        drawCircle(color, radius = radius, center = center)
        drawCircle(Color.White.copy(alpha = 0.94f), radius = radius * 0.42f, center = center)
    } else {
        // 只有一个人点亮：暗星，不点白心、光晕更弱也更小
        drawCircle(color.copy(alpha = 0.08f), radius = radius * 1.8f, center = center)
        drawCircle(color.copy(alpha = 0.46f), radius = radius * 0.80f, center = center)
        drawCircle(color.copy(alpha = 0.66f), radius = radius * 0.36f, center = center)
    }
}

private fun farStarPosition(date: LocalDate, width: Float, height: Float): Offset {
    val rnd = Random(date.toEpochDay() * 9176L + 13L)
    val nx = 0.06f + rnd.nextFloat() * 0.88f
    val ny = 0.08f + rnd.nextFloat() * 0.60f
    return Offset(width * nx, height * ny)
}

/** 点亮成功时从下方飞上去的一颗小星（一次性，约 1.1s），落点就是今天的星位。 */
@Composable
private fun FlyingStar(todayIndex: Int, color: Color, onFinished: () -> Unit) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        progress.animateTo(1f, tween(1100, easing = FastOutSlowInEasing))
        onFinished()
    }
    Canvas(modifier = Modifier.fillMaxSize()) {
        val p = progress.value
        val start = Offset(size.width * 0.5f, size.height * 0.86f)
        val slot = StarSky.starSlot(todayIndex.coerceIn(0, StarSky.STAR_CAPACITY - 1))
        val target = Offset(size.width * slot.nx, size.height * slot.ny)
        val cur = Offset(
            start.x + (target.x - start.x) * p,
            start.y + (target.y - start.y) * p
        )
        drawCircle(color.copy(alpha = 0.20f), radius = 11.dp.toPx(), center = cur)
        drawCircle(color.copy(alpha = 0.45f), radius = 5.5.dp.toPx(), center = cur)
        drawCircle(Color.White, radius = 2.6.dp.toPx(), center = cur)
    }
}

/** 同框里程碑纸片动画（一次性约 2.8s）：3 天流星 / 7 天爱心星座 / 30·100·365 天纸片横幅。 */
@Composable
private fun SkyMilestoneOverlay(days: Int, onFinished: () -> Unit, modifier: Modifier = Modifier) {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(days) {
        progress.animateTo(1f, tween(2800, easing = LinearEasing))
        onFinished()
    }
    val p = progress.value
    val dim = if (p < 0.78f) 0.30f else ((1f - p) / 0.22f * 0.30f).coerceIn(0f, 0.30f)
    Box(
        modifier = modifier.background(Color.Black.copy(alpha = dim)),
        contentAlignment = Alignment.Center
    ) {
        when (days) {
            3 -> {
                val travel = (p / 0.75f).coerceIn(0f, 1f)
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val start = Offset(size.width * 0.10f, size.height * 0.09f)
                    val end = Offset(size.width * 0.90f, size.height * 0.44f)
                    val cur = Offset(
                        start.x + (end.x - start.x) * travel,
                        start.y + (end.y - start.y) * travel
                    )
                    val tail = Offset(cur.x - 96.dp.toPx() * travel, cur.y - 30.dp.toPx() * travel)
                    drawLine(
                        color = Color(0xFFFFE3B0).copy(alpha = 0.55f),
                        start = tail,
                        end = cur,
                        strokeWidth = 2.2.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                    drawCircle(Color(0xFFFFE3B0).copy(alpha = 0.28f), radius = 12.dp.toPx(), center = cur)
                    drawCircle(Color.White, radius = 4.2.dp.toPx(), center = cur)
                }
                OverlayCaption(
                    text = "同框 3 天 · 一颗流星路过你们的星空",
                    alpha = fadeWindow(p, 0.08f, 0.22f, 0.76f, 0.92f)
                )
            }
            7 -> {
                val fade = fadeWindow(p, 0f, 0.15f, 0.78f, 0.95f)
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val pts = heartPoints().map { (nx, ny) ->
                        Offset(size.width * 0.5f + nx * size.width * 0.17f, size.height * 0.38f - ny * size.width * 0.17f)
                    }
                    val drawn = ((p / 0.7f).coerceIn(0f, 1f) * (pts.size - 1)).toInt()
                    for (i in 0 until drawn.coerceAtMost(pts.size - 1)) {
                        drawLine(
                            color = Color(0xFFFFE3B0).copy(alpha = 0.55f * fade),
                            start = pts[i],
                            end = pts[i + 1],
                            strokeWidth = 1.6.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }
                    for (i in 0..drawn.coerceAtMost(pts.size - 1)) {
                        drawCircle(Color(0xFFFFE3B0).copy(alpha = 0.24f * fade), radius = 9.dp.toPx(), center = pts[i])
                        drawCircle(Color.White.copy(alpha = fade), radius = 2.6.dp.toPx(), center = pts[i])
                    }
                }
                OverlayCaption(
                    text = "同框 7 天 · 爱心星座亮起来了",
                    alpha = fade
                )
            }
            else -> {
                val appear = (p / 0.2f).coerceIn(0f, 1f)
                val alpha = fadeWindow(p, 0f, 0.14f, 0.8f, 0.98f)
                Surface(
                    color = PAPER_CREAM,
                    shape = RoundedCornerShape(18.dp),
                    shadowElevation = 6.dp,
                    modifier = Modifier.graphicsLayer {
                        this.alpha = alpha
                        val s = 0.88f + 0.12f * appear
                        scaleX = s
                        scaleY = s
                    }
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 28.dp, vertical = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "同框 $days 天",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = PAPER_INK
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = milestoneSubtitle(days),
                            style = MaterialTheme.typography.bodySmall,
                            color = PAPER_INK.copy(alpha = 0.78f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.BoxScope.OverlayCaption(text: String, alpha: Float) {
    if (alpha <= 0f) return
    Text(
        text = text,
        color = Color.White.copy(alpha = alpha),
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .align(Alignment.TopCenter)
            .padding(top = 104.dp, start = 16.dp, end = 16.dp)
    )
}

private fun milestoneSubtitle(days: Int): String = when (days) {
    30 -> "三十个夜晚，两颗星都在"
    100 -> "一百个夜晚，星空越来越亮"
    365 -> "一整年，你们的星空"
    else -> "两颗星又靠近了一点"
}

private fun fadeWindow(
    p: Float,
    fadeInStart: Float,
    fadeInEnd: Float,
    fadeOutStart: Float,
    fadeOutEnd: Float
): Float {
    if (p <= fadeInStart || p >= fadeOutEnd) return 0f
    if (p < fadeInEnd) return (p - fadeInStart) / (fadeInEnd - fadeInStart).coerceAtLeast(0.001f)
    if (p <= fadeOutStart) return 1f
    return 1f - (p - fadeOutStart) / (fadeOutEnd - fadeOutStart).coerceAtLeast(0.001f)
}

/** 参数方程生成一圈爱心点（x,y 归一化到 [-1,1] 左右，y 朝上）。 */
private fun heartPoints(count: Int = 30): List<Pair<Float, Float>> =
    (0 until count).map { i ->
        val t = 2 * PI * i / count
        val x = 16.0 * sin(t).pow(3)
        val y = 13.0 * cos(t) - 5.0 * cos(2 * t) - 2.0 * cos(3 * t) - cos(4 * t)
        (x / 16.0).toFloat() to (y / 16.0).toFloat()
    }

@Composable
private fun StatsCard(summary: StarSummary, partnerLabel: String, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 16.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth()) {
                StatCell(value = "${summary.togetherDays}", label = "同框天数", modifier = Modifier.weight(1f))
                StatCell(value = "${summary.continuousDays}", label = "连续同框", modifier = Modifier.weight(1f))
                StatCell(value = "${summary.totalStars}", label = "累计星星", modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                StarDot(MY_STAR_INK)
                Spacer(Modifier.size(4.dp))
                Text(
                    text = "我 ${summary.myStars} 颗",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.size(14.dp))
                StarDot(TA_STAR_INK)
                Spacer(Modifier.size(4.dp))
                Text(
                    text = "$partnerLabel ${summary.partnerStars} 颗",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.size(14.dp))
                Text(
                    text = "已点亮 ${summary.litDays} 天",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun StatCell(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun StarDot(color: Color) {
    Box(
        modifier = Modifier
            .size(6.dp)
            .clip(CircleShape)
            .background(color)
    )
}

@Composable
private fun MonthCalendarCard(
    month: YearMonth,
    dayMap: Map<LocalDate, DayStar>,
    today: LocalDate,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    canGoNext: Boolean,
    modifier: Modifier = Modifier
) {
    val weeks = remember(month) { StarSky.monthWeeks(month) }
    val weekLabels = listOf("一", "二", "三", "四", "五", "六", "日")
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onPrev) {
                    Text("‹ 上个月", style = MaterialTheme.typography.labelMedium)
                }
                Text(
                    text = "${month.year}年${month.monthValue}月",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                TextButton(onClick = onNext, enabled = canGoNext) {
                    Text("下个月 ›", style = MaterialTheme.typography.labelMedium)
                }
            }
            Row(modifier = Modifier.fillMaxWidth()) {
                weekLabels.forEach { label ->
                    Text(
                        text = label,
                        modifier = Modifier.weight(1f),
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            weeks.forEach { week ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    week.forEach { date ->
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            contentAlignment = Alignment.Center
                        ) {
                            if (date != null) {
                                val star = dayMap[date]
                                val isToday = date == today
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Box(
                                        modifier = Modifier
                                            .size(26.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (isToday) MaterialTheme.colorScheme.primaryContainer
                                                else Color.Transparent
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = "${date.dayOfMonth}",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = if (isToday) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (isToday) MaterialTheme.colorScheme.onPrimaryContainer
                                            else MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    Spacer(Modifier.height(2.dp))
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                                        modifier = Modifier.height(6.dp)
                                    ) {
                                        if (star?.mine == true) StarDot(MY_STAR_INK)
                                        if (star?.partner == true) StarDot(TA_STAR_INK)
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
