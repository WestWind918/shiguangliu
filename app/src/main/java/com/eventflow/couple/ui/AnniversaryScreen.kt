package com.eventflow.couple.ui

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.eventflow.couple.data.db.AnniversaryEntity
import com.eventflow.couple.data.db.SessionEntity
import com.eventflow.couple.domain.AnniversaryMath
import com.eventflow.couple.domain.AnniversaryPhase
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharedFlow
import java.time.LocalDate
import java.time.ZonedDateTime

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnniversaryScreen(
    session: SessionEntity,
    anniversaries: List<AnniversaryEntity>,
    state: AnniversaryUiState,
    refreshing: Boolean,
    offlineNotice: String?,
    events: SharedFlow<String>,
    onRefresh: () -> Unit,
    onTitleChange: (String) -> Unit,
    onDateChange: (String) -> Unit,
    onRepeatToggle: () -> Unit,
    onAdd: () -> Unit,
    onDelete: (String) -> Unit,
    onBack: () -> Unit
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val today = rememberToday()
    var pendingDelete by remember { mutableStateOf<AnniversaryEntity?>(null) }

    LaunchedEffect(Unit) { onRefresh() }

    LaunchedEffect(events) {
        events.collect { message ->
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(message)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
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
                            text = "重要的日子，天数与倒计时",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(onClick = onBack) {
                        Text("返回时间线", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
        ) {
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
                    if (anniversaries.isEmpty()) {
                        item(key = "empty") {
                            EmptyAnniversaries(Modifier.fillParentMaxSize())
                        }
                    } else {
                        item(key = "header") {
                            Text(
                                text = "共 ${anniversaries.size} 个纪念日 · 过零点自动更新",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 2.dp)
                            )
                        }
                        items(anniversaries, key = { it.id }) { item ->
                            AnniversaryCard(
                                anniversary = item,
                                isMine = item.ownerUid == session.uid,
                                today = today,
                                onDeleteRequest = { pendingDelete = item }
                            )
                        }
                    }
                }
            }

            AnniversaryInputBar(
                state = state,
                onTitleChange = onTitleChange,
                onDateChange = onDateChange,
                onRepeatToggle = onRepeatToggle,
                onAdd = onAdd
            )
        }
    }

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除纪念日？") },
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

/** 跨零点自动刷新“今天”：回到前台时重算，并定时到下个本地零点（多等 0.5s 兜底）。 */
@Composable
private fun rememberToday(): LocalDate {
    val owner = LocalLifecycleOwner.current
    val today = remember { mutableStateOf(LocalDate.now()) }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                today.value = LocalDate.now()
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(AnniversaryMath.millisUntilNextMidnight(ZonedDateTime.now()) + 500L)
            today.value = LocalDate.now()
        }
    }
    return today.value
}

@Composable
private fun EmptyAnniversaries(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "·  ·  ·",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
            letterSpacing = 6.sp
        )
        Spacer(Modifier.height(14.dp))
        Text(
            text = "还没有纪念日",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "把在一起的日子、生日或下一次旅行加进来，\n底下会算出还有多少天",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            lineHeight = 22.sp
        )
    }
}

@Composable
private fun AnniversaryCard(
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
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        color = if (isMine) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.tertiaryContainer,
                        shape = RoundedCornerShape(50)
                    ) {
                        Text(
                            text = if (isMine) "我" else "TA",
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isMine) MaterialTheme.colorScheme.onPrimaryContainer
                            else MaterialTheme.colorScheme.onTertiaryContainer
                        )
                    }
                    Spacer(Modifier.size(8.dp))
                    Text(
                        text = anniversary.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                if (isMine) {
                    TextButton(onClick = onDeleteRequest) {
                        Text("删除", color = MaterialTheme.colorScheme.error)
                    }
                }
            }

            if (status != null) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = status.headline(),
                    style = MaterialTheme.typography.headlineMedium,
                    color = if (status.phase == AnniversaryPhase.TODAY) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                )
            }

            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = anniversary.date.replace("-", "."),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Surface(
                    color = if (anniversary.repeatYearly) MaterialTheme.colorScheme.secondaryContainer
                    else MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(50)
                ) {
                    Text(
                        text = if (anniversary.repeatYearly) "每年重复" else "仅此一次",
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (anniversary.repeatYearly) MaterialTheme.colorScheme.onSecondaryContainer
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            status?.let { st ->
                if (anniversary.repeatYearly && st.phase != AnniversaryPhase.TODAY) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "下一次：${st.targetDate.year} 年 ${st.targetDate.monthValue} 月 ${st.targetDate.dayOfMonth} 日",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else if (anniversary.repeatYearly) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "今年的这一天又到了",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun AnniversaryInputBar(
    state: AnniversaryUiState,
    onTitleChange: (String) -> Unit,
    onDateChange: (String) -> Unit,
    onRepeatToggle: () -> Unit,
    onAdd: () -> Unit
) {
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
            OutlinedTextField(
                value = state.title,
                onValueChange = onTitleChange,
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("纪念日名称，例如 在一起的日子") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                textStyle = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = state.date,
                    onValueChange = onDateChange,
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("2026-12-25") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    textStyle = MaterialTheme.typography.bodyMedium
                )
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
}
