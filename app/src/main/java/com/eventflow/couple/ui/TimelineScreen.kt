package com.eventflow.couple.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.eventflow.couple.data.db.RecordEntity
import com.eventflow.couple.data.db.RecordSyncState
import com.eventflow.couple.data.db.SessionEntity
import com.eventflow.couple.sync.parsePhotoIds
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

// 只保留 3 个高频情绪标签，避免输入栏占掉太多列表可视区域（历史记录里的旧情绪照常显示）
private val MOODS = listOf("甜甜", "想念", "委屈")
private val TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TimelineScreen(
    session: SessionEntity,
    records: List<RecordEntity>,
    state: TimelineUiState,
    pendingCount: Int,
    photoUrls: Map<String, String>,
    onRefresh: () -> Unit,
    onRetryPending: () -> Unit,
    onExport: () -> Unit,
    onDraftChange: (String) -> Unit,
    onMoodSelect: (String) -> Unit,
    onSend: () -> Unit,
    onLogout: () -> Unit,
    onPickPhoto: (Uri) -> Unit,
    onRemovePhoto: () -> Unit,
    onPhotosNeeded: (List<String>) -> Unit,
    onPhotoExpired: (String) -> Unit
) {
    var showLogoutConfirm by remember { mutableStateOf(false) }
    val photoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onPickPhoto(uri)
    }
    val recordPhotoIds = remember(records) {
        records.flatMap { parsePhotoIds(it.photoFileIdsJson) }.distinct()
    }
    LaunchedEffect(recordPhotoIds, photoUrls) {
        if (recordPhotoIds.isNotEmpty()) onPhotosNeeded(recordPhotoIds)
    }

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
                        text = "时光流",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "两个人的时间线",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onRefresh, enabled = !state.refreshing) {
                        Text(if (state.refreshing) "刷新中…" else "刷新")
                    }
                    TextButton(onClick = { showLogoutConfirm = true }) {
                        Text("退出", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        state.offlineNotice?.let { notice ->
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

            if (pendingCount > 0) {
                Surface(color = MaterialTheme.colorScheme.secondaryContainer) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 20.dp, end = 8.dp, top = 2.dp, bottom = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "有 $pendingCount 条记录待同步",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        TextButton(
                            onClick = onRetryPending,
                            enabled = !state.retrying
                        ) {
                            Text(
                                text = if (state.retrying) "同步中…" else "重试",
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                }
            }

            PullToRefreshBox(
                isRefreshing = state.refreshing,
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
                    item(key = "header") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "共 ${records.size} 条记录 · 下拉可刷新",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            TextButton(
                                onClick = onExport,
                                enabled = !state.exporting,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                            ) {
                                Text(
                                    text = if (state.exporting) "导出中…" else "导出",
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        }
                    }
                    if (records.isEmpty()) {
                        item(key = "empty") {
                            EmptyTimeline(Modifier.fillParentMaxSize())
                        }
                    } else {
                        items(records, key = { it.id }) { record ->
                            RecordCard(
                                record = record,
                                isMine = record.authorUid == session.uid,
                                photoUrls = photoUrls,
                                onPhotoExpired = onPhotoExpired
                            )
                        }
                    }
                }
            }

        InputBar(
            state = state,
            onDraftChange = onDraftChange,
            onMoodSelect = onMoodSelect,
            onSend = onSend,
            onPickPhotoClick = {
                photoPicker.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            },
            onRemovePhoto = onRemovePhoto
        )
    }

    if (showLogoutConfirm) {
        LogoutConfirmDialog(
            onConfirm = {
                showLogoutConfirm = false
                onLogout()
            },
            onDismiss = { showLogoutConfirm = false }
        )
    }
}

@Composable
private fun EmptyTimeline(modifier: Modifier = Modifier) {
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
            text = "还没有记录",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "写下第一件想记住的小事吧",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun RecordCard(
    record: RecordEntity,
    isMine: Boolean,
    photoUrls: Map<String, String>,
    onPhotoExpired: (String) -> Unit
) {
    val context = LocalContext.current
    val photoIds = remember(record.photoFileIdsJson) { parsePhotoIds(record.photoFileIdsJson) }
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
                        text = record.date.replace("-", "."),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (record.mood.isNotEmpty()) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(50)
                    ) {
                        Text(
                            text = record.mood,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }
            if (record.content.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = record.content,
                    style = MaterialTheme.typography.bodyLarge,
                    lineHeight = 25.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            if (photoIds.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    photoIds.forEach { fileId ->
                        val url = photoUrls[fileId]
                        if (url != null) {
                            // 签名 URL 每次刷新都变：用 fileId 作 Coil 缓存键，内存/磁盘缓存跨签名复用，
                            // 否则每次进 App 都是新 URL → 缓存 miss → 重新下载一遍。
                            key(fileId) {
                                val request = remember(url) {
                                    ImageRequest.Builder(context)
                                        .data(url)
                                        .memoryCacheKey("record-photo:$fileId")
                                        .diskCacheKey("record-photo:$fileId")
                                        .build()
                                }
                                AsyncImage(
                                    model = request,
                                    contentDescription = "记录照片",
                                    modifier = Modifier
                                        .size(150.dp)
                                        .clip(RoundedCornerShape(14.dp)),
                                    contentScale = ContentScale.Crop,
                                    // 签名链接约 2 分钟过期：加载失败自动重取新链接（VM 内 15s 节流）
                                    onError = { onPhotoExpired(fileId) }
                                )
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(150.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp
                                )
                            }
                        }
                    }
                }
            }
            if (record.updatedAt > 0 || record.syncState != RecordSyncState.SYNCED) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (record.updatedAt > 0) formatTime(record.updatedAt) else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline
                    )
                    if (record.syncState != RecordSyncState.SYNCED) {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(50)
                        ) {
                            Text(
                                text = if (record.syncState == RecordSyncState.PENDING) "同步中" else "待同步",
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InputBar(
    state: TimelineUiState,
    onDraftChange: (String) -> Unit,
    onMoodSelect: (String) -> Unit,
    onSend: () -> Unit,
    onPickPhotoClick: () -> Unit,
    onRemovePhoto: () -> Unit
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 情绪标签保留可换行（FlowRow），窄屏不裁切
                FlowRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MOODS.forEach { mood ->
                        val selected = state.mood == mood
                        FilterChip(
                            selected = selected,
                            onClick = { onMoodSelect(mood) },
                            label = { Text(mood, style = MaterialTheme.typography.labelMedium) },
                            shape = RoundedCornerShape(50),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        )
                    }
                }
                TextButton(
                    onClick = onPickPhotoClick,
                    enabled = !state.attachingPhoto && !state.sending
                ) {
                    Text(
                        text = if (state.attachingPhoto) "上传中…" else "＋照片",
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
            if (state.attachedFileId != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    state.attachedPreviewUri?.let { uri ->
                        AsyncImage(
                            model = uri,
                            contentDescription = "待发送照片",
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(10.dp)),
                            contentScale = ContentScale.Crop
                        )
                        Spacer(Modifier.size(8.dp))
                    }
                    Text(
                        text = "照片已添加，发送时一起记下",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onRemovePhoto, enabled = !state.sending) {
                        Text("移除", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                OutlinedTextField(
                    value = state.draft,
                    onValueChange = onDraftChange,
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("此刻想记住什么…") },
                    maxLines = 4,
                    shape = RoundedCornerShape(18.dp),
                    textStyle = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.size(8.dp))
                Button(
                    onClick = onSend,
                    enabled = (state.draft.isNotBlank() || state.attachedFileId != null) && !state.sending,
                    modifier = Modifier.height(54.dp),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    if (state.sending) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 2.dp
                        )
                    } else {
                        Text("记录")
                    }
                }
            }
        }
    }
}

private fun formatTime(millis: Long): String {
    return try {
        Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(TIME_FORMATTER)
    } catch (_: Exception) {
        ""
    }
}
