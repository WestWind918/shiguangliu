package com.eventflow.couple.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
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
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.eventflow.couple.R
import com.eventflow.couple.data.db.AnniversaryEntity
import com.eventflow.couple.data.db.RecordEntity
import com.eventflow.couple.data.db.SessionEntity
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
    timeline: TimelineUiState,
    anniversaryState: AnniversaryUiState,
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
    onAnniversaryRepeatToggle: () -> Unit,
    onAnniversaryAdd: () -> Unit,
    onAnniversaryDelete: (String) -> Unit
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { 2 })
    val pendingCount = remember(records) {
        records.count { it.syncState != com.eventflow.couple.data.db.RecordSyncState.SYNCED }
    }
    // 输入法弹出时隐藏底部 Tab（微信同款行为），给输入区让位
    val imeVisible = WindowInsets.isImeVisible

    // 进入主页后拉一次最新数据（时间线 + 纪念日）
    LaunchedEffect(session.coupleId) { onRefresh() }

    LaunchedEffect(events) {
        events.collect { message ->
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(message)
        }
    }

    // 通知点击 / 小组件等外部入口请求切页
    LaunchedEffect(requestedPage) {
        val target = requestedPage ?: return@LaunchedEffect
        if (target in 0..1) pagerState.animateScrollToPage(target)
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
                NavigationBarItem(
                    selected = pagerState.currentPage == 0,
                    onClick = { scope.launch { pagerState.animateScrollToPage(0) } },
                    icon = {
                        Icon(
                            painter = painterResource(R.drawable.ic_tab_timeline),
                            contentDescription = "时间线",
                            modifier = Modifier.size(22.dp)
                        )
                    },
                    label = { Text("时间线", style = MaterialTheme.typography.labelMedium) },
                    colors = colors
                )
                NavigationBarItem(
                    selected = pagerState.currentPage == 1,
                    onClick = { scope.launch { pagerState.animateScrollToPage(1) } },
                    icon = {
                        Icon(
                            painter = painterResource(R.drawable.ic_tab_anniversary),
                            contentDescription = "纪念日",
                            modifier = Modifier.size(22.dp)
                        )
                    },
                    label = { Text("纪念日", style = MaterialTheme.typography.labelMedium) },
                    colors = colors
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
                        state = timeline,
                        pendingCount = pendingCount,
                        photoUrls = photoUrls,
                        onRefresh = onRefresh,
                        onRetryPending = onRetryPending,
                        onExport = onExport,
                        onDraftChange = onDraftChange,
                        onMoodSelect = onMoodSelect,
                        onSend = onSend,
                        onLogout = onLogout,
                        onPickPhoto = onPickPhoto,
                        onRemovePhoto = onRemovePhoto,
                        onPhotosNeeded = onPhotosNeeded,
                        onPhotoExpired = onPhotoExpired
                    )
                    1 -> AnniversaryScreen(
                        session = session,
                        anniversaries = anniversaries,
                        state = anniversaryState,
                        refreshing = timeline.refreshing,
                        offlineNotice = timeline.offlineNotice,
                        onRefresh = onRefresh,
                        onTitleChange = onAnniversaryTitleChange,
                        onDateChange = onAnniversaryDateChange,
                        onKindSelect = onAnniversaryKindSelect,
                        onRepeatToggle = onAnniversaryRepeatToggle,
                        onAdd = onAnniversaryAdd,
                        onDelete = onAnniversaryDelete,
                        onOpenForm = onOpenAnniversaryForm,
                        onCloseForm = onCloseAnniversaryForm
                    )
                }
            }
        }
    }
}
