package com.eventflow.couple.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.eventflow.couple.domain.CoupleAction
import com.eventflow.couple.domain.CoupleFigure
import kotlinx.coroutines.delay

// 纸片小人配色（v4.3.1）：男生=雾蓝、女生=暖珊瑚、中性=米杏；深色夜空下浅色平涂更清楚
private val SKIN = Color(0xFFF7DBC4)
private val SKIN_SHADE = Color(0xFFE8C3A8)
private val BLUSH = Color(0x66E88A96)
private val EYE = Color(0xFF3C3147)
private val LEG = Color(0xFF45405C)
private val SHOE = Color(0xFF2F2A3E)
private val MALE_OUTFIT = Color(0xFF93AEDC)
private val MALE_ARM = Color(0xFF839DCB)
private val MALE_HAIR = Color(0xFF3E3B54)
private val FEMALE_OUTFIT = Color(0xFFEAA9AD)
private val FEMALE_ARM = Color(0xFFDE9CA2)
private val FEMALE_HAIR = Color(0xFF4C3442)
private val NEUTRAL_OUTFIT = Color(0xFFDACAB6)
private val NEUTRAL_ARM = Color(0xFFCAB8A1)
private val NEUTRAL_HAIR = Color(0xFF4B4239)

private data class FigurePalette(
    val outfit: Color,
    val arm: Color,
    val hair: Color,
    val longHair: Boolean,
    val dress: Boolean
)

private fun paletteOf(gender: String): FigurePalette = when (gender) {
    "M" -> FigurePalette(MALE_OUTFIT, MALE_ARM, MALE_HAIR, longHair = false, dress = false)
    "F" -> FigurePalette(FEMALE_OUTFIT, FEMALE_ARM, FEMALE_HAIR, longHair = true, dress = true)
    else -> FigurePalette(NEUTRAL_OUTFIT, NEUTRAL_ARM, NEUTRAL_HAIR, longHair = false, dress = false)
}

/** 一个小人的几何尺寸（像素，脚底在 groundY，身高 h 已按 170cm 等比缩放）。 */
private data class Geom(
    val x: Float,
    val groundY: Float,
    val h: Float,
    val headR: Float,
    val headCy: Float,
    val torsoTop: Float,
    val torsoBottom: Float,
    val shoulderY: Float,
    val bodyHalf: Float,
    val facing: Float // 站左边朝右 = +1，站右边朝左 = -1
) {
    val headTop: Float get() = headCy - headR
    val innerShoulder: Offset get() = Offset(x + facing * bodyHalf * 0.70f, shoulderY)
    val outerShoulder: Offset get() = Offset(x - facing * bodyHalf * 0.70f, shoulderY)
    val innerHandIdle: Offset get() = Offset(x + facing * h * 0.215f, shoulderY + h * 0.26f)
    val outerHandIdle: Offset get() = Offset(x - facing * h * 0.215f, shoulderY + h * 0.26f)
}

/**
 * 星空下的纸片小人（v4.3.1）：
 * - 低精度 2D 平涂拼贴（头/身/裙/腿/鞋/双臂都是简单图形，无骨骼、无 3D，不会穿模）；
 * - 当天两人都点亮（同框）后，默认就**常驻牵着手**；只有一个人点亮时两人自然分开站；
 * - 点一下小人轮换动作：抱一下 → 击个掌 → 摸摸头（身高差 ≥12cm 才出）→ 牵着手，播完回到默认状态；
 * - 动作是一次性补间（约 0.42s 进、停 1.5s、0.38s 回），不常驻耗电。
 */
@Composable
fun CoupleStage(
    myGender: String,
    myHeightCm: Int,
    partnerGender: String,
    partnerHeightCm: Int,
    holdingHands: Boolean,
    modifier: Modifier = Modifier
) {
    var sequence by remember { mutableStateOf(CoupleAction.HOLD) }
    var shown by remember { mutableStateOf<CoupleAction?>(null) }
    var taps by remember { mutableStateOf(0) }
    var showHint by remember { mutableStateOf(true) }
    val pose = remember { Animatable(0f) }
    val canPat = remember(myHeightCm, partnerHeightCm) {
        CoupleFigure.canHeadPat(myHeightCm, partnerHeightCm)
    }
    val meTaller = remember(myHeightCm, partnerHeightCm) {
        CoupleFigure.meIsTaller(myHeightCm, partnerHeightCm)
    }

    LaunchedEffect(taps) {
        if (taps == 0) return@LaunchedEffect
        showHint = false
        val next = CoupleFigure.nextAction(sequence, canPat)
        sequence = next
        shown = next
        pose.snapTo(0f)
        pose.animateTo(1f, tween(420, easing = FastOutSlowInEasing))
        delay(if (next == CoupleAction.HOLD) 900 else 1500)
        pose.animateTo(0f, tween(380, easing = FastOutSlowInEasing))
        shown = null
    }

    BoxWithConstraints(modifier = modifier) {
        val captionTop = maxHeight * 0.46f
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures { pos ->
                        // 只响应小人站位区（下半区中间那段），上方星空与底部文案区不误触
                        if (pos.y in (size.height * 0.45f)..(size.height * 0.84f)) taps += 1
                    }
                }
        ) {
            val groundY = size.height * 0.77f
            val centerX = size.width * 0.5f
            val baseH = 108.dp.toPx()
            val myH = baseH * CoupleFigure.heightScale(myHeightCm)
            val taH = baseH * CoupleFigure.heightScale(partnerHeightCm)

            val action = shown
            val actionPose = if (action == null) 0f else pose.value
            // 间距：同框后默认牵手（靠得近）；未同框时自然分开站
            val idleGapFactor = if (holdingHands) 0.172f else 0.205f
            val targetGapFactor = when (action) {
                CoupleAction.HUG -> 0.132f
                CoupleAction.HIGH_FIVE, CoupleAction.HEAD_PAT -> 0.160f
                CoupleAction.HOLD -> 0.172f
                null -> idleGapFactor
            }
            val gap = size.width * (idleGapFactor + (targetGapFactor - idleGapFactor) * actionPose)
            val myX = centerX - gap / 2f
            val taX = centerX + gap / 2f

            val me = geomOf(myX, groundY, myH, facing = 1f)
            val ta = geomOf(taX, groundY, taH, facing = -1f)
            val myPal = paletteOf(myGender)
            val taPal = paletteOf(partnerGender)

            // 脚下一圈很淡的暖光，把纸片人从深色夜空里托起来
            val liftCenter = Offset(centerX, groundY - baseH * 0.55f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0x26FFE2B8), Color(0x10FFE2B8), Color.Transparent),
                    center = liftCenter,
                    radius = size.width * 0.46f
                ),
                radius = size.width * 0.46f,
                center = liftCenter
            )

            drawShadow(me)
            drawShadow(ta)
            drawFigureBody(me, myPal)
            drawFigureBody(ta, taPal)

            val midX = (myX + taX) / 2f
            val shorterShoulder = minOf(me.shoulderY, ta.shoulderY)
            val shortH = minOf(me.h, ta.h)
            val holdMy = Offset(midX - 1.5.dp.toPx(), shorterShoulder + shortH * 0.22f)
            val holdTa = Offset(midX + 1.5.dp.toPx(), shorterShoulder + shortH * 0.22f)

            var targetMy = me.innerHandIdle
            var targetTa = ta.innerHandIdle
            var handT = actionPose
            when (action) {
                null -> if (holdingHands) {
                    targetMy = holdMy
                    targetTa = holdTa
                    handT = 1f
                }
                CoupleAction.HOLD -> {
                    targetMy = holdMy
                    targetTa = holdTa
                }
                CoupleAction.HUG -> {
                    // 手臂从对方身侧环过去，落在对方背后（画在身体前面），不交叉身体
                    targetMy = Offset(taX + ta.bodyHalf * 0.55f, ta.shoulderY + ta.h * 0.10f)
                    targetTa = Offset(myX - me.bodyHalf * 0.55f, me.shoulderY + me.h * 0.10f)
                }
                CoupleAction.HIGH_FIVE -> {
                    val handY = minOf(me.headTop, ta.headTop) - 12.dp.toPx()
                    targetMy = Offset(midX - 2.dp.toPx(), handY)
                    targetTa = Offset(midX + 2.dp.toPx(), handY)
                }
                CoupleAction.HEAD_PAT -> {
                    if (meTaller) {
                        targetMy = Offset(taX + 4.dp.toPx(), ta.headTop - 2.dp.toPx())
                    } else {
                        targetTa = Offset(myX - 4.dp.toPx(), me.headTop - 2.dp.toPx())
                    }
                }
            }
            val myHand = lerpOffset(me.innerHandIdle, targetMy, handT)
            val taHand = lerpOffset(ta.innerHandIdle, targetTa, handT)

            val myOuterHand = when (action) {
                CoupleAction.HUG -> lerpOffset(
                    me.outerHandIdle,
                    Offset(taX - ta.bodyHalf * 0.34f, ta.shoulderY + ta.h * 0.17f),
                    actionPose
                )
                else -> me.outerHandIdle
            }
            val taOuterHand = when (action) {
                CoupleAction.HUG -> lerpOffset(
                    ta.outerHandIdle,
                    Offset(myX + me.bodyHalf * 0.34f, me.shoulderY + me.h * 0.17f),
                    actionPose
                )
                else -> ta.outerHandIdle
            }
            drawArm(me.outerShoulder, myOuterHand, myPal.arm, me.h, back = true)
            drawArm(ta.outerShoulder, taOuterHand, taPal.arm, ta.h, back = true)
            drawArm(me.innerShoulder, myHand, myPal.arm, me.h, back = false)
            drawArm(ta.innerShoulder, taHand, taPal.arm, ta.h, back = false)

            // 动作小特效：击掌小闪光 / 摸头暖光 / 拥抱冒爱心
            if (action == CoupleAction.HIGH_FIVE && actionPose > 0.6f) {
                val star = Offset(midX, minOf(me.headTop, ta.headTop) - 14.dp.toPx())
                val k = ((actionPose - 0.6f) / 0.4f).coerceIn(0f, 1f)
                drawSparkle(star, 10.dp.toPx() * (0.6f + 0.4f * k), Color(0xFFFFE7B8).copy(alpha = 0.85f * k))
            }
            if (action == CoupleAction.HEAD_PAT && actionPose > 0.6f) {
                val target = if (meTaller) Offset(taX, ta.headTop) else Offset(myX, me.headTop)
                val k = ((actionPose - 0.6f) / 0.4f).coerceIn(0f, 1f)
                drawCircle(Color(0xFFFFE7B8).copy(alpha = 0.24f * k), radius = 11.dp.toPx(), center = target)
                drawCircle(Color(0xFFFFF3D9).copy(alpha = 0.72f * k), radius = 2.4.dp.toPx(), center = target)
            }
            if (action == CoupleAction.HUG && actionPose > 0.45f) {
                val k = ((actionPose - 0.45f) / 0.55f).coerceIn(0f, 1f)
                val heartY = minOf(me.headTop, ta.headTop) - 14.dp.toPx() - 4.dp.toPx() * k
                drawHeart(Offset(midX, heartY), 8.dp.toPx(), Color(0xFFFF9AA8).copy(alpha = 0.92f * k))
                drawHeart(
                    Offset(midX - 14.dp.toPx() * k, heartY + 6.dp.toPx()),
                    5.dp.toPx(),
                    Color(0xFFFFB3BD).copy(alpha = 0.7f * k)
                )
            }
        }

        val caption = when {
            shown != null -> shown?.label
            showHint -> if (holdingHands) "牵着手 · 点点我们" else "点点我们"
            else -> null
        }
        if (caption != null) {
            Text(
                text = caption,
                style = androidx.compose.material3.MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (showHint) Color.White.copy(alpha = 0.66f) else Color(0xFFFFF0DA),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = captionTop)
                    .background(Color(0x33FFFFFF), RoundedCornerShape(50))
                    .padding(horizontal = 12.dp, vertical = 5.dp)
            )
        }
    }
}

private fun geomOf(x: Float, groundY: Float, h: Float, facing: Float): Geom {
    val headR = h * 0.150f
    val headCy = groundY - h + headR
    val torsoTop = headCy + headR + h * 0.012f
    return Geom(
        x = x,
        groundY = groundY,
        h = h,
        headR = headR,
        headCy = headCy,
        torsoTop = torsoTop,
        torsoBottom = groundY - h * 0.27f,
        shoulderY = torsoTop + h * 0.12f,
        bodyHalf = h * 0.155f,
        facing = facing
    )
}

private fun DrawScope.drawShadow(g: Geom) {
    drawOval(
        color = Color.Black.copy(alpha = 0.16f),
        topLeft = Offset(g.x - g.h * 0.26f, g.groundY - g.h * 0.02f),
        size = Size(g.h * 0.52f, g.h * 0.10f)
    )
    drawOval(
        color = Color.Black.copy(alpha = 0.20f),
        topLeft = Offset(g.x - g.h * 0.19f, g.groundY - g.h * 0.005f),
        size = Size(g.h * 0.38f, g.h * 0.07f)
    )
}

private fun DrawScope.drawFigureBody(g: Geom, pal: FigurePalette) {
    // 腿 + 小鞋子
    val legW = g.h * 0.09f
    for (sign in listOf(-1f, 1f)) {
        drawLine(
            color = LEG,
            start = Offset(g.x + sign * g.h * 0.075f, g.torsoBottom - g.h * 0.02f),
            end = Offset(g.x + sign * g.h * 0.075f, g.groundY - g.h * 0.065f),
            strokeWidth = legW,
            cap = StrokeCap.Round
        )
        drawOval(
            color = SHOE,
            topLeft = Offset(
                g.x + sign * g.h * 0.075f - g.h * 0.075f + g.facing * g.h * 0.015f,
                g.groundY - g.h * 0.085f
            ),
            size = Size(g.h * 0.15f, g.h * 0.075f)
        )
    }
    // 女生长发（在身体后面）
    if (pal.longHair) {
        drawRoundRect(
            color = pal.hair,
            topLeft = Offset(g.x - g.headR * 1.16f, g.headCy - g.headR * 0.55f),
            size = Size(g.headR * 2.32f, g.h * 0.40f),
            cornerRadius = CornerRadius(g.headR * 0.9f, g.headR * 0.9f)
        )
    }
    // 身体：女生裙子 / 男生上衣 + 下摆
    val waistY = g.torsoTop + (g.torsoBottom - g.torsoTop) * 0.48f
    if (pal.dress) {
        drawRoundRect(
            color = pal.outfit,
            topLeft = Offset(g.x - g.bodyHalf, g.torsoTop),
            size = Size(g.bodyHalf * 2f, waistY - g.torsoTop + g.h * 0.04f),
            cornerRadius = CornerRadius(g.bodyHalf * 0.72f, g.bodyHalf * 0.72f)
        )
        val hemY = g.torsoBottom + g.h * 0.035f
        val skirt = Path().apply {
            moveTo(g.x - g.bodyHalf * 0.92f, waistY)
            lineTo(g.x - g.bodyHalf * 1.42f, hemY - g.h * 0.02f)
            quadraticBezierTo(g.x, hemY + g.h * 0.075f, g.x + g.bodyHalf * 1.42f, hemY - g.h * 0.02f)
            lineTo(g.x + g.bodyHalf * 0.92f, waistY)
            close()
        }
        drawPath(skirt, pal.outfit)
        drawLine(
            color = Color.White.copy(alpha = 0.45f),
            start = Offset(g.x - g.bodyHalf * 0.88f, waistY + g.h * 0.012f),
            end = Offset(g.x + g.bodyHalf * 0.88f, waistY + g.h * 0.012f),
            strokeWidth = g.h * 0.022f,
            cap = StrokeCap.Round
        )
    } else {
        drawRoundRect(
            color = pal.outfit,
            topLeft = Offset(g.x - g.bodyHalf, g.torsoTop),
            size = Size(g.bodyHalf * 2f, g.torsoBottom - g.torsoTop + g.h * 0.055f),
            cornerRadius = CornerRadius(g.h * 0.115f, g.h * 0.115f)
        )
        drawRoundRect(
            color = pal.arm.copy(alpha = 0.75f),
            topLeft = Offset(g.x - g.bodyHalf * 0.98f, g.torsoBottom - g.h * 0.055f),
            size = Size(g.bodyHalf * 1.96f, g.h * 0.095f),
            cornerRadius = CornerRadius(g.h * 0.045f, g.h * 0.045f)
        )
        drawArc(
            color = Color.White.copy(alpha = 0.38f),
            startAngle = 20f,
            sweepAngle = 140f,
            useCenter = false,
            topLeft = Offset(g.x - g.bodyHalf * 0.42f, g.torsoTop - g.h * 0.02f),
            size = Size(g.bodyHalf * 0.84f, g.h * 0.07f),
            style = Stroke(width = g.h * 0.018f, cap = StrokeCap.Round)
        )
    }
    // 脖子
    drawRoundRect(
        color = SKIN_SHADE,
        topLeft = Offset(g.x - g.h * 0.032f, g.headCy + g.headR * 0.72f),
        size = Size(g.h * 0.064f, g.h * 0.06f),
        cornerRadius = CornerRadius(g.h * 0.02f, g.h * 0.02f)
    )
    // 头
    drawCircle(color = SKIN, radius = g.headR, center = Offset(g.x, g.headCy))
    // 头发（上半圆帽）+ 高光
    drawArc(
        color = pal.hair,
        startAngle = 180f,
        sweepAngle = 180f,
        useCenter = true,
        topLeft = Offset(g.x - g.headR * 1.03f, g.headCy - g.headR * 1.05f),
        size = Size(g.headR * 2.06f, g.headR * 2.06f)
    )
    drawArc(
        color = Color.White.copy(alpha = 0.16f),
        startAngle = 205f,
        sweepAngle = 55f,
        useCenter = false,
        topLeft = Offset(g.x - g.headR * 0.72f, g.headCy - g.headR * 0.74f),
        size = Size(g.headR * 1.44f, g.headR * 1.44f),
        style = Stroke(width = g.h * 0.022f, cap = StrokeCap.Round)
    )
    // 女生两侧发丝
    if (pal.longHair) {
        for (sign in listOf(-1f, 1f)) {
            drawLine(
                color = pal.hair,
                start = Offset(g.x + sign * g.headR * 0.96f, g.headCy - g.headR * 0.30f),
                end = Offset(g.x + sign * g.headR * 0.94f, g.headCy + g.headR * 0.92f),
                strokeWidth = g.h * 0.05f,
                cap = StrokeCap.Round
            )
        }
    }
    // 眼睛（带小高光）、腮红、微笑
    val eyeR = g.headR * 0.13f
    for (sign in listOf(-1f, 1f)) {
        val eye = Offset(g.x + sign * g.headR * 0.38f, g.headCy + g.headR * 0.13f)
        drawCircle(color = EYE, radius = eyeR, center = eye)
        drawCircle(
            color = Color.White.copy(alpha = 0.75f),
            radius = eyeR * 0.34f,
            center = Offset(eye.x - eyeR * 0.28f, eye.y - eyeR * 0.32f)
        )
        drawCircle(
            color = BLUSH,
            radius = g.headR * 0.19f,
            center = Offset(g.x + sign * g.headR * 0.64f, g.headCy + g.headR * 0.45f)
        )
    }
    drawArc(
        color = EYE.copy(alpha = 0.72f),
        startAngle = 20f,
        sweepAngle = 140f,
        useCenter = false,
        topLeft = Offset(g.x - g.headR * 0.20f, g.headCy + g.headR * 0.28f),
        size = Size(g.headR * 0.40f, g.headR * 0.30f),
        style = Stroke(width = g.h * 0.018f, cap = StrokeCap.Round)
    )
}

private fun DrawScope.drawArm(shoulder: Offset, hand: Offset, armColor: Color, figureH: Float, back: Boolean) {
    drawLine(
        color = if (back) armColor.copy(alpha = 0.86f) else armColor,
        start = shoulder,
        end = hand,
        strokeWidth = figureH * 0.082f,
        cap = StrokeCap.Round
    )
    // 袖子高光
    val sleeveEnd = lerpOffset(shoulder, hand, 0.42f)
    drawLine(
        color = Color.White.copy(alpha = 0.20f),
        start = shoulder,
        end = sleeveEnd,
        strokeWidth = figureH * 0.086f,
        cap = StrokeCap.Round
    )
    drawCircle(color = SKIN, radius = figureH * 0.052f, center = hand)
}

private fun lerpOffset(a: Offset, b: Offset, t: Float): Offset =
    Offset(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)

/** 四角小闪光（击掌时冒出）。 */
private fun DrawScope.drawSparkle(center: Offset, r: Float, color: Color) {
    if (color.alpha <= 0.01f) return
    drawCircle(color.copy(alpha = color.alpha * 0.28f), radius = r * 1.15f, center = center)
    drawLine(color, Offset(center.x - r, center.y), Offset(center.x + r, center.y), strokeWidth = r * 0.22f, cap = StrokeCap.Round)
    drawLine(color, Offset(center.x, center.y - r), Offset(center.x, center.y + r), strokeWidth = r * 0.22f, cap = StrokeCap.Round)
    drawCircle(Color.White.copy(alpha = color.alpha * 0.9f), radius = r * 0.28f, center = center)
}

/** 小小的纸片爱心（拥抱时冒出）。 */
private fun DrawScope.drawHeart(center: Offset, r: Float, color: Color) {
    if (color.alpha <= 0.01f) return
    drawCircle(color, radius = r * 0.62f, center = Offset(center.x - r * 0.42f, center.y - r * 0.22f))
    drawCircle(color, radius = r * 0.62f, center = Offset(center.x + r * 0.42f, center.y - r * 0.22f))
    val path = Path().apply {
        moveTo(center.x - r * 0.95f, center.y + r * 0.05f)
        lineTo(center.x, center.y + r * 1.15f)
        lineTo(center.x + r * 0.95f, center.y + r * 0.05f)
        close()
    }
    drawPath(path, color)
}
