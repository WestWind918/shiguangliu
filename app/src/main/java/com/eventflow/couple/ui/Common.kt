package com.eventflow.couple.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.eventflow.couple.domain.AnniversaryMath
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.ZonedDateTime

/**
 * 跨零点自动刷新“今天”：回到前台时重算，并定时到下个本地零点（多等 0.5s 兜底）。
 * 纪念日页与时间线「那年今日」共用。
 */
@Composable
fun rememberToday(): LocalDate {
    val owner = LocalLifecycleOwner.current
    val today = remember { mutableStateOf(LocalDate.now()) }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                today.value = LocalDate.now()
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(AnniversaryMath.millisUntilNextMidnight(ZonedDateTime.now()) + 500L)
            today.value = LocalDate.now()
        }
    }
    return today.value
}

@Composable
fun LogoutConfirmDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("退出登录？") },
        text = { Text("退出后需要重新用邮箱验证码登录，本地缓存的时间线也会清空（云端数据不受影响）。") },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("退出", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}
