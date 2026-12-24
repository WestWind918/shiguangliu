package com.eventflow.couple.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.eventflow.couple.R
import com.eventflow.couple.data.db.CommentEntity
import com.eventflow.couple.data.db.CommentKind
import com.eventflow.couple.data.db.MemberProfileEntity
import com.eventflow.couple.data.db.RecordEntity
import com.eventflow.couple.data.db.RecordSyncState
import com.eventflow.couple.data.db.SessionEntity
import com.eventflow.couple.domain.OnThisDay
import com.eventflow.couple.domain.Reactions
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
    profiles: List<MemberProfileEntity>,
    comments: List<CommentEntity>,
    partnerNickname: String,
    state: TimelineUiState,
    pendingCount: Int,
    photoUrls: Map<String, String>,
    onRefresh: () -> Unit,
    onRetryPending: () -> Unit,
    onDraftChange: (String) -> Unit,
    onMoodSelect: (String) -> Unit,
    onSend: () -> Unit,
    onPickPhoto: (Uri) -> Unit,
    onRemovePhoto: () -> Unit,
    onToggleComposer: () -> Unit,
    onPhotosNeeded: (List<String>) -> Unit,
    onPhotoExpired: (String) -> Unit,
    onEditRecord: (RecordEntity) -> Unit,
    onUpdateEditDraft: (String) -> Unit,
    onUpdateEditMood: (String) -> Unit,
    onSaveEditRecord: () -> Unit,
    onCancelEditRecord: () -> Unit,
    onDeleteRecord: (String) -> Unit,
    onToggleEmoji: (RecordEntity, String) -> Unit,
    onOpenComments: (RecordEntity) -> Unit,
    onCommentDraftChange: (String) -> Unit,
    onSendComment: () -> Unit,
    onCloseComments: () -> Unit,
    onDeleteComment: (String) -> Unit
) {
    val profileByUid = remember(profiles) { profiles.associateBy { it.uid } }
    val commentsByRecord = remember(comments) {
        comments.filter { !it.deleted }.sortedBy { it.createdAt }.groupBy { it.recordId }
    }
    var pendingDelete by remember { mutableStateOf<RecordEntity?>(null) }
    // 点击记录照片 / 那年今日缩略图后全屏查看
    var viewerPhoto by remember { mutableStateOf<String?>(null) }
    val today = rememberToday()
    // 那年今日：往年同月同日写下的记录（纯本地 Room 推导，不联网）
    val onThisDay = remember(records, today) {
        OnThisDay.matches(
            items = records.filter { !it.deleted && it.syncState == RecordSyncState.SYNCED },
            today = today,
            dateOf = { it.date }
        )
    }
    val photoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onPickPhoto(uri)
    }
    val recordPhotoIds = remember(records) {
        records.flatMap { parsePhotoIds(it.photoFileIdsJson) }.distinct()
    }
    // 记录照片 + 两位成员的头像都要换签名链接（头像在时间线卡片上展示）
    val avatarFileIds = remember(profiles) {
        profiles.map { it.avatarFileId }.filter { it.isNotBlank() }
    }
    LaunchedEffect(recordPhotoIds, avatarFileIds, photoUrls) {
        val needed = (recordPhotoIds + avatarFileIds).filter { it.isNotBlank() }.distinct()
        if (needed.isNotEmpty()) onPhotosNeeded(needed)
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
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onRefresh, enabled = !state.refreshing) {
                        Text(if (state.refreshing) "刷新中…" else "刷新")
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
                    contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item(key = "header") {
                        Text(
                            text = "共 ${records.size} 条记录",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 2.dp)
                        )
                    }
                    if (onThisDay.isNotEmpty()) {
                        item(key = "on-this-day") {
                            OnThisDayCard(
                                matches = onThisDay,
                                session = session,
                                partnerNickname = partnerNickname,
                                profiles = profiles,
                                photoUrls = photoUrls,
                                onPhotoExpired = onPhotoExpired,
                                onOpenPhoto = { viewerPhoto = it }
                            )
                        }
                    }
                    if (records.isEmpty()) {
                        item(key = "empty") {
                            EmptyTimeline(Modifier.fillParentMaxSize())
                        }
                    } else {
                        items(records, key = { it.id }) { record ->
                            val mine = record.authorUid == session.uid
                            RecordCard(
                                record = record,
                                isMine = mine,
                                myUid = session.uid,
                                authorName = if (mine) "我" else partnerNickname.ifBlank { "TA" },
                                partnerNickname = partnerNickname,
                                avatarFileId = profileByUid[record.authorUid]?.avatarFileId.orEmpty(),
                                photoUrls = photoUrls,
                                comments = commentsByRecord[record.id].orEmpty(),
                                reacting = state.reactingRecordId == record.id,
                                deletingCommentId = state.deletingCommentId,
                                onPhotoExpired = onPhotoExpired,
                                onOpenPhoto = { viewerPhoto = it },
                                deleting = state.deletingRecordId == record.id,
                                onEdit = { onEditRecord(record) },
                                onDeleteRequest = { pendingDelete = record },
                                onToggleEmoji = { emoji -> onToggleEmoji(record, emoji) },
                                onOpenComments = { onOpenComments(record) },
                                onDeleteComment = onDeleteComment,
                                modifier = Modifier.animateItem()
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
            onRemovePhoto = onRemovePhoto,
            onToggle = onToggleComposer
        )
    }

    val editing = state.editingId?.let { id -> records.firstOrNull { it.id == id } }
    if (state.editingId != null && editing != null) {
        val hasPhoto = parsePhotoIds(editing.photoFileIdsJson).isNotEmpty()
        AlertDialog(
            onDismissRequest = { if (!state.editSaving) onCancelEditRecord() },
            title = { Text("编辑记录") },
            text = {
                Column {
                    OutlinedTextField(
                        value = state.editDraft,
                        onValueChange = onUpdateEditDraft,
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("想补充或修改的话…") },
                        maxLines = 6,
                        enabled = !state.editSaving,
                        shape = RoundedCornerShape(14.dp),
                        textStyle = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "心情",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(4.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MOODS.forEach { mood ->
                            FilterChip(
                                selected = state.editMood == mood,
                                onClick = { onUpdateEditMood(mood) },
                                label = { Text(mood, style = MaterialTheme.typography.labelMedium) },
                                shape = RoundedCornerShape(50),
                                enabled = !state.editSaving,
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            )
                        }
                    }
                    if (hasPhoto) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "编辑时保留原照片",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    state.editError?.let { err ->
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = onSaveEditRecord,
                    enabled = !state.editSaving
                ) {
                    Text(if (state.editSaving) "保存中…" else "保存")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = onCancelEditRecord,
                    enabled = !state.editSaving
                ) { Text("取消") }
            }
        )
    }

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除这条记录？") },
            text = { Text("删除后你们两个人的时间线里都看不到这条记录了，也无法恢复。") },
            confirmButton = {
                TextButton(onClick = {
                    val id = target.id
                    pendingDelete = null
                    onDeleteRecord(id)
                }) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("取消") }
            }
        )
    }

    viewerPhoto?.let { photoId ->
        PhotoViewerDialog(
            fileId = photoId,
            url = photoUrls[photoId],
            onDismiss = { viewerPhoto = null },
            onPhotoExpired = onPhotoExpired
        )
    }

    // v4.5 评论底部面板：帖子上只露最新 1 条，完整列表与输入框在这里
    val commentTarget = state.commentRecordId?.let { id -> records.firstOrNull { it.id == id } }
    if (commentTarget != null) {
        CommentSheet(
            record = commentTarget,
            recordMine = commentTarget.authorUid == session.uid,
            partnerNickname = partnerNickname,
            comments = commentsByRecord[commentTarget.id].orEmpty(),
            myUid = session.uid,
            draft = state.commentDraft,
            sending = state.commentSending,
            error = state.commentError,
            deletingId = state.deletingCommentId,
            onDraftChange = onCommentDraftChange,
            onSend = onSendComment,
            onDelete = onDeleteComment,
            onDismiss = onCloseComments
        )
    }
}

/**
 * 那年今日：把往年同月同日写下的记录摘出来放在时间线最上面（最多 3 条，按年份由近到远）。
 * 纯展示卡片，不提供编辑/删除，照片走统一 fileId 缓存键。
 */
@Composable
private fun OnThisDayCard(
    matches: List<OnThisDay.Match<RecordEntity>>,
    session: SessionEntity,
    partnerNickname: String,
    profiles: List<MemberProfileEntity>,
    photoUrls: Map<String, String>,
    onPhotoExpired: (String) -> Unit,
    onOpenPhoto: (String) -> Unit
) {
    val context = LocalContext.current
    val profileByUid = remember(profiles) { profiles.associateBy { it.uid } }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f)
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "那年今日",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = if (matches.size == 1) {
                        "${matches.first().yearsAgo} 年前的今天"
                    } else {
                        "往年今天的回忆"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
            matches.forEachIndexed { index, match ->
                if (index > 0) {
                    Spacer(Modifier.height(10.dp))
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)
                    )
                }
                val record = match.item
                val mine = record.authorUid == session.uid
                val photoIds = remember(record.photoFileIdsJson) { parsePhotoIds(record.photoFileIdsJson) }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    MemberAvatar(
                        fileId = profileByUid[record.authorUid]?.avatarFileId.orEmpty(),
                        photoUrls = photoUrls,
                        isMine = mine,
                        size = 26.dp,
                        onPhotoExpired = onPhotoExpired
                    )
                    Spacer(Modifier.size(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${match.year} 年 ${record.date.drop(5).replace("-", ".")} · " +
                                (if (mine) "我" else partnerNickname.ifBlank { "TA" }),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                        )
                        if (record.content.isNotEmpty()) {
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = record.content,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    val firstPhoto = photoIds.firstOrNull()
                    val photoUrl = firstPhoto?.let { photoUrls[it] }
                    if (firstPhoto != null && photoUrl != null) {
                        Spacer(Modifier.size(8.dp))
                        val request = remember(photoUrl, firstPhoto) {
                            ImageRequest.Builder(context)
                                .data(photoUrl)
                                .memoryCacheKey("record-photo:$firstPhoto")
                                .diskCacheKey("record-photo:$firstPhoto")
                                .crossfade(220)
                                .build()
                        }
                        AsyncImage(
                            model = request,
                            contentDescription = "那年今日的照片",
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onOpenPhoto(firstPhoto) },
                            contentScale = ContentScale.Crop,
                            onError = { onPhotoExpired(firstPhoto) }
                        )
                    }
                }
            }
        }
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecordCard(
    record: RecordEntity,
    isMine: Boolean,
    myUid: String,
    authorName: String,
    partnerNickname: String,
    avatarFileId: String,
    photoUrls: Map<String, String>,
    comments: List<CommentEntity>,
    reacting: Boolean,
    deletingCommentId: String?,
    onPhotoExpired: (String) -> Unit,
    onOpenPhoto: (String) -> Unit,
    deleting: Boolean,
    onEdit: () -> Unit,
    onDeleteRequest: () -> Unit,
    onToggleEmoji: (String) -> Unit,
    onOpenComments: () -> Unit,
    onDeleteComment: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val photoIds = remember(record.photoFileIdsJson) { parsePhotoIds(record.photoFileIdsJson) }
    val canRespond = record.syncState == RecordSyncState.SYNCED
    val textComments = remember(comments) { comments.filter { it.kind == CommentKind.TEXT && !it.deleted && it.content.isNotEmpty() } }
    val emojiComments = remember(comments) { comments.filter { it.kind == CommentKind.EMOJI && !it.deleted && it.emoji.isNotEmpty() } }
    val myEmoji = emojiComments.firstOrNull { it.authorUid == myUid }?.emoji
    val reactionGroups = remember(emojiComments) {
        Reactions.EMOJIS.mapNotNull { emoji ->
            val count = emojiComments.count { it.emoji == emoji }
            if (count > 0) emoji to count else null
        }
    }
    // 点右下角「☺ 表情」展开 6×2 表情条，选一个即提交并收起（v4.6 去掉长按）
    var reactionBarOpen by remember(record.id) { mutableStateOf(false) }
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // M9：作者标识 = 头像 + 称呼（本人「我」，对方用我给他设的称呼，未设默认「TA」）
                    MemberAvatar(
                        fileId = avatarFileId,
                        photoUrls = photoUrls,
                        isMine = isMine,
                        size = 24.dp,
                        onPhotoExpired = onPhotoExpired
                    )
                    Spacer(Modifier.size(6.dp))
                    Text(
                        text = authorName,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isMine) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.tertiary
                    )
                    Spacer(Modifier.size(6.dp))
                    Text(
                        text = record.date.replace("-", "."),
                        style = MaterialTheme.typography.labelSmall,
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
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }
            if (record.content.isNotEmpty()) {
                Spacer(Modifier.height(7.dp))
                Text(
                    text = record.content,
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp, lineHeight = 21.sp),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            if (photoIds.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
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
                                        .crossfade(220)
                                        .build()
                                }
                                AsyncImage(
                                    model = request,
                                    contentDescription = "记录照片",
                                    modifier = Modifier
                                        .size(150.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .clickable { onOpenPhoto(fileId) },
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
            // v4.5 轻回应：已有的表情汇总 +「表情 / 评论 N」入口 + 点开的表情条 + 评论摘录
            if (canRespond) {
                Spacer(Modifier.height(8.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        reactionGroups.forEach { (emoji, count) ->
                            val mine = myEmoji == emoji
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = if (mine) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .clickable(enabled = !reacting) { onToggleEmoji(emoji) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(text = emoji, fontSize = 13.sp)
                                    if (count > 1) {
                                        Spacer(Modifier.size(3.dp))
                                        Text(
                                            text = count.toString(),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = if (mine) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (mine) MaterialTheme.colorScheme.onPrimaryContainer
                                            else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                    ReactionPill(
                        text = "☺ 表情",
                        highlighted = reactionBarOpen,
                        onClick = { if (!reacting) reactionBarOpen = !reactionBarOpen }
                    )
                    Spacer(Modifier.size(8.dp))
                    ReactionPill(
                        text = if (textComments.isNotEmpty()) "评论 ${textComments.size}" else "评论",
                        highlighted = false,
                        onClick = onOpenComments
                    )
                }
                AnimatedVisibility(
                    visible = reactionBarOpen,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f)
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp)) {
                            Reactions.EMOJIS.chunked(6).forEachIndexed { index, rowEmojis ->
                                if (index > 0) Spacer(Modifier.height(4.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceEvenly,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    rowEmojis.forEach { emoji ->
                                        val selected = myEmoji == emoji
                                        Box(
                                            modifier = Modifier
                                                .size(42.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    if (selected) MaterialTheme.colorScheme.primaryContainer
                                                    else Color.Transparent
                                                )
                                                .clickable(enabled = !reacting) {
                                                    onToggleEmoji(emoji)
                                                    reactionBarOpen = false
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(text = emoji, fontSize = 22.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (textComments.isNotEmpty()) {
                    // v4.6 卡片上只露最新 1 条评论，减少占高；更多走「查看全部」
                    val latest = textComments.last()
                    Spacer(Modifier.height(6.dp))
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.38f)
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            CommentLine(
                                comment = latest,
                                isMine = latest.authorUid == myUid,
                                partnerNickname = partnerNickname,
                                deleting = deletingCommentId == latest.id,
                                onDelete = { onDeleteComment(latest.id) }
                            )
                            if (textComments.size > 1) {
                                Text(
                                    text = "查看全部 ${textComments.size} 条评论",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.clickable(onClick = onOpenComments)
                                )
                            }
                        }
                    }
                }
            }
            if (record.updatedAt > 0 || record.syncState != RecordSyncState.SYNCED) {
                Spacer(Modifier.height(6.dp))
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
                    Row(verticalAlignment = Alignment.CenterVertically) {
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
                        // 仅本人创建的已同步记录可编辑/删除（服务端同样只放行作者）
                        if (isMine && record.syncState == RecordSyncState.SYNCED) {
                            Text(
                                text = "编辑",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .clickable(enabled = !deleting, onClick = onEdit)
                                    .padding(start = 10.dp, top = 4.dp, bottom = 4.dp)
                            )
                            Text(
                                text = if (deleting) "删除中…" else "删除",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier
                                    .clickable(enabled = !deleting, onClick = onDeleteRequest)
                                    .padding(start = 12.dp, top = 4.dp, bottom = 4.dp, end = 2.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 卡片上的轻量回应入口胶囊（表情 / 评论 N）。 */
@Composable
private fun ReactionPill(text: String, highlighted: Boolean, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(50),
        color = if (highlighted) MaterialTheme.colorScheme.primaryContainer
        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .clickable(onClick = onClick)
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelSmall,
            color = if (highlighted) MaterialTheme.colorScheme.onPrimaryContainer
            else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** 一条评论：称呼（着色）+ 正文（比原帖小一号、用次要色，整体更淡）+ 本人可删。 */
@Composable
private fun CommentLine(
    comment: CommentEntity,
    isMine: Boolean,
    partnerNickname: String,
    deleting: Boolean,
    onDelete: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = if (isMine) "我" else partnerNickname.ifBlank { "TA" },
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = if (isMine) MaterialTheme.colorScheme.primary.copy(alpha = 0.9f)
            else MaterialTheme.colorScheme.tertiary.copy(alpha = 0.9f),
            modifier = Modifier.padding(top = 1.dp)
        )
        Spacer(Modifier.size(6.dp))
        Text(
            text = comment.content,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            lineHeight = 17.sp,
            modifier = Modifier.weight(1f)
        )
        if (isMine) {
            Text(
                text = if (deleting) "删除中" else "删除",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.outline,
                modifier = Modifier
                    .padding(start = 8.dp, top = 1.dp)
                    .clickable(enabled = !deleting, onClick = onDelete)
            )
        }
    }
}

/** 评论底部面板：完整评论列表（≤50 字）+ 输入框，发送后留在面板里看结果。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CommentSheet(
    record: RecordEntity,
    recordMine: Boolean,
    partnerNickname: String,
    comments: List<CommentEntity>,
    myUid: String,
    draft: String,
    sending: Boolean,
    error: String?,
    deletingId: String?,
    onDraftChange: (String) -> Unit,
    onSend: () -> Unit,
    onDelete: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val textComments = remember(comments) { comments.filter { it.kind == CommentKind.TEXT && !it.deleted && it.content.isNotEmpty() } }
    ModalBottomSheet(
        onDismissRequest = { if (!sending) onDismiss() },
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "评论",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (textComments.isNotEmpty()) {
                    Spacer(Modifier.size(6.dp))
                    Text(
                        text = textComments.size.toString(),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = buildString {
                    append(if (recordMine) "我的记录" else partnerNickname.ifBlank { "TA" } + "的记录")
                    val excerpt = record.content.trim().replace('\n', ' ')
                    if (excerpt.isNotEmpty()) append(" · ").append(excerpt)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(12.dp))

            if (textComments.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(92.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "还没有评论",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 280.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(textComments, key = { it.id }) { comment ->
                        CommentLine(
                            comment = comment,
                            isMine = comment.authorUid == myUid,
                            partnerNickname = partnerNickname,
                            deleting = deletingId == comment.id,
                            onDelete = { onDelete(comment.id) }
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (error != null) {
                    Text(
                        text = error,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
                Text(
                    text = "${draft.length}/${Reactions.MAX_COMMENT_LEN}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (draft.length >= Reactions.MAX_COMMENT_LEN) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                )
            }
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                CompactInputField(
                    value = draft,
                    onValueChange = onDraftChange,
                    placeholder = "说点什么…",
                    modifier = Modifier.weight(1f),
                    maxLines = 3,
                    enabled = !sending
                )
                Spacer(Modifier.size(8.dp))
                Button(
                    onClick = onSend,
                    enabled = draft.isNotBlank() && !sending,
                    modifier = Modifier.height(46.dp),
                    shape = RoundedCornerShape(16.dp),
                    contentPadding = PaddingValues(horizontal = 18.dp)
                ) {
                    if (sending) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 2.dp
                        )
                    } else {
                        Text("发送")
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
    onRemovePhoto: () -> Unit,
    onToggle: () -> Unit
) {
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val arrowRotation by animateFloatAsState(
        targetValue = if (state.composerOpen) 180f else 0f,
        animationSpec = tween(durationMillis = 220),
        label = "composerArrow"
    )
    val collapsed = !state.composerOpen
    val handleText = when {
        collapsed && state.attachingPhoto && state.uploadRetrying -> "网络拥挤，重试中…"
        collapsed && state.attachingPhoto -> "上传中…"
        collapsed && state.sending -> "记录中…"
        else -> null
    }
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 8.dp,
        shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // v4.6 通栏把手：收起时只露这一条「向上箭头」，点一下展开、再点收回
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(36.dp)
                    .clickable {
                        if (state.composerOpen) {
                            focusManager.clearFocus()
                            keyboard?.hide()
                        }
                        onToggle()
                    }
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (handleText != null) {
                    Text(
                        text = handleText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.size(6.dp))
                } else if (collapsed && (state.draft.isNotBlank() || state.attachedFileId != null)) {
                    // 收起时还有未发送的草稿 / 已加照片：给个主色小圆点提示
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                    )
                    Spacer(Modifier.size(6.dp))
                }
                Icon(
                    painter = painterResource(R.drawable.ic_chevron_up),
                    contentDescription = if (state.composerOpen) "收起记录框" else "展开记录框",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .size(22.dp)
                        .rotate(arrowRotation)
                )
            }
            AnimatedVisibility(
                visible = state.composerOpen,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // 情绪标签收成小胶囊，窄屏可换行（FlowRow）
                        FlowRow(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            MOODS.forEach { mood ->
                                MoodPill(
                                    text = mood,
                                    selected = state.mood == mood,
                                    onClick = { onMoodSelect(mood) }
                                )
                            }
                        }
                        PhotoPill(
                            text = when {
                                state.attachingPhoto && state.uploadRetrying -> "网络拥挤，重试中…"
                                state.attachingPhoto -> "上传中…"
                                else -> "＋照片"
                            },
                            enabled = !state.attachingPhoto && !state.sending,
                            onClick = onPickPhotoClick
                        )
                    }
                    if (state.attachedFileId != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            state.attachedPreviewUri?.let { uri ->
                                AsyncImage(
                                    model = uri,
                                    contentDescription = "待发送照片",
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(RoundedCornerShape(8.dp)),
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
                            TextButton(
                                onClick = onRemovePhoto,
                                enabled = !state.sending,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.height(28.dp)
                            ) {
                                Text("移除", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.Bottom) {
                        CompactInputField(
                            value = state.draft,
                            onValueChange = onDraftChange,
                            placeholder = "此刻想记住什么…",
                            modifier = Modifier.weight(1f),
                            maxLines = 3,
                            enabled = !state.sending
                        )
                        Spacer(Modifier.size(8.dp))
                        Button(
                            onClick = onSend,
                            enabled = (state.draft.isNotBlank() || state.attachedFileId != null) && !state.sending,
                            modifier = Modifier.height(46.dp),
                            shape = RoundedCornerShape(16.dp),
                            contentPadding = PaddingValues(horizontal = 18.dp)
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
    }
}

/** 记录栏的情绪小胶囊（v4.6 紧凑版，替代 Material FilterChip 的多余留白）。 */
@Composable
private fun MoodPill(text: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Surface(
        shape = shape,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer
        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        modifier = Modifier
            .clip(shape)
            .clickable(onClick = onClick)
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
            else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** 记录栏的照片入口小胶囊（保留「上传中… / 网络拥挤，重试中…」状态文案）。 */
@Composable
private fun PhotoPill(text: String, enabled: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Surface(
        shape = shape,
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = if (enabled) 0.75f else 0.4f),
        modifier = Modifier
            .clip(shape)
            .clickable(enabled = enabled, onClick = onClick)
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = if (enabled) 1f else 0.6f)
        )
    }
}

/** 紧凑输入框（v4.6）：最小高度 44dp、最多 maxLines 行自动长高，聚焦时描边变主色。 */
@Composable
private fun CompactInputField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    maxLines: Int = 3,
    enabled: Boolean = true
) {
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val shape = RoundedCornerShape(15.dp)
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        enabled = enabled,
        maxLines = maxLines,
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        interactionSource = interactionSource,
        modifier = modifier,
        decorationBox = { innerTextField ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp)
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.32f), shape)
                    .border(
                        width = 1.dp,
                        color = if (focused) MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
                        else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                        shape = shape
                    )
                    .padding(horizontal = 13.dp, vertical = 10.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                innerTextField()
            }
        }
    )
}

private fun formatTime(millis: Long): String {
    return try {
        Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(TIME_FORMATTER)
    } catch (_: Exception) {
        ""
    }
}
