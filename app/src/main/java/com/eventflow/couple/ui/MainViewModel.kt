package com.eventflow.couple.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.eventflow.couple.EventFlowApp
import com.eventflow.couple.data.ApiException
import com.eventflow.couple.data.ImageCompressor
import com.eventflow.couple.data.toUserMessage
import com.eventflow.couple.data.db.AnniversaryEntity
import com.eventflow.couple.data.db.RecordEntity
import com.eventflow.couple.data.db.RecordSyncState
import com.eventflow.couple.data.db.SessionEntity
import com.eventflow.couple.domain.AnniversaryMath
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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    val attachedFileId: String? = null,
    val attachedPreviewUri: String? = null,
    val draft: String = "",
    val mood: String = ""
)

data class AnniversaryUiState(
    val title: String = "",
    val date: String = "",
    val repeatYearly: Boolean = false,
    val saving: Boolean = false,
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

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val events: SharedFlow<String> = _events.asSharedFlow()

    private var cooldownJob: Job? = null
    private var bootJob: Job? = null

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
                }
            }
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
                        offlineNotice = null
                    )
                    _events.tryEmit("已记下这一刻")
                } else {
                    _timeline.value = _timeline.value.copy(
                        sending = false,
                        draft = "",
                        mood = "",
                        attachedFileId = null,
                        attachedPreviewUri = null
                    )
                    _events.tryEmit("网络不可用，已存为待同步草稿")
                }
            } catch (e: Throwable) {
                _timeline.value = _timeline.value.copy(sending = false)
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

    /** 选图后：压缩到 ≤1.9MB JPEG → 上传云存储拿 fileId；照片上传需在线。 */
    fun attachPhoto(uri: Uri) {
        if (_timeline.value.attachingPhoto || _timeline.value.sending) return
        val app = getApplication<Application>()
        viewModelScope.launch {
            _timeline.value = _timeline.value.copy(attachingPhoto = true)
            try {
                val bytes = withContext(Dispatchers.IO) {
                    ImageCompressor.compressToJpeg(app, uri)
                }
                val fileId = repo.uploadPhoto(bytes)
                _timeline.value = _timeline.value.copy(
                    attachingPhoto = false,
                    attachedFileId = fileId,
                    attachedPreviewUri = uri.toString()
                )
                _events.tryEmit("照片已上传")
            } catch (e: Throwable) {
                _timeline.value = _timeline.value.copy(attachingPhoto = false)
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
                }
            } catch (_: Throwable) {
                // 链接获取失败不打断时间线；刷新/重进页面会再试
            }
        }
    }

    /** 刷新或草稿同步成功后清掉旧链接（签名约 120 秒过期）并重取当前有效记录的照片链接。 */
    private suspend fun refreshPhotoUrlsAfterSync() {
        try {
            _photoUrls.value = emptyMap()
            val ids = repo.activePhotoFileIds()
            if (ids.isNotEmpty()) {
                _photoUrls.value = repo.photoDownloadUrls(ids)
            }
        } catch (_: Throwable) {
            // 照片链接失败不影响文字时间线刷新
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
        _anniversary.value = _anniversary.value.copy(
            repeatYearly = !_anniversary.value.repeatYearly,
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
            _anniversary.value = state.copy(error = "日期格式应为 YYYY-MM-DD，例如 2026-12-25")
            return
        }
        if (state.saving) return
        viewModelScope.launch {
            _anniversary.value = _anniversary.value.copy(saving = true, error = null)
            try {
                repo.addAnniversary(title, parsed.toString(), state.repeatYearly)
                _anniversary.value = AnniversaryUiState()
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
                _events.tryEmit("纪念日已删除")
            } catch (e: Throwable) {
                _events.tryEmit(e.toUserMessage())
            }
        }
    }

    companion object {
        private val EMAIL_REGEX = Regex("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")
    }
}
