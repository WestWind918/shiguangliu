package com.eventflow.couple.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.eventflow.couple.EventFlowApp
import com.eventflow.couple.data.ApiException
import com.eventflow.couple.data.toUserMessage
import com.eventflow.couple.data.db.RecordEntity
import com.eventflow.couple.data.db.SessionEntity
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
import kotlinx.coroutines.launch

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
    val draft: String = "",
    val mood: String = ""
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val repo = (application as EventFlowApp).repository

    val sessionState: StateFlow<SessionState> = repo.session
        .map { if (it == null) SessionState.LoggedOut else SessionState.LoggedIn(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, SessionState.Loading)

    val records: StateFlow<List<RecordEntity>> = repo.records
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private val _login = MutableStateFlow(LoginUiState())
    val login: StateFlow<LoginUiState> = _login.asStateFlow()

    private val _boot = MutableStateFlow(BootUiState())
    val boot: StateFlow<BootUiState> = _boot.asStateFlow()

    private val _pair = MutableStateFlow(PairUiState())
    val pair: StateFlow<PairUiState> = _pair.asStateFlow()

    private val _timeline = MutableStateFlow(TimelineUiState())
    val timeline: StateFlow<TimelineUiState> = _timeline.asStateFlow()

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
                repo.refreshTimeline()
                _timeline.value = _timeline.value.copy(refreshing = false, offlineNotice = null)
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
        if (content.isEmpty() || state.sending) return
        viewModelScope.launch {
            _timeline.value = _timeline.value.copy(sending = true)
            try {
                repo.addRecord(content, state.mood)
                _timeline.value = _timeline.value.copy(sending = false, draft = "", mood = "")
                _events.tryEmit("已记下这一刻")
            } catch (e: Throwable) {
                _timeline.value = _timeline.value.copy(sending = false)
                _events.tryEmit(e.toUserMessage())
            }
        }
    }

    companion object {
        private val EMAIL_REGEX = Regex("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")
    }
}
