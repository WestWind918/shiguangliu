package com.eventflow.couple.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.eventflow.couple.R
import com.eventflow.couple.data.db.MemberProfileEntity
import com.eventflow.couple.data.db.SessionEntity
import com.eventflow.couple.data.db.WhisperEntity
import com.eventflow.couple.domain.WhisperPresets
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val PROFILE_HERO_GRADIENT = listOf(Color(0xFFB4634E), Color(0xFFD08A6E))
private val WHISPER_TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("M月d日 HH:mm")

private fun formatWhisperTime(millis: Long): String = try {
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(WHISPER_TIME_FMT)
} catch (_: Exception) {
    ""
}

private fun remainingText(diffMs: Long): String {
    if (diffMs <= 0L) return "现在"
    val minutes = diffMs / 60_000
    if (minutes < 1) return "不到 1 分钟"
    val hours = minutes / 60
    if (hours < 1) return "$minutes 分钟"
    val days = hours / 24
    if (days < 1) return "${hours} 小时 ${minutes % 60} 分"
    return "${days} 天 ${hours % 24} 小时"
}

/** 让「还有多久/到点可拆」随时间自动刷新（15 秒一跳）。 */
@Composable
private fun rememberNowTick(): Long {
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(15_000)
            now = System.currentTimeMillis()
        }
    }
    return now
}

/**
 * 「我的」页（M9）：个人名片（头像 + 背景图可换）+ 对 TA 的称呼（仅自己可见）
 * + 隐蔽的悄悄话入口 + 导出数据 / 退出登录。
 */
@Composable
fun ProfileScreen(
    session: SessionEntity,
    profiles: List<MemberProfileEntity>,
    whispers: List<WhisperEntity>,
    photoUrls: Map<String, String>,
    profileState: ProfileUiState,
    whisperState: WhisperUiState,
    exporting: Boolean,
    onUploadAvatar: (Uri) -> Unit,
    onUploadBackground: (Uri) -> Unit,
    onSaveNickname: (String) -> Unit,
    onPhotosNeeded: (List<String>) -> Unit,
    onPhotoExpired: (String) -> Unit,
    onRefreshWhispers: () -> Unit,
    onOpenWhisper: (String) -> Unit,
    onDeleteWhisper: (String) -> Unit,
    onExport: () -> Unit,
    onLogout: () -> Unit,
    onWhisperDraftChange: (String) -> Unit,
    onWhisperPresetSelect: (Int) -> Unit,
    onWhisperCustomDateChange: (String) -> Unit,
    onWhisperCustomTimeChange: (String) -> Unit,
    onWhisperPickPhoto: (Uri) -> Unit,
    onWhisperRemovePhoto: () -> Unit,
    onSubmitWhisper: () -> Unit,
    onResetWhisperForm: () -> Unit
) {
    val context = LocalContext.current
    val myUid = session.uid
    val me = profiles.firstOrNull { it.uid == myUid }
    val partnerNickname = session.partnerNickname
    val partnerLabel = partnerNickname.ifBlank { "TA" }
    val unopenedIncoming = whispers.count { it.authorUid != myUid && !it.opened }

    var showWhispers by rememberSaveable { mutableStateOf(false) }
    var showWriting by rememberSaveable { mutableStateOf(false) }
    var showNicknameDialog by remember { mutableStateOf(false) }
    var showLogoutConfirm by remember { mutableStateOf(false) }

    val avatarPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) onUploadAvatar(uri)
    }
    val backgroundPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) onUploadBackground(uri)
    }
    val whisperPhotoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) onWhisperPickPhoto(uri)
    }

    // 头像 / 名片背景 / 悄悄话图片的限时链接
    val neededIds = remember(profiles, whispers) {
        buildList {
            profiles.forEach {
                if (it.avatarFileId.isNotBlank()) add(it.avatarFileId)
                if (it.backgroundFileId.isNotBlank()) add(it.backgroundFileId)
            }
            whispers.forEach { if (it.photoFileId.isNotBlank()) add(it.photoFileId) }
        }.distinct()
    }
    LaunchedEffect(neededIds, photoUrls) {
        if (neededIds.isNotEmpty()) onPhotosNeeded(neededIds)
    }

    // 写悄悄话提交成功后（VM 重置表单）自动回到列表
    var wasSending by remember { mutableStateOf(false) }
    LaunchedEffect(whisperState.sending) {
        if (wasSending && !whisperState.sending && whisperState.draft.isEmpty() &&
            whisperState.error == null && whisperState.attachedFileId == null
        ) {
            showWriting = false
        }
        wasSending = whisperState.sending
    }

    BackHandler(enabled = showWhispers) {
        if (showWriting) {
            showWriting = false
            onResetWhisperForm()
        } else {
            showWhispers = false
        }
    }

    if (showWhispers) {
        WhisperScreen(
            session = session,
            whispers = whispers,
            photoUrls = photoUrls,
            state = whisperState,
            showWriting = showWriting,
            onBack = {
                if (showWriting) {
                    showWriting = false
                    onResetWhisperForm()
                } else {
                    showWhispers = false
                }
            },
            onStartWriting = {
                onResetWhisperForm()
                showWriting = true
            },
            onTitleChange = onWhisperDraftChange,
            onPresetSelect = onWhisperPresetSelect,
            onCustomDateChange = onWhisperCustomDateChange,
            onCustomTimeChange = onWhisperCustomTimeChange,
            onPickPhoto = {
                whisperPhotoPicker.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            },
            onRemovePhoto = onWhisperRemovePhoto,
            onSubmit = onSubmitWhisper,
            onOpen = onOpenWhisper,
            onDelete = onDeleteWhisper,
            onPhotoExpired = onPhotoExpired
        )
    } else {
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
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "我的",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "头像、名片与只属于你们的小角落",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
            ) {
                Spacer(Modifier.height(6.dp))
                // 个人名片：背景图 + 头像（点哪里都能换）
                val bgFileId = me?.backgroundFileId.orEmpty()
                val bgUrl = if (bgFileId.isBlank()) null else photoUrls[bgFileId]
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(200.dp)
                        .clip(RoundedCornerShape(26.dp))
                        .clickable {
                            if (!profileState.uploadingAvatar && !profileState.uploadingBackground) {
                                backgroundPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            }
                        }
                ) {
                    if (bgUrl != null) {
                        val request = remember(bgUrl, bgFileId) {
                            ImageRequest.Builder(context)
                                .data(bgUrl)
                                .memoryCacheKey("record-photo:$bgFileId")
                                .diskCacheKey("record-photo:$bgFileId")
                                .build()
                        }
                        AsyncImage(
                            model = request,
                            contentDescription = "名片背景",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                            onError = { onPhotoExpired(bgFileId) }
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Brush.linearGradient(PROFILE_HERO_GRADIENT))
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.Transparent, Color(0x77000000))
                                )
                            )
                    )
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(16.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(contentAlignment = Alignment.Center) {
                                MemberAvatar(
                                    fileId = me?.avatarFileId.orEmpty(),
                                    photoUrls = photoUrls,
                                    isMine = true,
                                    size = 64.dp,
                                    modifier = Modifier.clickable {
                                        if (!profileState.uploadingAvatar && !profileState.uploadingBackground) {
                                            avatarPicker.launch(
                                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                            )
                                        }
                                    },
                                    onPhotoExpired = onPhotoExpired
                                )
                                if (profileState.uploadingAvatar || profileState.uploadingBackground) {
                                    Box(
                                        modifier = Modifier
                                            .size(64.dp)
                                            .clip(CircleShape)
                                            .background(Color(0x66000000)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(20.dp),
                                            color = Color.White,
                                            strokeWidth = 2.dp
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.size(14.dp))
                            Column {
                                Text(
                                    text = "我",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White
                                )
                                Text(
                                    text = when {
                                        profileState.uploadingAvatar -> "头像上传中…"
                                        profileState.uploadingBackground -> "名片背景上传中…"
                                        else -> "点头像或背景，换一张"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.82f)
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))

                // 悄悄话入口：低调一行，带未拆数量小红点
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 1.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            showWhispers = true
                            showWriting = false
                            onRefreshWhispers()
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_mail),
                                contentDescription = "悄悄话",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(Modifier.size(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "悄悄话",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "想说的话先封着，到点才拆",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (unopenedIncoming > 0) {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.error)
                                    .padding(horizontal = 7.dp, vertical = 2.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = unopenedIncoming.toString(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onError
                                )
                            }
                            Spacer(Modifier.size(6.dp))
                        }
                        Text(
                            text = "›",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))

                // 称呼 / 导出 / 退出
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showNicknameDialog = true }
                                .padding(horizontal = 16.dp, vertical = 15.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "对 TA 的称呼",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "只有你自己能看到，对方看不到",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = if (partnerNickname.isBlank()) "未设置" else partnerNickname,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !exporting) { onExport() }
                                .padding(horizontal = 16.dp, vertical = 15.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "导出数据",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "把记录、纪念日与原图打包到系统下载目录（自己留档用）",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = if (exporting) "导出中…" else "导出",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showLogoutConfirm = true }
                                .padding(horizontal = 16.dp, vertical = 15.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "退出登录",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }

                Spacer(Modifier.height(24.dp))
            }
        }
    }

    if (showNicknameDialog) {
        var draft by remember { mutableStateOf(partnerNickname) }
        AlertDialog(
            onDismissRequest = { showNicknameDialog = false },
            title = { Text("我是怎么称呼 TA 的？") },
            text = {
                Column {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { if (it.length <= 16) draft = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("例如 宝宝（留空则默认显示 TA）") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp)
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "这个称呼只保存在你的账号里，对方看不到；时间线上 TA 的记录会显示这个称呼。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onSaveNickname(draft)
                    showNicknameDialog = false
                }) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { showNicknameDialog = false }) { Text("取消") }
            }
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
private fun WhisperScreen(
    session: SessionEntity,
    whispers: List<WhisperEntity>,
    photoUrls: Map<String, String>,
    state: WhisperUiState,
    showWriting: Boolean,
    onBack: () -> Unit,
    onStartWriting: () -> Unit,
    onTitleChange: (String) -> Unit,
    onPresetSelect: (Int) -> Unit,
    onCustomDateChange: (String) -> Unit,
    onCustomTimeChange: (String) -> Unit,
    onPickPhoto: () -> Unit,
    onRemovePhoto: () -> Unit,
    onSubmit: () -> Unit,
    onOpen: (String) -> Unit,
    onDelete: (String) -> Unit,
    onPhotoExpired: (String) -> Unit
) {
    val now = rememberNowTick()
    var pendingDelete by remember { mutableStateOf<WhisperEntity?>(null) }
    val incoming = whispers.filter { it.authorUid != session.uid }
    val mine = whispers.filter { it.authorUid == session.uid }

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
                    .padding(start = 8.dp, end = 12.dp, top = 6.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onBack) { Text("‹ 返回") }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (showWriting) "写一封悄悄话" else "悄悄话",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = if (showWriting) "到点前 TA 只能看到信封" else "写于那时的心事",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (!showWriting) {
                    TextButton(onClick = onStartWriting) { Text("写一封") }
                }
            }
        }

        if (showWriting) {
            WhisperWriteForm(
                state = state,
                onTitleChange = onTitleChange,
                onPresetSelect = onPresetSelect,
                onCustomDateChange = onCustomDateChange,
                onCustomTimeChange = onCustomTimeChange,
                onPickPhoto = onPickPhoto,
                onRemovePhoto = onRemovePhoto,
                onSubmit = onSubmit
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
            ) {
                Spacer(Modifier.height(6.dp))
                if (whispers.isEmpty()) {
                    Text(
                        text = "这里还没有悄悄话。\n有些话现在不方便说，就写下来封存，定个时间让 TA 那时候再拆。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        lineHeight = 23.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 28.dp)
                    )
                }
                if (incoming.isNotEmpty()) {
                    WhisperSectionTitle("TA 写给我的")
                    incoming.forEach { item ->
                        IncomingWhisperCard(
                            item = item,
                            now = now,
                            photoUrls = photoUrls,
                            opening = state.openingId == item.id,
                            onOpen = { onOpen(item.id) },
                            onPhotoExpired = onPhotoExpired
                        )
                        Spacer(Modifier.height(10.dp))
                    }
                }
                if (mine.isNotEmpty()) {
                    WhisperSectionTitle("我写下的")
                    mine.forEach { item ->
                        MyWhisperCard(
                            item = item,
                            photoUrls = photoUrls,
                            deleting = state.deletingId == item.id,
                            onDeleteRequest = { pendingDelete = item },
                            onPhotoExpired = onPhotoExpired
                        )
                        Spacer(Modifier.height(10.dp))
                    }
                }
                if (whispers.isNotEmpty()) {
                    Text(
                        text = "写完的时间会记在信封上；到点前正文和图片不会传到对方手机。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp, bottom = 24.dp)
                    )
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除这封悄悄话？") },
            text = { Text("写于 ${formatWhisperTime(target.createdAt)} 的悄悄话会从你们两个人的信箱里移除。") },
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
private fun WhisperSectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp, bottom = 8.dp)
    )
}

@Composable
private fun WhisperPhoto(
    fileId: String,
    photoUrls: Map<String, String>,
    onPhotoExpired: (String) -> Unit
) {
    val context = LocalContext.current
    val url = photoUrls[fileId]
    if (url != null) {
        val request = remember(url, fileId) {
            ImageRequest.Builder(context)
                .data(url)
                .memoryCacheKey("record-photo:$fileId")
                .diskCacheKey("record-photo:$fileId")
                .build()
        }
        AsyncImage(
            model = request,
            contentDescription = "悄悄话照片",
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 220.dp)
                .clip(RoundedCornerShape(14.dp)),
            contentScale = ContentScale.Crop,
            onError = { onPhotoExpired(fileId) }
        )
    } else {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(140.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
        }
    }
}

@Composable
private fun IncomingWhisperCard(
    item: WhisperEntity,
    now: Long,
    photoUrls: Map<String, String>,
    opening: Boolean,
    onOpen: () -> Unit,
    onPhotoExpired: (String) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 1.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            if (item.locked && !item.opened) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.secondaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_mail),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(Modifier.size(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "一封还没拆的悄悄话",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "写于 ${formatWhisperTime(item.createdAt)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                if (now >= item.unlockAt) {
                    Button(
                        onClick = onOpen,
                        enabled = !opening,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text(if (opening) "拆封中…" else "拆开看看")
                    }
                } else {
                    Text(
                        text = "还没到可以拆的时间（还有 ${remainingText(item.unlockAt - now)}）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "到 ${formatWhisperTime(item.unlockAt)} 之后才能拆开",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                Text(
                    text = "TA 写给你的悄悄话",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "写于 ${formatWhisperTime(item.createdAt)}" +
                        (item.openedAt?.let { " · 拆开于 ${formatWhisperTime(it)}" } ?: ""),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (item.content.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = item.content,
                        style = MaterialTheme.typography.bodyLarge,
                        lineHeight = 25.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                if (item.photoFileId.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    WhisperPhoto(item.photoFileId, photoUrls, onPhotoExpired)
                }
            }
        }
    }
}

@Composable
private fun MyWhisperCard(
    item: WhisperEntity,
    photoUrls: Map<String, String>,
    deleting: Boolean,
    onDeleteRequest: () -> Unit,
    onPhotoExpired: (String) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 1.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "写于 ${formatWhisperTime(item.createdAt)}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (item.openedAt != null) {
                            "TA 已拆阅 · ${formatWhisperTime(item.openedAt)}"
                        } else {
                            "TA 还没拆 · ${formatWhisperTime(item.unlockAt)} 之后可拆"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (item.openedAt != null) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(onClick = onDeleteRequest, enabled = !deleting) {
                    Text(
                        text = if (deleting) "删除中…" else "删除",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
            if (item.content.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = item.content,
                    style = MaterialTheme.typography.bodyMedium,
                    lineHeight = 23.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            if (item.photoFileId.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                WhisperPhoto(item.photoFileId, photoUrls, onPhotoExpired)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WhisperWriteForm(
    state: WhisperUiState,
    onTitleChange: (String) -> Unit,
    onPresetSelect: (Int) -> Unit,
    onCustomDateChange: (String) -> Unit,
    onCustomTimeChange: (String) -> Unit,
    onPickPhoto: () -> Unit,
    onRemovePhoto: () -> Unit,
    onSubmit: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = state.draft,
            onValueChange = onTitleChange,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 120.dp),
            placeholder = { Text("那时想跟你说，但没能直说的话…") },
            maxLines = 8,
            shape = RoundedCornerShape(18.dp),
            textStyle = MaterialTheme.typography.bodyMedium
        )
        Text(
            text = "${state.draft.length}/300",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp),
            textAlign = TextAlign.End
        )
        Spacer(Modifier.height(8.dp))
        if (state.attachedFileId != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                state.attachedPreviewUri?.let { uri ->
                    AsyncImage(
                        model = uri,
                        contentDescription = "待封存的照片",
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(12.dp)),
                        contentScale = ContentScale.Crop
                    )
                    Spacer(Modifier.size(10.dp))
                }
                Text(
                    text = "照片已添加，和悄悄话一起封存",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onRemovePhoto, enabled = !state.sending) {
                    Text("移除", style = MaterialTheme.typography.labelMedium)
                }
            }
        } else {
            TextButton(onClick = onPickPhoto, enabled = !state.attachingPhoto && !state.sending) {
                Text(
                    text = if (state.attachingPhoto) "照片上传中…" else "＋ 添加一张照片（可选）",
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = "什么时候才能拆开？",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(6.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WhisperPresets.labels.forEachIndexed { index, label ->
                FilterChip(
                    selected = state.preset == index,
                    onClick = { onPresetSelect(index) },
                    label = { Text(label, style = MaterialTheme.typography.labelMedium) },
                    shape = RoundedCornerShape(50),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                )
            }
        }
        if (state.preset == WhisperPresets.CUSTOM) {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = state.customDate,
                    onValueChange = onCustomDateChange,
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("2026-12-24") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    textStyle = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.size(8.dp))
                OutlinedTextField(
                    value = state.customTime,
                    onValueChange = onCustomTimeChange,
                    modifier = Modifier.width(98.dp),
                    placeholder = { Text("21:00") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    textStyle = MaterialTheme.typography.bodyMedium
                )
            }
            Text(
                text = "日期格式 YYYY-MM-DD，时间 HH:mm；必须是未来的时间",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
        state.error?.let { error ->
            Spacer(Modifier.height(8.dp))
            Text(
                text = error,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
        Spacer(Modifier.height(14.dp))
        Button(
            onClick = onSubmit,
            enabled = !state.sending && (state.draft.isNotBlank() || state.attachedFileId != null),
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp),
            shape = RoundedCornerShape(16.dp)
        ) {
            Text(if (state.sending) "封存中…" else "封存，到时间 TA 才能拆")
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = "会记下你此刻的写作时间；到点前，对方手机里只会有一封没拆的信封，正文和图片不会下发。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            lineHeight = 17.sp
        )
        Spacer(Modifier.height(28.dp))
    }
}
