package com.eventflow.couple.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.eventflow.couple.data.db.AnniversaryEntity
import com.eventflow.couple.data.db.AnniversaryKind
import com.eventflow.couple.data.db.BirthdayFor
import com.eventflow.couple.data.db.SessionEntity
import com.eventflow.couple.domain.AnniversaryDateRule
import com.eventflow.couple.domain.AnniversaryMath
import com.eventflow.couple.domain.AnniversaryPhase
import com.eventflow.couple.domain.MilestoneMath
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

private val KIND_PRESETS = listOf(
    AnniversaryKind.TOGETHER to "在一起",
    AnniversaryKind.BIRTHDAY to "生日",
    AnniversaryKind.COUNTDOWN to "倒计时",
    AnniversaryKind.OTHER to "其他"
)

private val HERO_GRADIENT = listOf(Color(0xFFB4634E), Color(0xFFD08A6E))

/**
 * 纪念日页（M8 改版）：不再单独成页，作为底部 Tab 的第二页由 [HomeScreen] 承载。
 * 结构：顶部里程碑主卡片（在一起起始日派生）→ 生日 → 约定倒计时 → 其他日子；
 * 底部添加栏用预设类型（在一起 / 生日 / 倒计时 / 其他）降低输入成本。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnniversaryScreen(
    session: SessionEntity,
    anniversaries: List<AnniversaryEntity>,
    partnerNickname: String,
    state: AnniversaryUiState,
    refreshing: Boolean,
    offlineNotice: String?,
    onRefresh: () -> Unit,
    onTitleChange: (String) -> Unit,
    onDateChange: (String) -> Unit,
    onKindSelect: (String) -> Unit,
    onBirthdayForSelect: (String) -> Unit,
    onRepeatToggle: () -> Unit,
    onAdd: () -> Unit,
    onDelete: (String) -> Unit,
    onOpenForm: () -> Unit,
    onCloseForm: () -> Unit
) {
    val today = rememberToday()
    val partnerLabel = session.partnerNickname.trim().ifBlank { "TA" }
    var pendingDelete by remember { mutableStateOf<AnniversaryEntity?>(null) }
    val active = remember(anniversaries) { anniversaries.filter { !it.deleted } }
    val together = active.firstOrNull { it.kind == AnniversaryKind.TOGETHER }
    val birthdays = active.filter { it.kind == AnniversaryKind.BIRTHDAY }
        .sortedWith(compareBy({ it.date }, { it.createdAt }))
    val countdowns = active.filter { it.kind == AnniversaryKind.COUNTDOWN }.sortedBy { it.date }
    val others = active.filter { it.kind == AnniversaryKind.OTHER }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
    ) {
        Surface(color = MaterialTheme.colorScheme.background) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "纪念日",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "重要的日子、里程碑与约定",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(onClick = onRefresh, enabled = !refreshing) {
                    Text(if (refreshing) "刷新中…" else "刷新")
                }
            }
        }

        offlineNotice?.let { notice ->
            Surface(color = MaterialTheme.colorScheme.errorContainer) {
                Text(
                    text = notice,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            }
        }

        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = onRefresh,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item(key = "hero") {
                    TogetherHeroCard(
                        together = together,
                        isMine = together?.ownerUid == session.uid,
                        today = today,
                        onDeleteRequest = { together?.let { pendingDelete = it } }
                    )
                }
                if (active.isEmpty()) {
                    item(key = "empty-hint") {
                        Text(
                            text = "还没有纪念日。从下面选一个类型加进来：\n在一起的日子、生日、约定倒计时，或任何想记住的日子。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            lineHeight = 22.sp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 12.dp)
                        )
                    }
                }
                if (birthdays.isNotEmpty()) {
                    item(key = "title-birthday") { SectionTitle("生日") }
                    items(birthdays, key = { it.id }) { item ->
                        BirthdayCard(
                            anniversary = item,
                            isMine = item.ownerUid == session.uid,
                            isForSelf = BirthdayFor.isSubjectSelf(item.birthdayFor, item.ownerUid, session.uid),
                            partnerLabel = partnerLabel,
                            togetherStart = together?.date?.let { AnniversaryMath.parseDate(it) },
                            today = today,
                            onDeleteRequest = { pendingDelete = item }
                        )
                    }
                }
                if (countdowns.isNotEmpty()) {
                    item(key = "title-countdown") { SectionTitle("约定倒计时") }
                    items(countdowns, key = { it.id }) { item ->
                        CountdownCard(
                            anniversary = item,
                            isMine = item.ownerUid == session.uid,
                            today = today,
                            onDeleteRequest = { pendingDelete = item }
                        )
                    }
                }
                if (others.isNotEmpty()) {
                    item(key = "title-other") { SectionTitle("其他日子") }
                    items(others, key = { it.id }) { item ->
                        OtherCard(
                            anniversary = item,
                            isMine = item.ownerUid == session.uid,
                            today = today,
                            onDeleteRequest = { pendingDelete = item }
                        )
                    }
                }
                if (active.isNotEmpty()) {
                    item(key = "footer") {
                        Text(
                            text = "共 ${active.size} 个日子 · 过零点自动更新天数",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                }
            }
        }

        if (state.formOpen) {
            AnniversaryInputBar(
                state = state,
                partnerLabel = partnerLabel,
                onTitleChange = onTitleChange,
                onDateChange = onDateChange,
                onKindSelect = onKindSelect,
                onBirthdayForSelect = onBirthdayForSelect,
                onRepeatToggle = onRepeatToggle,
                onAdd = onAdd,
                onClose = onCloseForm
            )
        } else {
            // 默认收起表单，只保留一个「＋ 新增」按钮，把高度让给列表
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 8.dp
            ) {
                Button(
                    onClick = onOpenForm,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 10.dp)
                        .height(48.dp),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Text("＋ 新增纪念日", style = MaterialTheme.typography.titleSmall)
                }
            }
        }
    }

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除这个日子？") },
            text = { Text("「${target.title}」会从你们两个人的纪念日里移除。") },
            confirmButton = {
                TextButton(onClick = {
                    pendingDelete = null
                    onDelete(target.id)
                }) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp, bottom = 0.dp)
    )
}

/** 顶部主卡片：在一起第 N 天 + 今天命中的里程碑 / 距离下一个里程碑的天数。 */
@Composable
private fun TogetherHeroCard(
    together: AnniversaryEntity?,
    isMine: Boolean,
    today: LocalDate,
    onDeleteRequest: () -> Unit
) {
    val start = remember(together?.date) { together?.date?.let { AnniversaryMath.parseDate(it) } }
    val status = if (start != null && today >= start) {
        remember(start, today) { MilestoneMath.status(start, today) }
    } else {
        null
    }
    val celebrating = !status?.today.isNullOrEmpty()
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(26.dp))
            .background(Brush.linearGradient(HERO_GRADIENT))
    ) {
        // 里程碑当天：柔光呼吸 + 爱心从卡片下方升起（播一次即停）
        if (celebrating) {
            MilestoneGlow(modifier = Modifier.matchParentSize())
            HeartCelebration(
                active = true,
                modifier = Modifier.matchParentSize(),
                falling = false
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "在一起",
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White.copy(alpha = 0.88f)
                )
                if (together != null && isMine) {
                    TextButton(onClick = onDeleteRequest) {
                        Text("重设", color = Color.White.copy(alpha = 0.82f), style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            if (together == null || start == null) {
                Text(
                    text = "还没有设置在一起的日子",
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White,
                    modifier = Modifier.padding(top = 4.dp)
                )
                Text(
                    text = "在下面选「在一起」添加起始日，这里会显示天数、满月、100 天和周年里程碑。",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.85f),
                    lineHeight = 20.sp,
                    modifier = Modifier.padding(top = 6.dp)
                )
            } else if (today < start) {
                val days = MilestoneMath.daysUntilTogether(start, today)
                Text(
                    text = "距离在一起还有 $days 天",
                    style = MaterialTheme.typography.headlineMedium,
                    color = Color.White,
                    modifier = Modifier.padding(top = 6.dp)
                )
                Text(
                    text = "${formatDate(start)} 起，我们一起数日子",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.82f),
                    modifier = Modifier.padding(top = 6.dp)
                )
            } else {
                val dayNumber = MilestoneMath.togetherDayNumber(start, today)
                Row(
                    verticalAlignment = Alignment.Bottom,
                    modifier = Modifier.padding(top = 2.dp)
                ) {
                    Text(
                        text = "第",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White.copy(alpha = 0.9f),
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                    Text(
                        text = "$dayNumber",
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 6.dp)
                    )
                    Text(
                        text = "天",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White.copy(alpha = 0.9f),
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                }
                val milestoneText = when {
                    status == null -> "每一天都值得记住"
                    status.today.isNotEmpty() ->
                        "今天就是「${status.today.joinToString(" · ") { it.label }}」"
                    status.upcoming != null -> {
                        val up = status.upcoming
                        "距离「${up.label}」还有 ${MilestoneMath.daysUntil(up.target, today)} 天"
                    }
                    else -> "每一天都值得记住"
                }
                Surface(
                    color = Color.White.copy(alpha = 0.18f),
                    shape = RoundedCornerShape(50)
                ) {
                    Text(
                        text = milestoneText,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White
                    )
                }
                Text(
                    text = "${formatDate(start)} 起 · 满月、100 天、520 天与周年会自动计算",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.78f),
                    modifier = Modifier.padding(top = 8.dp)
                )
            }
        }
    }
}

/** 里程碑当天的柔光呼吸层（只在当天组合，不常驻）。 */
@Composable
private fun MilestoneGlow(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "milestoneGlow")
    val alpha by transition.animateFloat(
        initialValue = 0.16f,
        targetValue = 0.42f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "milestoneGlowAlpha"
    )
    Box(
        modifier = modifier.background(
            Brush.radialGradient(
                colors = listOf(Color.White.copy(alpha = alpha), Color.Transparent)
            )
        )
    )
}

@Composable
private fun BirthdayCard(
    anniversary: AnniversaryEntity,
    isMine: Boolean,
    isForSelf: Boolean,
    partnerLabel: String,
    togetherStart: LocalDate?,
    today: LocalDate,
    onDeleteRequest: () -> Unit
) {
    val date = remember(anniversary.date) { AnniversaryMath.parseDate(anniversary.date) }
    val status = remember(date, today) { date?.let { AnniversaryMath.status(it, true, today) } }
    val ordinal = remember(date, togetherStart, status?.targetDate) {
        if (date == null || togetherStart == null || status == null || status.phase == AnniversaryPhase.PAST) {
            null
        } else {
            MilestoneMath.birthdayOrdinal(date, togetherStart, status.targetDate)
        }
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Box {
            HeartCelebration(
                active = status?.phase == AnniversaryPhase.TODAY,
                modifier = Modifier.matchParentSize(),
                falling = true,
                count = 12
            )
            Column(modifier = Modifier.padding(16.dp)) {
            CardHeader(
                title = anniversary.title,
                badgeText = if (isForSelf) "我" else partnerLabel,
                badgeSelf = isForSelf,
                canDelete = isMine,
                onDeleteRequest = onDeleteRequest
            )
            if (status != null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = status.headline(),
                    style = MaterialTheme.typography.headlineMedium,
                    color = if (status.phase == AnniversaryPhase.TODAY) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurface
                )
                if (ordinal != null) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = MilestoneMath.birthdayOrdinalNote(
                            forSelf = isForSelf,
                            ordinal = ordinal,
                            isToday = status.phase == AnniversaryPhase.TODAY
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "每年 ${date!!.monthValue} 月 ${date.dayOfMonth} 日",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (status.phase == AnniversaryPhase.TODAY) {
                        Tag(
                            "今天",
                            MaterialTheme.colorScheme.primaryContainer,
                            MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    } else {
                        Tag(
                            "下一次：${status.targetDate.monthValue} 月 ${status.targetDate.dayOfMonth} 日",
                            MaterialTheme.colorScheme.secondaryContainer,
                            MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }
            }
        }
    }
}

@Composable
private fun CountdownCard(
    anniversary: AnniversaryEntity,
    isMine: Boolean,
    today: LocalDate,
    onDeleteRequest: () -> Unit
) {
    val date = remember(anniversary.date) { AnniversaryMath.parseDate(anniversary.date) }
    val status = remember(date, today) { date?.let { AnniversaryMath.status(it, false, today) } }
    val achieved = status?.phase == AnniversaryPhase.PAST
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Box {
            HeartCelebration(
                active = status?.phase == AnniversaryPhase.TODAY,
                modifier = Modifier.matchParentSize(),
                falling = true,
                count = 10
            )
            Column(modifier = Modifier.padding(16.dp)) {
            CardHeader(
                title = anniversary.title,
                badgeText = if (isMine) "我" else "TA",
                badgeSelf = isMine,
                canDelete = isMine,
                onDeleteRequest = onDeleteRequest
            )
            if (status != null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = when {
                        status.phase == AnniversaryPhase.TODAY -> "就是今天"
                        achieved -> "已经过去 ${status.days} 天"
                        else -> "还有 ${status.days} 天"
                    },
                    style = MaterialTheme.typography.headlineMedium,
                    color = when {
                        status.phase == AnniversaryPhase.TODAY -> MaterialTheme.colorScheme.primary
                        achieved -> MaterialTheme.colorScheme.onSurfaceVariant
                        else -> MaterialTheme.colorScheme.onSurface
                    }
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = formatDate(date!!),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    when {
                        achieved -> Tag(
                            "已达成",
                            MaterialTheme.colorScheme.surfaceVariant,
                            MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        status.phase == AnniversaryPhase.TODAY -> Tag(
                            "约定的日子",
                            MaterialTheme.colorScheme.primaryContainer,
                            MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        else -> Tag(
                            "约定倒计时",
                            MaterialTheme.colorScheme.tertiaryContainer,
                            MaterialTheme.colorScheme.onTertiaryContainer
                        )
                    }
                }
            }
            }
        }
    }
}

@Composable
private fun OtherCard(
    anniversary: AnniversaryEntity,
    isMine: Boolean,
    today: LocalDate,
    onDeleteRequest: () -> Unit
) {
    val date = remember(anniversary.date) { AnniversaryMath.parseDate(anniversary.date) }
    val status = remember(date, anniversary.repeatYearly, today) {
        date?.let { AnniversaryMath.status(it, anniversary.repeatYearly, today) }
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Box {
            HeartCelebration(
                active = status?.phase == AnniversaryPhase.TODAY,
                modifier = Modifier.matchParentSize(),
                falling = true,
                count = 10
            )
            Column(modifier = Modifier.padding(16.dp)) {
            CardHeader(
                title = anniversary.title,
                badgeText = if (isMine) "我" else "TA",
                badgeSelf = isMine,
                canDelete = isMine,
                onDeleteRequest = onDeleteRequest
            )
            if (status != null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = status.headline(),
                    style = MaterialTheme.typography.headlineMedium,
                    color = if (status.phase == AnniversaryPhase.TODAY) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = formatDate(date!!),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Tag(
                        if (anniversary.repeatYearly) "每年重复" else "仅此一次",
                        if (anniversary.repeatYearly) MaterialTheme.colorScheme.secondaryContainer
                        else MaterialTheme.colorScheme.surfaceVariant,
                        if (anniversary.repeatYearly) MaterialTheme.colorScheme.onSecondaryContainer
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (anniversary.repeatYearly && status.phase != AnniversaryPhase.TODAY) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "下一次：${status.targetDate.year} 年 ${status.targetDate.monthValue} 月 ${status.targetDate.dayOfMonth} 日",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            }
        }
    }
}

@Composable
private fun CardHeader(
    title: String,
    badgeText: String,
    badgeSelf: Boolean,
    canDelete: Boolean,
    onDeleteRequest: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f)
        ) {
            Surface(
                color = if (badgeSelf) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.tertiaryContainer,
                shape = RoundedCornerShape(50)
            ) {
                Text(
                    text = badgeText,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (badgeSelf) MaterialTheme.colorScheme.onPrimaryContainer
                    else MaterialTheme.colorScheme.onTertiaryContainer
                )
            }
            Spacer(Modifier.size(8.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        if (canDelete) {
            TextButton(onClick = onDeleteRequest) {
                Text("删除", color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun Tag(text: String, container: Color, content: Color) {
    Surface(color = container, shape = RoundedCornerShape(50)) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelSmall,
            color = content
        )
    }
}

@Composable
private fun AnniversaryInputBar(
    state: AnniversaryUiState,
    partnerLabel: String,
    onTitleChange: (String) -> Unit,
    onDateChange: (String) -> Unit,
    onKindSelect: (String) -> Unit,
    onBirthdayForSelect: (String) -> Unit,
    onRepeatToggle: () -> Unit,
    onAdd: () -> Unit,
    onClose: () -> Unit
) {
    val titleHint = when (state.kind) {
        AnniversaryKind.TOGETHER -> "在一起的日子"
        AnniversaryKind.BIRTHDAY -> "名称，例如 生日"
        AnniversaryKind.COUNTDOWN -> "约定，例如 一起去旅行"
        else -> "名称，例如 第一次见面"
    }
    val dateHint = when (state.kind) {
        AnniversaryKind.TOGETHER -> "选择在一起的日子"
        AnniversaryKind.BIRTHDAY -> "选择生日"
        AnniversaryKind.COUNTDOWN -> "选择约定的日子"
        else -> "选择日期"
    }
    val today = rememberToday()
    var showDatePicker by remember { mutableStateOf(false) }
    val selectedDate = remember(state.date) { AnniversaryMath.parseDate(state.date) }
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 8.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            state.error?.let { error ->
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
                Spacer(Modifier.height(6.dp))
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "新增纪念日",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(onClick = onClose) {
                    Text("收起", style = MaterialTheme.typography.labelMedium)
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                KIND_PRESETS.forEach { (kind, label) ->
                    FilterChip(
                        selected = state.kind == kind,
                        onClick = { onKindSelect(kind) },
                        label = { Text(label, style = MaterialTheme.typography.labelMedium) },
                        shape = RoundedCornerShape(50),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    )
                }
            }
            if (state.kind == AnniversaryKind.BIRTHDAY) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "谁的生日",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FilterChip(
                        selected = state.birthdayFor == BirthdayFor.SELF,
                        onClick = { onBirthdayForSelect(BirthdayFor.SELF) },
                        label = { Text("我", style = MaterialTheme.typography.labelMedium) },
                        shape = RoundedCornerShape(50),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    )
                    FilterChip(
                        selected = state.birthdayFor != BirthdayFor.SELF,
                        onClick = { onBirthdayForSelect(BirthdayFor.PARTNER) },
                        label = { Text(partnerLabel, style = MaterialTheme.typography.labelMedium) },
                        shape = RoundedCornerShape(50),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = state.title,
                onValueChange = onTitleChange,
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text(titleHint) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                textStyle = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                // 日期不再手输：点开日历选择器，可选日期按纪念日类型限制（在一起/生日不晚于今天，倒计时不早于今天）
                Surface(
                    onClick = { showDatePicker = true },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = selectedDate?.let {
                                "${it.year}年${it.monthValue}月${it.dayOfMonth}日"
                            } ?: dateHint,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (selectedDate != null) MaterialTheme.colorScheme.onSurface
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "日历选择",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                if (state.kind == AnniversaryKind.OTHER) {
                    Spacer(Modifier.size(8.dp))
                    FilterChip(
                        selected = state.repeatYearly,
                        onClick = onRepeatToggle,
                        label = { Text("每年", style = MaterialTheme.typography.labelMedium) },
                        shape = RoundedCornerShape(50),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    )
                }
                Spacer(Modifier.size(8.dp))
                Button(
                    onClick = onAdd,
                    enabled = state.title.isNotBlank() && state.date.isNotBlank() && !state.saving,
                    modifier = Modifier.height(54.dp),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    if (state.saving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 2.dp
                        )
                    } else {
                        Text("保存")
                    }
                }
            }
        }
    }
    if (showDatePicker) {
        AnniversaryDatePickerDialog(
            kind = state.kind,
            initialDate = selectedDate ?: today,
            today = today,
            onDismiss = { showDatePicker = false },
            onConfirm = { picked ->
                showDatePicker = false
                onDateChange(picked.toString())
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AnniversaryDatePickerDialog(
    kind: String,
    initialDate: LocalDate,
    today: LocalDate,
    onDismiss: () -> Unit,
    onConfirm: (LocalDate) -> Unit
) {
    val selectableDates = remember(kind, today) {
        object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean =
                AnniversaryDateRule.isAllowed(kind, utcToLocalDate(utcTimeMillis), today)
        }
    }
    val datePickerState = rememberDatePickerState(
        initialSelectedDateMillis = localToUtcMillis(initialDate),
        yearRange = AnniversaryDateRule.yearRange(kind, today),
        selectableDates = selectableDates
    )
    val title = when (AnniversaryKind.normalize(kind)) {
        AnniversaryKind.TOGETHER -> "选择在一起的日子"
        AnniversaryKind.BIRTHDAY -> "选择生日"
        AnniversaryKind.COUNTDOWN -> "选择约定的日子"
        else -> "选择日期"
    }
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    val picked = datePickerState.selectedDateMillis?.let(::utcToLocalDate)
                    if (picked != null) onConfirm(picked) else onDismiss()
                },
                enabled = datePickerState.selectedDateMillis != null
            ) {
                Text("确定")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    ) {
        DatePicker(
            state = datePickerState,
            title = {
                Text(
                    text = title,
                    modifier = Modifier.padding(start = 24.dp, top = 16.dp),
                    style = MaterialTheme.typography.labelLarge
                )
            },
            showModeToggle = true
        )
    }
}

/** 日历选择器用 UTC 零点毫秒表示日期（与 Material3 DatePicker 约定一致）。 */
private fun localToUtcMillis(date: LocalDate): Long =
    date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

private fun utcToLocalDate(utcMillis: Long): LocalDate =
    Instant.ofEpochMilli(utcMillis).atZone(ZoneOffset.UTC).toLocalDate()

private fun formatDate(date: LocalDate): String =
    "%04d.%02d.%02d".format(date.year, date.monthValue, date.dayOfMonth)
