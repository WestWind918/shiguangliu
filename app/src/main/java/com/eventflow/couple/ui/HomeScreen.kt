package com.eventflow.couple.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemColors
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.eventflow.couple.R
import com.eventflow.couple.data.db.AnniversaryEntity
import com.eventflow.couple.data.db.MemberProfileEntity
import com.eventflow.couple.data.db.RecordEntity
import com.eventflow.couple.data.db.SessionEntity
import com.eventflow.couple.data.db.WhisperEntity
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch

/**
 * 登录且已配对后的主框架（M8）：底部双 Tab「时间线 / 纪念日」，
 * 两页用 HorizontalPager 并列，可左右滑动或点 Tab 带位移动画切换；
 * 系统返回键在纪念日页时先回时间线。Snackbar 与刷新入口统一在这里。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    session: SessionEntity,
    records: List<RecordEntity>,
    anniversaries: List<AnniversaryEntity>,
    profiles: List<MemberProfileEntity>,
    whispers: List<WhisperEntity>,
    timeline: TimelineUiState,
    anniversaryState: AnniversaryUiState,
    profileState: ProfileUiState,
    whisperState: WhisperUiState,
    photoUrls: Map<String, String>,
    events: SharedFlow<String>,
    requestedPage: Int?,
    onPageRequestConsumed: () -> Unit,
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
    onPhotoExpired: (String) -> Unit,
    onOpenAnniversaryForm: () -> Unit,
    onCloseAnniversaryForm: () -> Unit,
    onAnniversaryTitleChange: (String) -> Unit,
    onAnniversaryDateChange: (String) -> Unit,
    onAnniversaryKindSelect: (String) -> Unit,
    onAnniversaryBirthdayForSelect: (String) -> Unit,
    onAnniversaryRepeatToggle: () -> Unit,
    onAnniversaryAdd: () -> Unit,
    onAnniversaryDelete: (String) -> Unit,
    onUploadAvatar: (Bitmap) -> Unit,
    onUploadBackground: (Bitmap) -> Unit,
    onSaveNickname: (String) -> Unit,
    onRefreshWhispers: () -> Unit,
    onOpenWhisper: (String) -> Unit,
    onDeleteWhisper: (String) -> Unit,
    onWhisperDraftChange: (String) -> Unit,
    onWhisperPresetSelect: (Int) -> Unit,
    onWhisperCustomDateChange: (String) -> Unit,
    onWhisperCustomTimeChange: (String) -> Unit,
    onWhisperPickPhoto: (Uri) -> Unit,
    onWhisperRemovePhoto: () -> Unit,
    onSubmitWhisper: () -> Unit,
    onResetWhisperForm: () -> Unit
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 3 })
    val pendingCount = remember(records) {
        records.count { it.syncState != com.eventflow.couple.data.db.RecordSyncState.SYNCED }
    }
    // 输入法弹出时隐藏底部 Tab（微信同款行为），给输入区让位
    val imeVisible = WindowInsets.isImeVisible

    // 进入主页后拉一次最新数据（时间线 + 纪念日）
    LaunchedEffect(session.coupleId) { onRefresh() }

    // 切到「我的」页时静默刷新悄悄话，让信封角标与「已删除」留痕保持最新
    LaunchedEffect(pagerState.currentPage) {
        if (pagerState.currentPage == 2) onRefreshWhispers()
    }

    LaunchedEffect(events) {
        events.collect { message ->
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(message)
        }
    }

    // 通知点击 / 小组件等外部入口请求切页
    LaunchedEffect(requestedPage) {
        val target = requestedPage ?: return@LaunchedEffect
        if (target in 0..2) pagerState.animateScrollToPage(target)
        onPageRequestConsumed()
    }

    // Android 13+ 通知权限（拒绝也不影响 App 其他功能，只是收不到本地纪念日提醒）
    val context = LocalContext.current
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    BackHandler(enabled = pagerState.currentPage != 0) {
        scope.launch { pagerState.animateScrollToPage(0) }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        // 状态栏/导航栏内边距由各页页头与底部 NavigationBar 自己处理；
        // 不置零的话 Scaffold 默认还会再给一份 systemBars padding，顶部会空出一整行。
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (!imeVisible) {
            NavigationBar(
                containerColor = MaterialTheme.colorScheme.surface,
                tonalElevation = 0.dp
            ) {
                val colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.primary,
                    selectedTextColor = MaterialTheme.colorScheme.primary,
                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
                HomeTabItem(
                    selected = pagerState.currentPage == 0,
                    iconRes = R.drawable.ic_tab_timeline,
                    label = "时间线",
                    colors = colors,
                    onClick = { scope.launch { pagerState.animateScrollToPage(0) } }
                )
                HomeTabItem(
                    selected = pagerState.currentPage == 1,
                    iconRes = R.drawable.ic_tab_anniversary,
                    label = "纪念日",
                    colors = colors,
                    onClick = { scope.launch { pagerState.animateScrollToPage(1) } }
                )
                HomeTabItem(
                    selected = pagerState.currentPage == 2,
                    iconRes = R.drawable.ic_tab_profile,
                    label = "我的",
                    colors = colors,
                    onClick = { scope.launch { pagerState.animateScrollToPage(2) } }
                )
            }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize()
            ) { page ->
                when (page) {
                    0 -> TimelineScreen(
                        session = session,
                        records = records,
                        profiles = profiles,
                        partnerNickname = session.partnerNickname,
                        state = timeline,
                        pendingCount = pendingCount,
                        photoUrls = photoUrls,
                        onRefresh = onRefresh,
                        onRetryPending = onRetryPending,
                        onDraftChange = onDraftChange,
                        onMoodSelect = onMoodSelect,
                        onSend = onSend,
                        onPickPhoto = onPickPhoto,
                        onRemovePhoto = onRemovePhoto,
                        onPhotosNeeded = onPhotosNeeded,
                        onPhotoExpired = onPhotoExpired
                    )
                    1 -> AnniversaryScreen(
                        session = session,
                        anniversaries = anniversaries,
                        partnerNickname = session.partnerNickname,
                        state = anniversaryState,
                        refreshing = timeline.refreshing,
                        offlineNotice = timeline.offlineNotice,
                        onRefresh = onRefresh,
                        onTitleChange = onAnniversaryTitleChange,
                        onDateChange = onAnniversaryDateChange,
                        onKindSelect = onAnniversaryKindSelect,
                        onBirthdayForSelect = onAnniversaryBirthdayForSelect,
                        onRepeatToggle = onAnniversaryRepeatToggle,
                        onAdd = onAnniversaryAdd,
                        onDelete = onAnniversaryDelete,
                        onOpenForm = onOpenAnniversaryForm,
                        onCloseForm = onCloseAnniversaryForm
                    )
                    2 -> ProfileScreen(
                        session = session,
                        profiles = profiles,
                        whispers = whispers,
                        photoUrls = photoUrls,
                        profileState = profileState,
                        whisperState = whisperState,
                        exporting = timeline.exporting,
                        onUploadAvatar = onUploadAvatar,
                        onUploadBackground = onUploadBackground,
                        onSaveNickname = onSaveNickname,
                        onPhotosNeeded = onPhotosNeeded,
                        onPhotoExpired = onPhotoExpired,
                        onRefreshWhispers = onRefreshWhispers,
                        onOpenWhisper = onOpenWhisper,
                        onDeleteWhisper = onDeleteWhisper,
                        onExport = onExport,
                        onLogout = onLogout,
                        onWhisperDraftChange = onWhisperDraftChange,
                        onWhisperPresetSelect = onWhisperPresetSelect,
                        onWhisperCustomDateChange = onWhisperCustomDateChange,
                        onWhisperCustomTimeChange = onWhisperCustomTimeChange,
                        onWhisperPickPhoto = onWhisperPickPhoto,
                        onWhisperRemovePhoto = onWhisperRemovePhoto,
                        onSubmitWhisper = onSubmitWhisper,
                        onResetWhisperForm = onResetWhisperForm
                    )
                }
            }
        }
    }
}


/** 底部 Tab：选中时图标弹性放大回弹（spring bouncy），切换页只做图标轻弹不拖慢切页。 */
@Composable
private fun RowScope.HomeTabItem(
    selected: Boolean,
    iconRes: Int,
    label: String,
    colors: NavigationBarItemColors,
    onClick: () -> Unit
) {
    val scale by animateFloatAsState(
        targetValue = if (selected) 1.16f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessLow
        ),
        label = "tabIconScale"
    )
    NavigationBarItem(
        selected = selected,
        onClick = onClick,
        icon = {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = label,
                modifier = Modifier
                    .size(22.dp)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    }
            )
        },
        label = { Text(label, style = MaterialTheme.typography.labelMedium) },
        colors = colors
    )
}
