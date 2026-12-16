package com.eventflow.couple.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

private val CELEBRATION_COLORS = listOf(
    Color(0xFFE05B6D),
    Color(0xFFF08A7A),
    Color(0xFFFFB4A2),
    Color(0xFFFFF3E8)
)

private data class HeartParticle(
    val x: Float,
    val delay: Float,
    val size: Float,
    val drift: Float,
    val sway: Float,
    val alpha: Float,
    val colorIndex: Int
)

/**
 * 生日 / 里程碑当天的轻量爱心彩蛋：进入画面时播放一次（约 2.4s），播完停住不循环。
 * 只是瞬时动画，不常驻耗电；父容器需要有形状裁剪（Card / clip）避免粒子溢出。
 *
 * @param falling true=从上方飘落（生日卡等普通卡片）；false=从下方升起（已渐变色的里程碑主卡）
 */
@Composable
fun HeartCelebration(
    active: Boolean,
    modifier: Modifier = Modifier,
    falling: Boolean = false,
    count: Int = 14,
    durationMillis: Int = 2400
) {
    if (!active) return
    val particles = remember(count) {
        val random = Random(count * 31 + 7)
        List(count) {
            HeartParticle(
                x = 0.08f + random.nextFloat() * 0.84f,
                delay = random.nextFloat() * 0.28f,
                size = 9f + random.nextFloat() * 9f,
                drift = 3f + random.nextFloat() * 9f,
                sway = 0.6f + random.nextFloat() * 1.6f,
                alpha = 0.65f + random.nextFloat() * 0.35f,
                colorIndex = random.nextInt(CELEBRATION_COLORS.size)
            )
        }
    }
    val progress = remember { Animatable(0f) }
    LaunchedEffect(active) {
        progress.snapTo(0f)
        progress.animateTo(1f, tween(durationMillis, easing = LinearEasing))
    }
    Canvas(modifier = modifier) {
        val p = progress.value
        val w = size.width
        val h = size.height
        particles.forEach { pt ->
            val local = ((p - pt.delay) / (1f - pt.delay)).coerceIn(0f, 1f)
            if (local <= 0f || local >= 1f) return@forEach
            val y = if (falling) (-0.08f + 1.2f * local) * h
            else (1.08f - 1.2f * local) * h
            val x = pt.x * w + sin(local * 2f * PI.toFloat() * pt.sway + pt.delay * 9f) * pt.drift * density
            val alpha = sin(local * PI).toFloat().coerceIn(0f, 1f) * pt.alpha
            drawHeart(
                center = Offset(x, y),
                radius = pt.size * density * (0.65f + 0.35f * local),
                color = CELEBRATION_COLORS[pt.colorIndex],
                alpha = alpha
            )
        }
    }
}

/** 画一颗爱心：center 是中心，radius 约等于半宽。 */
private fun DrawScope.drawHeart(center: Offset, radius: Float, color: Color, alpha: Float = 1f) {
    val r = radius
    val path = Path().apply {
        moveTo(center.x, center.y + r * 0.92f)
        cubicTo(
            center.x - r * 1.35f, center.y - r * 0.10f,
            center.x - r * 0.72f, center.y - r * 1.15f,
            center.x, center.y - r * 0.42f
        )
        cubicTo(
            center.x + r * 0.72f, center.y - r * 1.15f,
            center.x + r * 1.35f, center.y - r * 0.10f,
            center.x, center.y + r * 0.92f
        )
        close()
    }
    drawPath(path, color = color.copy(alpha = alpha))
}

/**
 * 拆信封动画：全屏暗色遮罩 + 信封翻盖掀开 + 爱心飞出，约 1.3s 后回调 [onFinished]。
 * 调用方用可见性与一个 ID 控制；请求本身仍走原有 onOpen（联网校验收件人/到点）。
 */
@Composable
fun WhisperOpenOverlay(
    visible: Boolean,
    onFinished: () -> Unit
) {
    if (!visible) return
    val progress = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        progress.animateTo(1f, tween(1300, easing = FastOutSlowInEasing))
        onFinished()
    }
    Dialog(
        onDismissRequest = { },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = false,
            dismissOnClickOutside = false
        )
    ) {
        val p = progress.value
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0x991A0F0D)),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    modifier = Modifier
                        .size(200.dp)
                        .graphicsLayer {
                            val pop = 1f + 0.08f * sin(p * PI).toFloat()
                            scaleX = pop
                            scaleY = pop
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawEnvelopeOpening(p)
                    }
                }
                Spacer(Modifier.height(18.dp))
                Text(
                    text = if (p < 0.6f) "正在拆开悄悄话…" else "拆开啦",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "TA 写给你的话，终于可以看了",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.75f)
                )
            }
        }
    }
}

/**
 * 信封拆开绘制：
 * - 0.00–0.25：信封轻微晃动，封口小红心还在
 * - 0.22–0.60：翻盖从合上（尖朝下）掀到打开（尖朝上），封口红心淡出
 * - 0.35 起：从信封口向外扩散一圈光晕
 * - 0.42 起：爱心从信封口呈扇形飞出并淡出
 */
private fun DrawScope.drawEnvelopeOpening(p: Float) {
    val w = size.width
    val h = size.height
    val envW = w * 0.66f
    val envH = envW * 0.68f
    val left = (w - envW) / 2f
    val top = h * 0.40f
    val cx = w / 2f
    val bodyTop = top + envH * 0.30f
    val bodyH = envH * 0.70f

    // 光晕
    if (p > 0.35f) {
        val t = ((p - 0.35f) / 0.65f).coerceIn(0f, 1f)
        drawCircle(
            color = Color(0xFFFFE3D8).copy(alpha = (1f - t) * 0.35f),
            radius = envW * (0.35f + 0.8f * t),
            center = Offset(cx, bodyTop + bodyH * 0.2f)
        )
    }

    // 爱心扇形飞出
    val burstStart = 0.42f
    if (p > burstStart) {
        val t = ((p - burstStart) / (1f - burstStart)).coerceIn(0f, 1f)
        for (i in 0 until 12) {
            val angle = (-160f + i * (140f / 11f)) * (PI.toFloat() / 180f)
            val spread = 0.30f + 0.70f * t
            val dist = envH * 1.1f * spread
            val x = cx + cos(angle) * dist
            val y = bodyTop + bodyH * 0.25f + sin(angle) * dist - envH * 0.25f * t
            val alpha = (1f - t).coerceIn(0f, 1f) * 0.95f
            drawHeart(
                center = Offset(x, y),
                radius = (5f + (i % 3) * 2.5f) * density,
                color = CELEBRATION_COLORS[i % CELEBRATION_COLORS.size],
                alpha = alpha
            )
        }
    }

    // 晃动：翻盖开始掀开时不再晃
    val wiggleAmount = (1f - ((p - 0.2f).coerceAtLeast(0f) / 0.25f).coerceIn(0f, 1f))
    val wiggle = sin(p * PI.toFloat() * 4f) * wiggleAmount * 4f * density
    val envLeft = left + wiggle

    // 信封背面（内衬）
    drawRoundRect(
        color = Color(0xFFE8B99B),
        topLeft = Offset(envLeft, bodyTop),
        size = Size(envW, bodyH),
        cornerRadius = CornerRadius(envW * 0.09f)
    )
    // 信封正面口袋
    drawRoundRect(
        color = Color(0xFFFFF1E4),
        topLeft = Offset(envLeft, bodyTop),
        size = Size(envW, bodyH),
        cornerRadius = CornerRadius(envW * 0.09f)
    )
    // 口袋的 V 形折线
    val crease = Path().apply {
        moveTo(envLeft + envW * 0.04f, bodyTop + bodyH * 0.98f)
        lineTo(cx + wiggle, bodyTop + bodyH * 0.48f)
        lineTo(envLeft + envW * 0.96f, bodyTop + bodyH * 0.98f)
    }
    drawPath(
        path = crease,
        color = Color(0xFFDDAE92).copy(alpha = 0.55f),
        style = Stroke(width = 1.5f * density)
    )

    // 翻盖：0=合上（尖在信封中部），1=打开（尖在信封上方）
    val flapT = ((p - 0.22f) / 0.38f).coerceIn(0f, 1f)
    val eased = FastOutSlowInEasing.transform(flapT)
    val apexClosed = bodyTop + bodyH * 0.52f
    val apexOpen = bodyTop - bodyH * 0.78f
    val apexY = apexClosed + (apexOpen - apexClosed) * eased
    val flap = Path().apply {
        moveTo(envLeft, bodyTop)
        lineTo(cx + wiggle, apexY)
        lineTo(envLeft + envW, bodyTop)
        close()
    }
    drawPath(path = flap, color = Color(0xFFF6D3B8))
    drawPath(
        path = flap,
        color = Color(0xFFD9A88C).copy(alpha = 0.7f),
        style = Stroke(width = 1.5f * density)
    )

    // 封口小红心：掀盖时淡出
    val sealAlpha = (1f - eased).coerceIn(0f, 1f)
    if (sealAlpha > 0f) {
        drawHeart(
            center = Offset(cx + wiggle, bodyTop + bodyH * 0.22f),
            radius = envW * 0.085f,
            color = Color(0xFFE05B6D),
            alpha = sealAlpha
        )
    }
}
