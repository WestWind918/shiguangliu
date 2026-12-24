package com.eventflow.couple

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.eventflow.couple.ui.AgreementScreen
import com.eventflow.couple.ui.HomeScreen
import com.eventflow.couple.ui.LoginScreen
import com.eventflow.couple.ui.MainViewModel
import com.eventflow.couple.ui.PairScreen
import com.eventflow.couple.ui.SessionState
import com.eventflow.couple.ui.ShiGuangTheme
import com.eventflow.couple.ui.UiPrefs
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {

    /** 外部入口（通知 / 小组件）请求打开的 Tab：0 时间线，1 纪念日。 */
    private val pageRequest = MutableStateFlow<Int?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        readPageRequest(intent)
        val systemDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        enableEdgeToEdge(
            statusBarStyle = if (systemDark) {
                SystemBarStyle.dark(Color.TRANSPARENT)
            } else {
                SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
            },
            navigationBarStyle = if (systemDark) {
                SystemBarStyle.dark(Color.TRANSPARENT)
            } else {
                SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
            }
        )
        setContent {
            ShiGuangTheme {
                // 首次启动（或协议版本升级）先要求阅读并同意用户协议与隐私政策
                var agreed by remember { mutableStateOf(UiPrefs.isLegalAgreed(this@MainActivity)) }
                if (!agreed) {
                    AgreementScreen(onAgree = {
                        UiPrefs.setLegalAgreed(this@MainActivity)
                        agreed = true
                    })
                } else {
                    val vm: MainViewModel = viewModel()
                    val requestedPage by pageRequest.collectAsStateWithLifecycle()
                    AppRoot(vm, requestedPage, onPageRequestConsumed = { pageRequest.value = null })
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readPageRequest(intent)
    }

    private fun readPageRequest(intent: Intent?) {
        val page = intent?.getIntExtra(EXTRA_OPEN_PAGE, -1) ?: -1
        if (page in 0..1) {
            pageRequest.value = page
            intent?.removeExtra(EXTRA_OPEN_PAGE)
        }
    }

    companion object {
        const val EXTRA_OPEN_PAGE = "open_page"
        const val PAGE_TIMELINE = 0
        const val PAGE_ANNIVERSARY = 1
    }
}

@Composable
private fun AppRoot(
    vm: MainViewModel,
    requestedPage: Int?,
    onPageRequestConsumed: () -> Unit
) {
    val sessionState by vm.sessionState.collectAsStateWithLifecycle()

    when (val state = sessionState) {
        SessionState.Loading -> SplashScreen()
        SessionState.LoggedOut -> {
            val login by vm.login.collectAsStateWithLifecycle()
            LoginScreen(
                state = login,
                onEmailChange = vm::updateEmail,
                onCodeChange = vm::updateCode,
                onSendCode = vm::sendCode,
                onSubmit = vm::submitCode
            )
        }
        is SessionState.LoggedIn -> {
            val session = state.session
            val boot by vm.boot.collectAsStateWithLifecycle()
            val pair by vm.pair.collectAsStateWithLifecycle()
            val timeline by vm.timeline.collectAsStateWithLifecycle()
            val records by vm.records.collectAsStateWithLifecycle()
            val comments by vm.comments.collectAsStateWithLifecycle()
            val memberCount = remember(session.memberUids) {
                session.memberUids.split(',').count { it.isNotBlank() }
            }

            if (!session.bootstrapped) {
                BootScreen(
                    error = boot.error,
                    onRetry = vm::enterApp,
                    onLogout = vm::logout
                )
                LaunchedEffect(session.uid) {
                    if (!boot.booting && boot.error == null) vm.enterApp()
                }
            } else if (session.coupleId == null || memberCount < 2) {
                PairScreen(
                    session = session,
                    state = pair,
                    onCreateCouple = vm::createCoupleAndInvite,
                    onGenerateInvite = vm::generateInvite,
                    onRedeemInvite = vm::redeemInvite,
                    onRefreshPair = vm::refreshPair,
                    onClearError = vm::clearPairError,
                    onLogout = vm::logout
                )
            } else {
                val anniversaries by vm.anniversaries.collectAsStateWithLifecycle()
                val anniversary by vm.anniversary.collectAsStateWithLifecycle()
                val profiles by vm.memberProfiles.collectAsStateWithLifecycle()
                val whispers by vm.whispers.collectAsStateWithLifecycle()
                val checkins by vm.checkins.collectAsStateWithLifecycle()
                val profileState by vm.profile.collectAsStateWithLifecycle()
                val whisperState by vm.whisper.collectAsStateWithLifecycle()
                val spaceState by vm.space.collectAsStateWithLifecycle()
                val photoUrls by vm.photoUrls.collectAsStateWithLifecycle()
                HomeScreen(
                    session = session,
                    records = records,
                    comments = comments,
                    anniversaries = anniversaries,
                    profiles = profiles,
                    whispers = whispers,
                    checkins = checkins,
                    timeline = timeline,
                    anniversaryState = anniversary,
                    profileState = profileState,
                    whisperState = whisperState,
                    spaceState = spaceState,
                    photoUrls = photoUrls,
                    events = vm.events,
                    requestedPage = requestedPage,
                    onPageRequestConsumed = onPageRequestConsumed,
                    onRefresh = vm::refreshTimeline,
                    onRetryPending = vm::retryPendingRecords,
                    onExport = vm::exportData,
                    onDraftChange = vm::updateDraft,
                    onMoodSelect = vm::selectMood,
                    onSend = vm::sendRecord,
                    onLogout = vm::logout,
                    onPickPhoto = vm::attachPhoto,
                    onRemovePhoto = vm::removeAttachedPhoto,
                    onToggleComposer = vm::toggleComposer,
                    onPhotosNeeded = vm::requestPhotoUrls,
                    onPhotoExpired = vm::refreshPhotoUrl,
                    onEditRecord = vm::startEditRecord,
                    onUpdateEditDraft = vm::updateEditDraft,
                    onUpdateEditMood = vm::selectEditMood,
                    onSaveEditRecord = vm::saveEditRecord,
                    onCancelEditRecord = vm::cancelEditRecord,
                    onDeleteRecord = vm::deleteRecord,
                    onToggleEmoji = vm::toggleEmoji,
                    onOpenComments = vm::openComments,
                    onCommentDraftChange = vm::updateCommentDraft,
                    onSendComment = vm::sendComment,
                    onCloseComments = vm::closeComments,
                    onDeleteComment = vm::deleteComment,
                    onOpenAnniversaryForm = vm::openAnniversaryForm,
                    onCloseAnniversaryForm = vm::closeAnniversaryForm,
                    onAnniversaryTitleChange = vm::updateAnniversaryTitle,
                    onAnniversaryDateChange = vm::updateAnniversaryDate,
                    onAnniversaryKindSelect = vm::selectAnniversaryKind,
                    onAnniversaryBirthdayForSelect = vm::selectBirthdayFor,
                    onAnniversaryRepeatToggle = vm::toggleAnniversaryRepeat,
                    onAnniversaryAdd = vm::addAnniversary,
                    onAnniversaryDelete = vm::deleteAnniversary,
                    onUploadAvatar = { crop -> vm.updateProfileImage(crop, avatar = true) },
                    onUploadBackground = { crop -> vm.updateProfileImage(crop, avatar = false) },
                    onSaveNickname = vm::updatePartnerNickname,
                    onSaveFigure = vm::saveFigure,
                    onRefreshWhispers = vm::refreshWhispers,
                    onOpenWhisper = vm::openWhisper,
                    onDeleteWhisper = vm::deleteWhisper,
                    onWhisperDraftChange = vm::updateWhisperDraft,
                    onWhisperPresetSelect = vm::selectWhisperPreset,
                    onWhisperCustomDateChange = vm::updateWhisperCustomDate,
                    onWhisperCustomTimeChange = vm::updateWhisperCustomTime,
                    onWhisperPickPhoto = vm::attachWhisperPhoto,
                    onWhisperRemovePhoto = vm::removeWhisperPhoto,
                    onSubmitWhisper = vm::submitWhisper,
                    onResetWhisperForm = vm::resetWhisperForm,
                    onLightToday = vm::lightToday,
                    onRefreshSpace = vm::refreshSpace
                )
            }
        }
    }
}

@Composable
private fun SplashScreen() {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "时光流",
                style = MaterialTheme.typography.headlineLarge,
                fontSize = 40.sp,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

@Composable
private fun BootScreen(
    error: String?,
    onRetry: () -> Unit,
    onLogout: () -> Unit
) {
    Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "时光流",
                style = MaterialTheme.typography.headlineLarge,
                fontSize = 38.sp,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(10.dp))
            if (error != null) {
                Text(
                    text = "暂时进不去：$error",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    lineHeight = 22.sp
                )
                Spacer(Modifier.height(20.dp))
                Button(onClick = onRetry) { Text("重试") }
                Spacer(Modifier.height(6.dp))
                TextButton(onClick = onLogout) {
                    Text("退出登录", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                Spacer(Modifier.height(14.dp))
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    strokeWidth = 2.dp
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "正在进入…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
