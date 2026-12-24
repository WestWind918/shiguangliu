package com.eventflow.couple.ui

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.eventflow.couple.EventFlowApp
import com.eventflow.couple.data.ApiException
import com.eventflow.couple.data.ImageCompressor
import com.eventflow.couple.data.PhotoUrlCache
import com.eventflow.couple.data.toUserMessage
import com.eventflow.couple.data.db.AnniversaryEntity
import com.eventflow.couple.data.db.AnniversaryKind
import com.eventflow.couple.data.db.BirthdayFor
import com.eventflow.couple.data.db.CheckinEntity
import com.eventflow.couple.data.db.CommentEntity
import com.eventflow.couple.data.db.MemberProfileEntity
import com.eventflow.couple.data.db.RecordEntity
import com.eventflow.couple.data.db.RecordSyncState
import com.eventflow.couple.data.db.SessionEntity
import com.eventflow.couple.data.db.WhisperEntity
import com.eventflow.couple.domain.AnniversaryDateRule
import com.eventflow.couple.domain.AnniversaryMath
import com.eventflow.couple.domain.AnniversaryPhase
import com.eventflow.couple.domain.Reactions
import com.eventflow.couple.domain.WhisperPresets
import com.eventflow.couple.sync.ReminderScheduler
import com.eventflow.couple.widget.TimelineWidgetProvider
import com.eventflow.couple.widget.WidgetSnapshot
import com.eventflow.couple.widget.WidgetSnapshotStore
import coil.Coil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

sealed interface SessionState {
    data object Loading : SessionState
    data object LoggedOut : SessionState
    data class LoggedIn(val session: SessionEntity) : SessionState
}

data class LoginUiState(
    val email: String = "",
    val code: String = "",
    val verificationId: String? = null,
    val sending: Boolean = false,
    val verifying: Boolean = false,
    val error: String? = null,
    val notice: String? = null,
    val cooldown: Int = 0
)

data class BootUiState(
    val booting: Boolean = false,
    val error: String? = null
)

data class PairUiState(
    val busy: Boolean = false,
    val inviteCode: String? = null,
    val error: String? = null
)

data class TimelineUiState(
    val refreshing: Boolean = false,
    val offlineNotice: String? = null,
    val sending: Boolean = false,
    val retrying: Boolean = false,
    val exporting: Boolean = false,
    val attachingPhoto: Boolean = false,
    /** 照片上传遇到网络拥堵正在退避重试（v4.4），界面显示「网络拥挤，重试中…」 */
    val uploadRetrying: Boolean = false,
    val attachedFileId: String? = null,
    val attachedPreviewUri: String? = null,
    val draft: String = "",
    val mood: String = "",
    /** 底部记录编辑区是否展开（v4.6：默认收起，只露一条向上箭头把手，点开点收） */
    val composerOpen: Boolean = false,
    /** 正在编辑的记录（仅自己的记录可编辑/删除）；为空表示没有打开编辑框 */
    val editingId: String? = null,
    val editDraft: String = "",
    val editMood: String = "",
    val editSaving: Boolean = false,
    val editError: String? = null,
    val deletingRecordId: String? = null,
    // v4.5 帖子轻回应：长按表情（一次只提交一个）+ 评论底部面板
    val reactingRecordId: String? = null,
    val deletingCommentId: String? = null,
    val commentRecordId: String? = null,
    val commentDraft: String = "",
    val commentSending: Boolean = false,
    val commentError: String? = null
)

data class AnniversaryUiState(
    val title: String = "",
    val date: String = "",
    val kind: String = AnniversaryKind.TOGETHER,
    val repeatYearly: Boolean = true,
    /** 生日归属（仅 BIRTHDAY 有意义）：SELF=我，PARTNER=对方 */
    val birthdayFor: String = BirthdayFor.PARTNER,
    val saving: Boolean = false,
    val error: String? = null,
    /** 新增表单是否展开（默认收起，点「＋ 新增」才展开类型选项与输入框） */
    val formOpen: Boolean = false
)

/** 「我的」页资料编辑状态（M9）。 */
data class ProfileUiState(
    val uploadingAvatar: Boolean = false,
    val uploadingBackground: Boolean = false,
    /** 头像/背景上传遇到网络拥堵正在退避重试（v4.4） */
    val uploadRetrying: Boolean = false,
    val savingNickname: Boolean = false,
    val savingFigure: Boolean = false,
    val error: String? = null
)

/** 「我们的星空」页状态（v4.2）。 */
data class SpaceUiState(
    val lighting: Boolean = false,
    val error: String? = null
)

/** 悄悄话写信表单状态（M9）。 */
data class WhisperUiState(
    val draft: String = "",
    val attachedFileId: String? = null,
    val attachedPreviewUri: String? = null,
    val attachingPhoto: Boolean = false,
    /** 悄悄话照片上传遇到网络拥堵正在退避重试（v4.4） */
    val uploadRetrying: Boolean = false,
    val preset: Int = WhisperPresets.ONE_HOUR,
    val customDate: String = "",
    val customTime: String = "",
    val sending: Boolean = false,
    val openingId: String? = null,
    val deletingId: String? = null,
    val error: String? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val repo = (application as EventFlowApp).repository

    val sessionState: StateFlow<SessionState> = repo.session
        .map { if (it == null) SessionState.LoggedOut else SessionState.LoggedIn(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, SessionState.Loading)

    val records: StateFlow<List<RecordEntity>> = repo.records
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val anniversaries: StateFlow<List<AnniversaryEntity>> = repo.anniversaries
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val memberProfiles: StateFlow<List<MemberProfileEntity>> = repo.memberProfiles
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val whispers: StateFlow<List<WhisperEntity>> = repo.whispers
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val checkins: StateFlow<List<CheckinEntity>> = repo.checkins
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val comments: StateFlow<List<CommentEntity>> = repo.comments
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _login = MutableStateFlow(LoginUiState())
    val login: StateFlow<LoginUiState> = _login.asStateFlow()

    private val _boot = MutableStateFlow(BootUiState())
    val boot: StateFlow<BootUiState> = _boot.asStateFlow()

    private val _pair = MutableStateFlow(PairUiState())
    val pair: StateFlow<PairUiState> = _pair.asStateFlow()

    private val _timeline = MutableStateFlow(TimelineUiState())
    val timeline: StateFlow<TimelineUiState> = _timeline.asStateFlow()

    /** 照片 fileId -> 限时下载链接（约 120 秒后过期，刷新/新记录时重新获取）。 */
    private val _photoUrls = MutableStateFlow<Map<String, String>>(emptyMap())
    val photoUrls: StateFlow<Map<String, String>> = _photoUrls.asStateFlow()

    private val _anniversary = MutableStateFlow(AnniversaryUiState())
    val anniversary: StateFlow<AnniversaryUiState> = _anniversary.asStateFlow()

    private val _profile = MutableStateFlow(ProfileUiState())
    val profile: StateFlow<ProfileUiState> = _profile.asStateFlow()

    private val _whisper = MutableStateFlow(WhisperUiState())
    val whisper: StateFlow<WhisperUiState> = _whisper.asStateFlow()

    private val _space = MutableStateFlow(SpaceUiState())
    val space: StateFlow<SpaceUiState> = _space.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val events: SharedFlow<String> = _events.asSharedFlow()

    private var cooldownJob: Job? = null
    private var bootJob: Job? = null

    /** 同一个照片链接的自动重取节流（避免 onError 循环刷请求）。 */
    private val photoRefreshAt = HashMap<String, Long>()

    init {
        viewModelScope.launch {
            sessionState.collect { state ->
                if (state is SessionState.LoggedOut) {
                    cooldownJob?.cancel()
                    _login.value = LoginUiState()
                    _boot.value = BootUiState()
                    _pair.value = PairUiState()
                    _timeline.value = TimelineUiState()
                    _photoUrls.value = emptyMap()
                    _anniversary.value = AnniversaryUiState()
                    _profile.value = ProfileUiState()
                    _whisper.value = WhisperUiState()
                    _space.value = SpaceUiState()
                    photoRefreshAt.clear()
                } else if (state is SessionState.LoggedIn && _photoUrls.value.isEmpty()) {
                    // 冷启动预填上次的签名链接：Coil 按 fileId 命中磁盘缓存即可秒显；
                    // 已过期的链接若缓存未命中会加载失败，走 onPhotoExpired 自动换新链接。
                    val cached = PhotoUrlCache(getApplication()).load()
                    if (cached.isNotEmpty()) _photoUrls.value = cached
                }
            }
        }
        // 桌面小组件快照：登录态 / 记录 / 纪念日变化时写快照并通知刷新（只读本地数据）
        viewModelScope.launch {
            combine(sessionState, records, anniversaries) { s, r, a ->
                Triple(s, r, a)
            }.collect { (s, r, a) ->
                updateWidgetSnapshot(s, r, a)
            }
        }
    }

    private fun updateWidgetSnapshot(
        state: SessionState,
        records: List<RecordEntity>,
        anniversaries: List<AnniversaryEntity>
    ) {
        val app = getApplication<Application>()
        val store = WidgetSnapshotStore(app)
        if (state !is SessionState.LoggedIn || !state.session.bootstrapped || state.session.coupleId == null) {
            if (store.load() != null) {
                store.save(null)
                TimelineWidgetProvider.updateAll(app)
            }
            return
        }
        val today = LocalDate.now()
        val together = anniversaries.firstOrNull { it.kind == AnniversaryKind.TOGETHER && !it.deleted }
        val nextEvent = anniversaries
            .filter { it.kind != AnniversaryKind.TOGETHER && !it.deleted }
            .mapNotNull { item ->
                val date = AnniversaryMath.parseDate(item.date) ?: return@mapNotNull null
                val status = AnniversaryMath.status(date, item.repeatYearly, today)
                if (status.phase == AnniversaryPhase.PAST) null else item to status
            }
            .minByOrNull { it.second.days }
        val latest = records.firstOrNull { !it.deleted && (it.content.isNotBlank() || it.photoFileIdsJson != "[]") }
        val snapshot = WidgetSnapshot(
            togetherDate = together?.date,
            nextEventTitle = nextEvent?.first?.title,
            nextEventDate = nextEvent?.second?.targetDate?.toString(),
            latestRecord = latest?.let { record ->
                record.content.ifBlank { "分享了一张照片" }.replace('\n', ' ').take(40)
            },
            latestRecordDate = latest?.date
        )
        if (store.load() != snapshot) {
            store.save(snapshot)
            TimelineWidgetProvider.updateAll(app)
        }
    }

    // ---------------------------------------------------------------------
    // 登录
    // ---------------------------------------------------------------------

    fun updateEmail(value: String) {
        _login.value = _login.value.copy(email = value, error = null)
    }

    fun updateCode(value: String) {
        val digits = value.filter { it.isDigit() }.take(6)
        _login.value = _login.value.copy(code = digits, error = null)
    }

    fun sendCode() {
        val state = _login.value
        val email = state.email.trim()
        if (!EMAIL_REGEX.matches(email)) {
            _login.value = state.copy(error = "请输入正确的邮箱地址")
            return
        }
        if (state.sending || state.cooldown > 0) return
        viewModelScope.launch {
            _login.value = _login.value.copy(sending = true, error = null, notice = null)
            try {
                val verificationId = repo.sendEmailCode(email)
                _login.value = _login.value.copy(
                    sending = false,
                    verificationId = verificationId,
                    notice = "验证码已发送至 $email，10 分钟内有效",
                    cooldown = 60
                )
                startCooldown()
            } catch (e: Throwable) {
                _login.value = _login.value.copy(sending = false, error = e.toUserMessage())
            }
        }
    }

    private fun startCooldown() {
        cooldownJob?.cancel()
        cooldownJob = viewModelScope.launch {
            while (_login.value.cooldown > 0) {
                delay(1000)
                _login.value = _login.value.copy(
                    cooldown = (_login.value.cooldown - 1).coerceAtLeast(0)
                )
            }
        }
    }

    fun submitCode() {
        val state = _login.value
        val verificationId = state.verificationId
        if (verificationId == null) {
            _login.value = state.copy(error = "请先获取验证码")
            return
        }
        if (state.code.length != 6) {
            _login.value = state.copy(error = "请输入 6 位验证码")
            return
        }
        if (state.verifying) return
        viewModelScope.launch {
            _login.value = _login.value.copy(verifying = true, error = null)
            try {
                repo.login(state.email.trim(), verificationId, state.code)
                _login.value = _login.value.copy(verifying = false)
                enterApp()
            } catch (e: Throwable) {
                _login.value = _login.value.copy(verifying = false, error = e.toUserMessage())
            }
        }
    }

    // ---------------------------------------------------------------------
    // 进入 App：bootstrap + 首次时间线
    // ---------------------------------------------------------------------

    fun enterApp() {
        if (bootJob?.isActive == true) return
        bootJob = viewModelScope.launch {
            _boot.value = BootUiState(booting = true, error = null)
            try {
                repo.refreshAll()
                // 启动时若上次进程中断留下未同步草稿，联网后静默按原 UUID 重试
                repo.retryPendingRecords()
                _boot.value = BootUiState(booting = false, error = null)
            } catch (e: Throwable) {
                if (e is ApiException && e.httpStatus == 401) {
                    _boot.value = BootUiState(booting = false, error = null)
                } else {
                    _boot.value = BootUiState(booting = false, error = e.toUserMessage())
                }
            }
        }
    }

    fun logout() {
        viewModelScope.launch {
            repo.logout()
            val app = getApplication<Application>()
            PhotoUrlCache(app).clear()
            withContext(Dispatchers.IO) {
                // 私密照片缓存随登出清掉，避免换账号后残留
                val loader = Coil.imageLoader(app)
                loader.memoryCache?.clear()
                loader.diskCache?.clear()
            }
        }
    }

    // ---------------------------------------------------------------------
    // 配对
    // ---------------------------------------------------------------------

    fun createCoupleAndInvite() {
        if (_pair.value.busy) return
        viewModelScope.launch {
            _pair.value = _pair.value.copy(busy = true, error = null)
            try {
                repo.createCouple()
                val invite = repo.createInvite()
                _pair.value = _pair.value.copy(busy = false, inviteCode = invite.code, error = null)
            } catch (e: Throwable) {
                _pair.value = _pair.value.copy(busy = false, error = e.toUserMessage())
            }
        }
    }

    fun generateInvite() {
        if (_pair.value.busy) return
        viewModelScope.launch {
            _pair.value = _pair.value.copy(busy = true, error = null)
            try {
                val invite = repo.createInvite()
                _pair.value = _pair.value.copy(busy = false, inviteCode = invite.code, error = null)
            } catch (e: Throwable) {
                _pair.value = _pair.value.copy(busy = false, error = e.toUserMessage())
            }
        }
    }

    fun redeemInvite(code: String) {
        val normalized = code.trim().uppercase()
        if (normalized.length < 6) {
            _pair.value = _pair.value.copy(error = "请输入完整的邀请码")
            return
        }
        if (_pair.value.busy) return
        viewModelScope.launch {
            _pair.value = _pair.value.copy(busy = true, error = null)
            try {
                repo.redeemInvite(normalized)
                _pair.value = _pair.value.copy(busy = false, error = null)
            } catch (e: Throwable) {
                _pair.value = _pair.value.copy(busy = false, error = e.toUserMessage())
            }
        }
    }

    fun refreshPair() {
        if (_pair.value.busy) return
        viewModelScope.launch {
            _pair.value = _pair.value.copy(busy = true, error = null)
            try {
                repo.refreshAll()
                _pair.value = _pair.value.copy(busy = false, error = null)
            } catch (e: Throwable) {
                _pair.value = _pair.value.copy(busy = false, error = e.toUserMessage())
            }
        }
    }

    fun clearPairError() {
        _pair.value = _pair.value.copy(error = null)
    }

    // ---------------------------------------------------------------------
    // 时间线
    // ---------------------------------------------------------------------

    fun refreshTimeline() {
        if (_timeline.value.refreshing) return
        viewModelScope.launch {
            _timeline.value = _timeline.value.copy(refreshing = true, offlineNotice = null)
            try {
                repo.refreshAll()
                // 联网刷新成功后顺手把之前失败的草稿按原 UUID 重试（幂等，不产生重复）
                val retried = repo.retryPendingRecords()
                _timeline.value = _timeline.value.copy(refreshing = false, offlineNotice = null)
                if (retried.synced > 0) {
                    _events.tryEmit("已同步 ${retried.synced} 条草稿")
                }
                refreshPhotoUrlsAfterSync()
            } catch (e: Throwable) {
                if (e is ApiException && e.httpStatus == 401) {
                    _timeline.value = _timeline.value.copy(refreshing = false)
                } else {
                    _timeline.value = _timeline.value.copy(
                        refreshing = false,
                        offlineNotice = "刷新失败：${e.toUserMessage()}"
                    )
                }
            }
        }
    }

    fun updateDraft(value: String) {
        _timeline.value = _timeline.value.copy(draft = value)
    }

    /** v4.6 展开收起底部记录编辑区；草稿/照片/情绪都在 VM 里，收起不丢 */
    fun toggleComposer() {
        val state = _timeline.value
        _timeline.value = state.copy(composerOpen = !state.composerOpen)
    }

    fun selectMood(mood: String) {
        _timeline.value = _timeline.value.copy(
            mood = if (_timeline.value.mood == mood) "" else mood
        )
    }

    fun sendRecord() {
        val state = _timeline.value
        val content = state.draft.trim()
        val photoId = state.attachedFileId
        if ((content.isEmpty() && photoId == null) || state.sending) return
        viewModelScope.launch {
            _timeline.value = _timeline.value.copy(sending = true)
            try {
                val record = repo.addRecord(content, state.mood, listOfNotNull(photoId))
                if (record.syncState == RecordSyncState.SYNCED) {
                    // 能在线写入说明网络已恢复，顺手清掉之前残留的“刷新失败”横幅
                    _timeline.value = _timeline.value.copy(
                        sending = false,
                        draft = "",
                        mood = "",
                        attachedFileId = null,
                        attachedPreviewUri = null,
                        offlineNotice = null,
                        composerOpen = false
                    )
                    _events.tryEmit("已记下这一刻")
                } else {
                    _timeline.value = _timeline.value.copy(
                        sending = false,
                        draft = "",
                        mood = "",
                        attachedFileId = null,
                        attachedPreviewUri = null,
                        composerOpen = false
                    )
                    _events.tryEmit("网络不可用，已存为待同步草稿")
                }
            } catch (e: Throwable) {
                _timeline.value = _timeline.value.copy(sending = false)
                _events.tryEmit(e.toUserMessage())
            }
        }
    }

    // ---------------------------------------------------------------------
    // v4.5 帖子轻回应：长按表情 + 文字评论（仅在线，不排离线草稿）
    // ---------------------------------------------------------------------

    fun toggleEmoji(record: RecordEntity, emoji: String) {
        if (record.syncState != RecordSyncState.SYNCED) {
            _events.tryEmit("这条记录还没同步，稍后再回应")
            return
        }
        if (_timeline.value.reactingRecordId != null) return
        viewModelScope.launch {
            _timeline.value = _timeline.value.copy(reactingRecordId = record.id)
            try {
                repo.toggleEmoji(record.id, emoji)
                _timeline.value = _timeline.value.copy(reactingRecordId = null)
            } catch (e: Throwable) {
                _timeline.value = _timeline.value.copy(reactingRecordId = null)
                _events.tryEmit(e.toUserMessage())
            }
        }
    }

    fun openComments(record: RecordEntity) {
        if (record.syncState != RecordSyncState.SYNCED) {
            _events.tryEmit("这条记录还没同步，稍后再评论")
            return
        }
        _timeline.value = _timeline.value.copy(
            commentRecordId = record.id,
            commentDraft = "",
            commentError = null
        )
    }

    fun closeComments() {
        if (_timeline.value.commentSending) return
        _timeline.value = _timeline.value.copy(
            commentRecordId = null,
            commentDraft = "",
            commentError = null
        )
    }

    fun updateCommentDraft(value: String) {
        if (_timeline.value.commentSending) return
        // 输入即限制在 50 字以内（与服务端上限一致），不让人打完才被拒
        _timeline.value = _timeline.value.copy(
            commentDraft = value.take(Reactions.MAX_COMMENT_LEN),
            commentError = null
        )
    }

    fun sendComment() {
        val state = _timeline.value
        val recordId = state.commentRecordId ?: return
        if (state.commentSending) return
        val content = Reactions.normalizeComment(state.commentDraft)
        if (!Reactions.canSendComment(content)) {
            _timeline.value = state.copy(commentError = if (content.isEmpty()) "写点什么再发" else "评论最多 50 字")
            return
        }
        viewModelScope.launch {
            _timeline.value = _timeline.value.copy(commentSending = true, commentError = null)
            try {
                repo.addComment(recordId, content)
                _timeline.value = _timeline.value.copy(
                    commentSending = false,
                    commentDraft = "",
                    commentError = null
                )
            } catch (e: Throwable) {
                _timeline.value = _timeline.value.copy(
                    commentSending = false,
                    commentError = e.toUserMessage()
                )
            }
        }
    }

    fun deleteComment(id: String) {
        if (_timeline.value.deletingCommentId != null) return
        viewModelScope.launch {
            _timeline.value = _timeline.value.copy(deletingCommentId = id)
            try {
                repo.deleteComment(id)
                _timeline.value = _timeline.value.copy(deletingCommentId = null)
            } catch (e: Throwable) {
                _timeline.value = _timeline.value.copy(deletingCommentId = null)
                _events.tryEmit(e.toUserMessage())
            }
        }
    }

    // ---------------------------------------------------------------------
    // 记录编辑 / 删除（v4.0）
    // ---------------------------------------------------------------------

    fun startEditRecord(record: RecordEntity) {
        _timeline.value = _timeline.value.copy(
            editingId = record.id,
            editDraft = record.content,
            editMood = record.mood,
            editError = null
        )
    }

    fun updateEditDraft(value: String) {
        if (_timeline.value.editSaving) return
        _timeline.value = _timeline.value.copy(editDraft = value, editError = null)
    }

    fun selectEditMood(mood: String) {
        val current = _timeline.value.editMood
        _timeline.value = _timeline.value.copy(editMood = if (current == mood) "" else mood)
    }

    fun cancelEditRecord() {
        _timeline.value = _timeline.value.copy(
            editingId = null,
            editDraft = "",
            editMood = "",
            editError = null
        )
    }

    fun saveEditRecord() {
        val state = _timeline.value
        val id = state.editingId ?: return
        if (state.editSaving) return
        val content = state.editDraft.trim()
        val record = records.value.firstOrNull { it.id == id }
        if (record == null) {
            cancelEditRecord()
            return
        }
        val hasPhoto = record.photoFileIdsJson != "[]" && record.photoFileIdsJson.isNotBlank()
        if (content.isEmpty() && !hasPhoto) {
            _timeline.value = state.copy(editError = "写点内容，或者保留原来的照片")
            return
        }
        viewModelScope.launch {
            _timeline.value = _timeline.value.copy(editSaving = true, editError = null)
            try {
                repo.updateRecord(record, content, state.editMood)
                _timeline.value = _timeline.value.copy(
                    editingId = null,
                    editDraft = "",
                    editMood = "",
                    editSaving = false,
                    editError = null
                )
                _events.tryEmit("记录已更新")
            } catch (e: Throwable) {
                _timeline.value = _timeline.value.copy(editSaving = false, editError = e.toUserMessage())
                _events.tryEmit(e.toUserMessage())
            }
        }
    }

    fun deleteRecord(id: String) {
        if (_timeline.value.deletingRecordId != null) return
        viewModelScope.launch {
            _timeline.value = _timeline.value.copy(deletingRecordId = id)
            try {
                repo.deleteRecord(id)
                _timeline.value = _timeline.value.copy(deletingRecordId = null)
                _events.tryEmit("记录已删除")
            } catch (e: Throwable) {
                _timeline.value = _timeline.value.copy(deletingRecordId = null)
                _events.tryEmit(e.toUserMessage())
            }
        }
    }

    /** M7 导出：拉快照 + 下载原图 + 打 zip 写入系统下载目录。 */
    fun exportData() {
        if (_timeline.value.exporting) return
        viewModelScope.launch {
            _timeline.value = _timeline.value.copy(exporting = true)
            try {
                val result = repo.exportPackage()
                _timeline.value = _timeline.value.copy(exporting = false)
                _events.tryEmit(
                    "已导出到${result.location}（${result.recordCount} 条记录 · ${result.photoCount} 张照片）"
                )
            } catch (e: Throwable) {
                _timeline.value = _timeline.value.copy(exporting = false)
                _events.tryEmit("导出失败：${e.toUserMessage()}")
            }
        }
    }

    // ---------------------------------------------------------------------
    // 照片（M6）
    // ---------------------------------------------------------------------

    /** 选图后：压缩到 ≤1MB JPEG → 上传云存储拿 fileId；拥堵时自动退避重试并提示「正在重试」。 */
    fun attachPhoto(uri: Uri) {
        if (_timeline.value.attachingPhoto || _timeline.value.sending) return
        val app = getApplication<Application>()
        viewModelScope.launch {
            _timeline.value = _timeline.value.copy(attachingPhoto = true, uploadRetrying = false)
            try {
                val bytes = withContext(Dispatchers.IO) {
                    ImageCompressor.compressToJpeg(app, uri)
                }
                val fileId = repo.uploadPhoto(bytes) {
                    val cur = _timeline.value
                    if (cur.attachingPhoto && !cur.uploadRetrying) {
                        _timeline.value = cur.copy(uploadRetrying = true)
                        _events.tryEmit("网络拥挤，正在重试…")
                    }
                }
                _timeline.value = _timeline.value.copy(
                    attachingPhoto = false,
                    uploadRetrying = false,
                    attachedFileId = fileId,
                    attachedPreviewUri = uri.toString()
                )
                _events.tryEmit("照片已上传")
            } catch (e: Throwable) {
                _timeline.value = _timeline.value.copy(attachingPhoto = false, uploadRetrying = false)
                _events.tryEmit(e.toUserMessage())
            }
        }
    }

    fun removeAttachedPhoto() {
        if (_timeline.value.attachingPhoto) return
        _timeline.value = _timeline.value.copy(
            attachedFileId = null,
            attachedPreviewUri = null
        )
    }

    /** UI 需要某批照片链接时调用；只请求本地缓存里没有的 fileId。 */
    fun requestPhotoUrls(fileIds: List<String>) {
        val missing = fileIds.filter { it.isNotBlank() && !_photoUrls.value.containsKey(it) }
            .distinct()
        if (missing.isEmpty()) return
        viewModelScope.launch {
            try {
                val fetched = repo.photoDownloadUrls(missing)
                if (fetched.isNotEmpty()) {
                    _photoUrls.update { it + fetched }
                    PhotoUrlCache(getApplication()).merge(fetched)
                }
            } catch (_: Throwable) {
                // 链接获取失败不打断时间线；刷新/重进页面会再试
            }
        }
    }

    /** 刷新或草稿同步成功后清掉旧链接（签名约 120 秒过期）并重取当前有效记录的照片链接。 */
    private suspend fun refreshPhotoUrlsAfterSync() {
        try {
            val ids = repo.activePhotoFileIds()
            if (ids.isNotEmpty()) {
                val fetched = repo.photoDownloadUrls(ids)
                if (fetched.isNotEmpty()) {
                    // 不清空旧链接：签名 URL 变了但 Coil 缓存键是 fileId，界面不会闪占位或重新下载
                    _photoUrls.update { it + fetched }
                    PhotoUrlCache(getApplication()).merge(fetched)
                }
            }
        } catch (_: Throwable) {
            // 照片链接失败不影响文字时间线刷新
        }
    }

    /**
     * 单张照片签名链接失效后自动重取（M6 遗留：页面停留超过 2 分钟旧链接过期）。
     * 15 秒内同一 fileId 只重试一次，避免 onError 循环刷请求。
     */
    fun refreshPhotoUrl(fileId: String) {
        val now = System.currentTimeMillis()
        val last = photoRefreshAt[fileId]
        if (last != null && now - last < 15_000L) return
        photoRefreshAt[fileId] = now
        viewModelScope.launch {
            try {
                val fetched = repo.photoDownloadUrls(listOf(fileId))
                if (fetched.containsKey(fileId)) {
                    _photoUrls.update { it + fetched }
                    PhotoUrlCache(getApplication()).merge(fetched)
                }
            } catch (_: Throwable) {
                // 网络失败时保持占位，下次刷新/再次触发会重试
            }
        }
    }

    /** 手动重试本地失败草稿（M5）。 */
    fun retryPendingRecords() {
        if (_timeline.value.retrying) return
        viewModelScope.launch {
            _timeline.value = _timeline.value.copy(retrying = true)
            try {
                val result = repo.retryPendingRecords()
                _timeline.value = _timeline.value.copy(
                    retrying = false,
                    // 全部同步成功说明网络已恢复，清掉之前的离线刷新失败提示
                    offlineNotice = if (result.remaining == 0) null else _timeline.value.offlineNotice
                )
                when {
                    result.remaining > 0 ->
                        _events.tryEmit("还有 ${result.remaining} 条未同步，请检查网络后重试")
                    result.synced > 0 ->
                        _events.tryEmit("已同步 ${result.synced} 条草稿")
                    else ->
                        _events.tryEmit("没有需要同步的草稿")
                }
            } catch (e: Throwable) {
                _timeline.value = _timeline.value.copy(retrying = false)
                _events.tryEmit(e.toUserMessage())
            }
        }
    }

    // ---------------------------------------------------------------------
    // 纪念日
    // ---------------------------------------------------------------------

    fun updateAnniversaryTitle(value: String) {
        if (value.length > 40) return
        _anniversary.value = _anniversary.value.copy(title = value, error = null)
    }

    fun updateAnniversaryDate(value: String) {
        val filtered = value.filter { it.isDigit() || it == '-' }.take(10)
        _anniversary.value = _anniversary.value.copy(date = filtered, error = null)
    }

    fun toggleAnniversaryRepeat() {
        // 只有「其他」类型允许手动切换是否每年重复；在一起/生日/倒计时由类型固定
        if (_anniversary.value.kind != AnniversaryKind.OTHER) return
        _anniversary.value = _anniversary.value.copy(
            repeatYearly = !_anniversary.value.repeatYearly,
            error = null
        )
    }

    /** 点「＋ 新增」时展开表单，并按已有数据预选最可能想加的类型（在一起 → 生日 → 倒计时）。 */
    fun openAnniversaryForm() {
        if (_anniversary.value.saving) return
        val kind = suggestedKind()
        _anniversary.value = AnniversaryUiState(
            kind = kind,
            repeatYearly = AnniversaryKind.defaultRepeatYearly(kind, false),
            formOpen = true
        )
    }

    /** 收起表单并丢弃未保存的输入。 */
    fun closeAnniversaryForm() {
        if (_anniversary.value.saving) return
        _anniversary.value = AnniversaryUiState()
    }

    private fun suggestedKind(): String {
        val active = anniversaries.value.filter { !it.deleted }
        return when {
            active.none { it.kind == AnniversaryKind.TOGETHER } -> AnniversaryKind.TOGETHER
            active.none { it.kind == AnniversaryKind.BIRTHDAY } -> AnniversaryKind.BIRTHDAY
            else -> AnniversaryKind.COUNTDOWN
        }
    }

    fun selectAnniversaryKind(kind: String) {
        val normalized = AnniversaryKind.normalize(kind)
        val current = _anniversary.value
        // 已选日期不满足新类型的约束（如先选了下个月的倒计时再切到「在一起」）就清空，让用户重新选
        val parsed = AnniversaryMath.parseDate(current.date)
        val keepDate = parsed != null && AnniversaryDateRule.isAllowed(normalized, parsed, LocalDate.now())
        _anniversary.value = current.copy(
            kind = normalized,
            repeatYearly = AnniversaryKind.defaultRepeatYearly(normalized, current.repeatYearly),
            date = if (keepDate) current.date else "",
            error = null
        )
    }

    /** 切换生日归属：我 / 对方（显示为会话里「对 TA 的称呼」，未设置为「TA」）。 */
    fun selectBirthdayFor(value: String) {
        _anniversary.value = _anniversary.value.copy(
            birthdayFor = BirthdayFor.normalize(value),
            error = null
        )
    }

    fun addAnniversary() {
        val state = _anniversary.value
        val title = state.title.trim()
        if (title.isEmpty()) {
            _anniversary.value = state.copy(error = "先给这个日子起个名字吧")
            return
        }
        val parsed = AnniversaryMath.parseDate(state.date)
        if (parsed == null) {
            val hint = when (state.kind) {
                AnniversaryKind.BIRTHDAY -> "日期格式应为 YYYY-MM-DD，例如 2002-05-20"
                AnniversaryKind.COUNTDOWN -> "日期格式应为 YYYY-MM-DD，例如 2027-01-01"
                else -> "日期格式应为 YYYY-MM-DD，例如 2026-12-01"
            }
            _anniversary.value = state.copy(error = hint)
            return
        }
        val today = LocalDate.now()
        val active = anniversaries.value.filter { !it.deleted }
        when (state.kind) {
            AnniversaryKind.TOGETHER -> {
                if (active.any { it.kind == AnniversaryKind.TOGETHER }) {
                    _anniversary.value = state.copy(error = "已经有在一起纪念日了，可以直接删除旧的再重设")
                    return
                }
            }
        }
        if (!AnniversaryDateRule.isAllowed(state.kind, parsed, today)) {
            _anniversary.value = state.copy(
                error = AnniversaryDateRule.invalidMessage(state.kind) ?: "日期不符合当前类型"
            )
            return
        }
        if (state.saving) return
        viewModelScope.launch {
            _anniversary.value = _anniversary.value.copy(saving = true, error = null)
            try {
                val repeat = when (state.kind) {
                    AnniversaryKind.TOGETHER, AnniversaryKind.BIRTHDAY -> true
                    AnniversaryKind.COUNTDOWN -> false
                    else -> state.repeatYearly
                }
                repo.addAnniversary(
                    title,
                    parsed.toString(),
                    repeat,
                    state.kind,
                    if (state.kind == AnniversaryKind.BIRTHDAY) {
                        BirthdayFor.normalize(state.birthdayFor)
                    } else {
                        ""
                    }
                )
                // 今天命中的日子立即触发一次提醒检查（Worker 按日期去重）
                ReminderScheduler.runNow(getApplication())
                val nextKind = when (state.kind) {
                    AnniversaryKind.TOGETHER -> AnniversaryKind.BIRTHDAY
                    AnniversaryKind.BIRTHDAY -> AnniversaryKind.COUNTDOWN
                    AnniversaryKind.COUNTDOWN -> AnniversaryKind.COUNTDOWN
                    else -> AnniversaryKind.OTHER
                }
                _anniversary.value = AnniversaryUiState(
                    kind = nextKind,
                    repeatYearly = AnniversaryKind.defaultRepeatYearly(nextKind, false)
                )
                _events.tryEmit("纪念日已添加")
            } catch (e: Throwable) {
                _anniversary.value = _anniversary.value.copy(
                    saving = false,
                    error = e.toUserMessage()
                )
            }
        }
    }

    fun deleteAnniversary(id: String) {
        viewModelScope.launch {
            try {
                repo.deleteAnniversary(id)
                ReminderScheduler.runNow(getApplication())
                _events.tryEmit("纪念日已删除")
            } catch (e: Throwable) {
                _events.tryEmit(e.toUserMessage())
            }
        }
    }

    // ---------------------------------------------------------------------
    // 我的：头像 / 名片背景 / 对 TA 的称呼（M9）
    // ---------------------------------------------------------------------

    /** 换头像或名片背景（已裁剪好的位图）：压缩 ≤1MB → 上传云存储 → profile 记 fileId；拥堵时自动退避重试。 */
    fun updateProfileImage(bitmap: Bitmap, avatar: Boolean) {
        val state = _profile.value
        if (state.uploadingAvatar || state.uploadingBackground) {
            if (!bitmap.isRecycled) bitmap.recycle()
            return
        }
        val app = getApplication<Application>()
        viewModelScope.launch {
            _profile.value = if (avatar) {
                state.copy(uploadingAvatar = true, uploadRetrying = false, error = null)
            } else {
                state.copy(uploadingBackground = true, uploadRetrying = false, error = null)
            }
            try {
                val bytes = withContext(Dispatchers.IO) {
                    try {
                        ImageCompressor.compressBitmap(bitmap)
                    } finally {
                        if (!bitmap.isRecycled) bitmap.recycle()
                    }
                }
                val fileId = repo.uploadPhoto(bytes) {
                    val cur = _profile.value
                    if (!cur.uploadRetrying) {
                        _profile.value = cur.copy(uploadRetrying = true)
                        _events.tryEmit("网络拥挤，正在重试…")
                    }
                }
                repo.updateProfile(
                    avatarFileId = if (avatar) fileId else null,
                    backgroundFileId = if (avatar) null else fileId
                )
                _profile.value = ProfileUiState()
                _events.tryEmit(if (avatar) "头像已更新" else "名片背景已更新")
            } catch (e: Throwable) {
                _profile.value = _profile.value.copy(
                    uploadingAvatar = false,
                    uploadingBackground = false,
                    uploadRetrying = false,
                    error = e.toUserMessage()
                )
                _events.tryEmit(e.toUserMessage())
            }
        }
    }

    /** 设置/清空我对 TA 的称呼（≤16 字；空字符串表示恢复默认「TA」）。 */
    /** v4.3 纸片小人形象：保存我的性别（M/F/""）与身高（140..210，0=默认）。 */
    fun saveFigure(gender: String, heightCm: Int) {
        if (_profile.value.savingFigure) return
        val g = if (gender == "M" || gender == "F") gender else ""
        val h = if (heightCm == 0) 0 else heightCm.coerceIn(140, 210)
        viewModelScope.launch {
            _profile.value = _profile.value.copy(savingFigure = true, error = null)
            try {
                repo.updateProfile(gender = g, heightCm = h)
                _profile.value = _profile.value.copy(savingFigure = false)
                _events.tryEmit("小人形象已更新")
            } catch (e: Throwable) {
                _profile.value = _profile.value.copy(savingFigure = false, error = e.toUserMessage())
                _events.tryEmit(e.toUserMessage())
            }
        }
    }

    fun updatePartnerNickname(value: String) {
        if (_profile.value.savingNickname) return
        val name = value.trim().take(16)
        viewModelScope.launch {
            _profile.value = _profile.value.copy(savingNickname = true, error = null)
            try {
                repo.updateProfile(partnerNickname = name)
                _profile.value = _profile.value.copy(savingNickname = false)
                _events.tryEmit(if (name.isEmpty()) "已清空称呼，默认显示「TA」" else "已设置对 TA 的称呼：$name")
            } catch (e: Throwable) {
                _profile.value = _profile.value.copy(savingNickname = false, error = e.toUserMessage())
                _events.tryEmit(e.toUserMessage())
            }
        }
    }

    // ---------------------------------------------------------------------
    // 悄悄话（M9）：写信、拆封、删除
    // ---------------------------------------------------------------------

    fun updateWhisperDraft(value: String) {
        if (value.length > 300) return
        _whisper.value = _whisper.value.copy(draft = value, error = null)
    }

    fun selectWhisperPreset(index: Int) {
        val state = _whisper.value
        val custom = index == WhisperPresets.CUSTOM
        _whisper.value = state.copy(
            preset = index,
            // v4.3.4 自定义改日历/时间选择器：首次切到自定义时给一个默认日期（明天）与时间（21:00）
            customDate = if (custom && state.customDate.isBlank()) LocalDate.now().plusDays(1).toString() else state.customDate,
            customTime = if (custom && state.customTime.isBlank()) "21:00" else state.customTime,
            error = null
        )
    }

    fun updateWhisperCustomDate(value: String) {
        val filtered = value.filter { it.isDigit() || it == '-' }.take(10)
        _whisper.value = _whisper.value.copy(customDate = filtered, error = null)
    }

    fun updateWhisperCustomTime(value: String) {
        val filtered = value.filter { it.isDigit() || it == ':' }.take(5)
        _whisper.value = _whisper.value.copy(customTime = filtered, error = null)
    }

    fun attachWhisperPhoto(uri: Uri) {
        if (_whisper.value.attachingPhoto || _whisper.value.sending) return
        val app = getApplication<Application>()
        viewModelScope.launch {
            _whisper.value = _whisper.value.copy(attachingPhoto = true, uploadRetrying = false, error = null)
            try {
                val bytes = withContext(Dispatchers.IO) {
                    ImageCompressor.compressToJpeg(app, uri)
                }
                val fileId = repo.uploadPhoto(bytes) {
                    val cur = _whisper.value
                    if (cur.attachingPhoto && !cur.uploadRetrying) {
                        _whisper.value = cur.copy(uploadRetrying = true)
                        _events.tryEmit("网络拥挤，正在重试…")
                    }
                }
                _whisper.value = _whisper.value.copy(
                    attachingPhoto = false,
                    uploadRetrying = false,
                    attachedFileId = fileId,
                    attachedPreviewUri = uri.toString()
                )
            } catch (e: Throwable) {
                _whisper.value = _whisper.value.copy(attachingPhoto = false, uploadRetrying = false)
                _events.tryEmit(e.toUserMessage())
            }
        }
    }

    fun removeWhisperPhoto() {
        if (_whisper.value.attachingPhoto) return
        _whisper.value = _whisper.value.copy(attachedFileId = null, attachedPreviewUri = null)
    }

    fun resetWhisperForm() {
        if (_whisper.value.sending) return
        _whisper.value = WhisperUiState()
    }

    fun submitWhisper() {
        val state = _whisper.value
        val content = state.draft.trim()
        if (content.isEmpty() && state.attachedFileId == null) {
            _whisper.value = state.copy(error = "写一句想说的话，或者放一张照片")
            return
        }
        if (state.sending) return
        val now = LocalDateTime.now()
        val unlockAt = WhisperPresets.resolve(
            state.preset, now, ZoneId.systemDefault(), state.customDate, state.customTime
        )
        if (unlockAt == null) {
            val msg = if (state.preset == WhisperPresets.CUSTOM) {
                "请选择未来的日期和时间"
            } else {
                "解锁时间必须晚于现在"
            }
            _whisper.value = state.copy(error = msg)
            return
        }
        viewModelScope.launch {
            _whisper.value = _whisper.value.copy(sending = true, error = null)
            try {
                repo.createWhisper(content, state.attachedFileId, unlockAt)
                _whisper.value = WhisperUiState()
                _events.tryEmit("悄悄话已封存，到时间 TA 才能拆开")
            } catch (e: Throwable) {
                _whisper.value = _whisper.value.copy(sending = false, error = e.toUserMessage())
            }
        }
    }

    fun openWhisper(id: String) {
        if (_whisper.value.openingId != null) return
        viewModelScope.launch {
            _whisper.value = _whisper.value.copy(openingId = id)
            try {
                repo.openWhisper(id)
                _whisper.value = _whisper.value.copy(openingId = null)
                _events.tryEmit("拆开了一封悄悄话")
            } catch (e: Throwable) {
                _whisper.value = _whisper.value.copy(openingId = null)
                _events.tryEmit(e.toUserMessage())
            }
        }
    }

    /** 静默刷新悄悄话列表（进入悄悄话页时调用，失败不弹错）。 */
    fun refreshWhispers() {
        viewModelScope.launch {
            try {
                repo.refreshWhispers()
            } catch (_: Throwable) {
                // 若登录态失效，ApiClient 自己会处理；这里不打断界面
            }
        }
    }

    fun deleteWhisper(id: String) {
        if (_whisper.value.deletingId != null) return
        viewModelScope.launch {
            _whisper.value = _whisper.value.copy(deletingId = id)
            try {
                repo.deleteWhisper(id)
                _whisper.value = _whisper.value.copy(deletingId = null)
                _events.tryEmit("已删除悄悄话")
            } catch (e: Throwable) {
                _whisper.value = _whisper.value.copy(deletingId = null)
                _events.tryEmit(e.toUserMessage())
            }
        }
    }

    // ---------------------------------------------------------------------
    // v4.2 我们的星空：每日点亮
    // ---------------------------------------------------------------------

    /** 切到「空间」页时静默刷新点亮记录（失败不弹错，401 由 ApiClient 处理）。 */
    fun refreshSpace() {
        viewModelScope.launch {
            try {
                repo.refreshCheckins()
            } catch (_: Throwable) {
                // 不打断界面，下次刷新/轮询会再试
            }
        }
    }

    /** 点亮今天自己的那颗星（每人每天一次；已点亮则不重复请求）。 */
    fun lightToday() {
        if (_space.value.lighting) return
        val session = (sessionState.value as? SessionState.LoggedIn)?.session ?: return
        val today = LocalDate.now().toString()
        if (checkins.value.any { it.uid == session.uid && it.date == today }) return
        viewModelScope.launch {
            _space.value = _space.value.copy(lighting = true, error = null)
            try {
                repo.checkIn(today)
                _space.value = _space.value.copy(lighting = false, error = null)
            } catch (e: Throwable) {
                _space.value = _space.value.copy(lighting = false, error = e.toUserMessage())
                _events.tryEmit(e.toUserMessage())
            }
        }
    }

    companion object {
        private val EMAIL_REGEX = Regex("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")
    }
}
