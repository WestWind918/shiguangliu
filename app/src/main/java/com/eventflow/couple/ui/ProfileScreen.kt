package com.eventflow.couple.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.offset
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
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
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
 * 「我的」页（M9，v2.6 改版）：封面名片占上半屏并顶到状态栏，
 * 头像 / 背景先框选裁剪再上传；「对 TA 的称呼」（仅自己可见）+ 导出 / 退出；
 * 悄悄话收成右下角悬浮信封按钮，对方写了还没拆时在信封右上角挂一颗红心。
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
    onUploadAvatar: (Bitmap) -> Unit,
    onUploadBackground: (Bitmap) -> Unit,
    onSaveNickname: (String) -> Unit,
    onSaveFigure: (String, Int) -> Unit,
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
    onWhisperPickPhoto: (android.net.Uri) -> Unit,
    onWhisperRemovePhoto: () -> Unit,
    onSubmitWhisper: () -> Unit,
    onResetWhisperForm: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var notifGranted by remember { mutableStateOf(UiPrefs.hasNotificationPermission(context)) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                notifGranted = UiPrefs.hasNotificationPermission(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val myUid = session.uid
    val me = profiles.firstOrNull { it.uid == myUid }
    val partnerNickname = session.partnerNickname
    val unopenedIncoming = whispers.count { it.authorUid != myUid && !it.opened && !it.deleted }

    var showWhispers by rememberSaveable { mutableStateOf(false) }
    var showWriting by rememberSaveable { mutableStateOf(false) }
    var showNicknameDialog by remember { mutableStateOf(false) }
    var showFigureDialog by remember { mutableStateOf(false) }
    var showLogoutConfirm by remember { mutableStateOf(false) }
    var showLegal by remember { mutableStateOf(false) }
    var cropRequest by remember { mutableStateOf<CropRequest?>(null) }

    val configuration = LocalConfiguration.current
    val coverHeightDp = configuration.screenHeightDp * 0.5f
    val coverAspect = configuration.screenWidthDp.toFloat() / coverHeightDp.coerceAtLeast(1f)

    val avatarPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) cropRequest = CropRequest(uri, aspect = 1f, avatar = true)
    }
    val backgroundPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) cropRequest = CropRequest(uri, aspect = coverAspect, avatar = false)
    }
    val whisperPhotoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) onWhisperPickPhoto(uri)
    }

    cropRequest?.let { req ->
        ImageCropDialog(
            request = req,
            onCancel = { cropRequest = null },
            onDone = { cropped ->
                cropRequest = null
                if (req.avatar) onUploadAvatar(cropped) else onUploadBackground(cropped)
            }
        )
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
        val bgFileId = me?.backgroundFileId.orEmpty()
        val bgUrl = if (bgFileId.isBlank()) null else photoUrls[bgFileId]
        val hasAvatar = !me?.avatarFileId.isNullOrBlank()
        val hasBackground = bgFileId.isNotBlank()
        val uploadingAny = profileState.uploadingAvatar || profileState.uploadingBackground

        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .imePadding()
                    .verticalScroll(rememberScrollState())
            ) {
                // 个人名片：占上半屏，一直顶到屏幕最上沿（状态栏下方也铺满）
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(coverHeightDp.dp)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            enabled = !uploadingAny
                        ) {
                            backgroundPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }
                ) {
                    if (bgUrl != null) {
                        val request = remember(bgUrl, bgFileId) {
                            ImageRequest.Builder(context)
                                .data(bgUrl)
                                .memoryCacheKey("record-photo:$bgFileId")
                                .diskCacheKey("record-photo:$bgFileId")
                                .crossfade(220)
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
                                    listOf(
                                        Color(0x22000000),
                                        Color.Transparent,
                                        Color(0x33000000),
                                        Color(0xCC000000)
                                    )
                                )
                            )
                    )
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(start = 20.dp, end = 20.dp, bottom = 22.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            MemberAvatar(
                                fileId = me?.avatarFileId.orEmpty(),
                                photoUrls = photoUrls,
                                isMine = true,
                                size = 76.dp,
                                modifier = Modifier.clickable(enabled = !uploadingAny) {
                                    avatarPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                onPhotoExpired = onPhotoExpired
                            )
                            Spacer(Modifier.size(14.dp))
                            Column {
                                Text(
                                    text = "我",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White
                                )
                                // 头像和背景都换过、且不在上传中就收起操作提示
                                if (uploadingAny || !hasAvatar || !hasBackground) {
                                    Text(
                                        text = when {
                                            profileState.uploadingAvatar -> "头像上传中…"
                                            profileState.uploadingBackground -> "名片背景上传中…"
                                            else -> "点头像或背景，换一张"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White.copy(alpha = 0.85f)
                                    )
                                }
                            }
                        }
                    }
                    if (uploadingAny) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color(0x44000000)),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(24.dp),
                                color = Color.White,
                                strokeWidth = 2.dp
                            )
                        }
                    }
                }

                Spacer(Modifier.height(18.dp))

                // 称呼 / 导出 / 退出
                Column(modifier = Modifier.padding(horizontal = 20.dp)) {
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
                                    .clickable { showFigureDialog = true }
                                    .padding(horizontal = 16.dp, vertical = 15.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "我的小人形象",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "出现在「空间」星空下的小人，自己设置性别和身高",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = figureLabel(me?.gender.orEmpty(), me?.heightCm ?: 0),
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
                                    .clickable { UiPrefs.openNotificationSettings(context) }
                                    .padding(horizontal = 16.dp, vertical = 15.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "通知提醒",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "纪念日、生日与约定的本地提醒；不同机型可能延迟，关闭不影响其他功能",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = if (notifGranted) "已开启" else "去开启",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (notifGranted) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.error
                                )
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showLegal = true }
                                    .padding(horizontal = 16.dp, vertical = 15.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "用户协议与隐私政策",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "查看数据如何被收集、存储与保护，以及你的权利",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = "查看",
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
                    Spacer(Modifier.height(96.dp))
                }
            }

            // 悄悄话入口：右下角悬浮信封；对方写了还没拆时右上角挂红心
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 20.dp, bottom = 18.dp)
            ) {
                Surface(
                    onClick = {
                        showWhispers = true
                        showWriting = false
                        onRefreshWhispers()
                    },
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shadowElevation = 6.dp,
                    modifier = Modifier.size(56.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(R.drawable.ic_mail),
                            contentDescription = "悄悄话",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
                if (unopenedIncoming > 0) {
                    BreathingBadge(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = 4.dp, y = (-4).dp)
                    )
                }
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

    if (showFigureDialog) {
        FigureDialog(
            initialGender = me?.gender.orEmpty(),
            initialHeightCm = me?.heightCm ?: 0,
            saving = profileState.savingFigure,
            onDismiss = { showFigureDialog = false },
            onConfirm = { gender, heightCm ->
                onSaveFigure(gender, heightCm)
                showFigureDialog = false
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

    if (showLegal) {
        LegalDocumentDialog(onClose = { showLegal = false })
    }
}

/** 未拆悄悄话角标：红底白心 + 轻微呼吸缩放（只在有未拆信时组合，不常驻耗电）。 */
@Composable
private fun BreathingBadge(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "unopenedBadge")
    val scale by transition.animateFloat(
        initialValue = 1f,
        targetValue = 1.18f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 650, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "badgeScale"
    )
    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .size(20.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.error),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_heart),
            contentDescription = "TA 写了悄悄话",
            tint = Color.White,
            modifier = Modifier.size(11.dp)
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
    // 点「拆开看看」时先播一次信封打开动画（1.3s），同时并发联网拆封；动画结束再展示正文
    var openingWhisperId by remember { mutableStateOf<String?>(null) }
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
                            onOpen = {
                                if (openingWhisperId == null) {
                                    openingWhisperId = item.id
                                    onOpen(item.id)
                                }
                            },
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

    WhisperOpenOverlay(
        visible = openingWhisperId != null,
        onFinished = { openingWhisperId = null }
    )

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除这封悄悄话？") },
            text = { Text("只有 TA 还没拆之前才能删除。删除后会留下一条「已删除」的标记：你这边还能看到原文和图片，TA 那边只显示「发送了一条悄悄话 · 已删除」，看不到内容；TA 拆阅过之后就不能再删了。") },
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
private fun WhisperTag(text: String, container: Color, content: Color) {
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
                .crossfade(220)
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
            if (item.deleted) {
                // 对方删除的悄悄话：只留一条「发送过」的痕迹，正文与图片永不下发给收件人
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_mail),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(Modifier.size(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "发送了一条悄悄话",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "写于 ${formatWhisperTime(item.createdAt)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    WhisperTag(
                        "已删除",
                        MaterialTheme.colorScheme.surfaceVariant,
                        MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else if (item.locked && !item.opened) {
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
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "写于 ${formatWhisperTime(item.createdAt)}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (item.deleted) MaterialTheme.colorScheme.onSurfaceVariant
                            else MaterialTheme.colorScheme.onSurface
                        )
                        if (item.deleted) {
                            Spacer(Modifier.size(8.dp))
                            WhisperTag(
                                "已删除",
                                MaterialTheme.colorScheme.surfaceVariant,
                                MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Text(
                        text = when {
                            item.deleted -> if (item.openedAt != null) {
                                "已删除 · TA 已拆阅过，只有你还看得到这封信"
                            } else {
                                "已删除 · TA 还没拆到，只有你还看得到这封信"
                            }
                            item.openedAt != null -> "TA 已拆阅 · ${formatWhisperTime(item.openedAt)}"
                            else -> "TA 还没拆 · ${formatWhisperTime(item.unlockAt)} 之后可拆，之前可删"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = when {
                            item.deleted -> MaterialTheme.colorScheme.onSurfaceVariant
                            item.openedAt != null -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
                when {
                    item.deleted -> Unit
                    // 已拆封不能删（服务端同样校验）；只有还没被拆开的才给删除
                    item.openedAt != null -> Text(
                        text = "已拆阅，不能删除",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    else -> TextButton(onClick = onDeleteRequest, enabled = !deleting) {
                        Text(
                            text = if (deleting) "删除中…" else "删除",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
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


private fun figureLabel(gender: String, heightCm: Int): String {
    val g = when (gender) {
        "M" -> "男生"
        "F" -> "女生"
        else -> "中性"
    }
    val h = if (heightCm == 0) "默认" else "${heightCm}cm"
    return "$g · $h"
}

/** v4.3 我的小人形象：选性别（配色/发型）+ 身高（整体等比缩放，不改动作骨架）。 */
@Composable
private fun FigureDialog(
    initialGender: String,
    initialHeightCm: Int,
    saving: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String, Int) -> Unit
) {
    var gender by remember { mutableStateOf(initialGender) }
    var heightCm by remember { mutableStateOf(if (initialHeightCm == 0) 170 else initialHeightCm) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("我的小人形象") },
        text = {
            Column {
                Text(
                    text = "性别决定配色和发型",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("M" to "男生", "F" to "女生", "" to "中性").forEach { (value, label) ->
                        FilterChip(
                            selected = gender == value,
                            onClick = { gender = value },
                            label = { Text(label) }
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "身高",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "${heightCm}cm",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Slider(
                    value = heightCm.toFloat(),
                    onValueChange = { heightCm = it.toInt().coerceIn(140, 210) },
                    valueRange = 140f..210f,
                    steps = 69
                )
                Text(
                    text = "身高只影响小人的整体高度，不会把动作拉变形；两人差 12cm 以上才会「摸摸头」，否则换成击掌。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = !saving,
                onClick = { onConfirm(gender, heightCm) }
            ) { Text(if (saving) "保存中…" else "保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
