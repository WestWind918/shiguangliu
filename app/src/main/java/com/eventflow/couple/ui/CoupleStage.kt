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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.eventflow.couple.domain.CoupleAction
import com.eventflow.couple.domain.CoupleFigure
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.sin

// 纸片小人配色（v4.3）：男生=雾蓝、女生=暖珊瑚、中性=米杏；深色夜空下用浅色平涂更清楚
private val SKIN = Color(0xFFF6D9C0)
private val BLUSH = Color(0x66E88A96)
private val EYE = Color(0xFF3C3147)
private val LEG = Color(0xFF45405C)
private val MALE_OUTFIT = Color(0xFF93AEDC)
private val MALE_ARM = Color(0xFF86A0CD)
private val MALE_HAIR = Color(0xFF3E3B54)
private val FEMALE_OUTFIT = Color(0xFFE9A6AA)
private val FEMALE_ARM = Color(0xFFDD989E)
private val FEMALE_HAIR = Color(0xFF4C3442)
private val NEUTRAL_OUTFIT = Color(0xFFD9C8B3)
private val NEUTRAL_ARM = Color(0xFFC9B69F)
private val NEUTRAL_HAIR = Color(0xFF4B4239)

private data class FigurePalette(val outfit: Color, val arm: Color, val hair: Color, val longHair: Boolean)

private fun paletteOf(gender: String): FigurePalette = when (gender) {
    "M" -> FigurePalette(MALE_OUTFIT, MALE_ARM, MALE_HAIR, longHair = false)
    "F" -> FigurePalette(FEMALE_OUTFIT, FEMALE_ARM, FEMALE_HAIR, longHair = true)
    else -> FigurePalette(NEUTRAL_OUTFIT, NEUTRAL_ARM, NEUTRAL_HAIR, longHair = false)
}

/** 一个小人的几何尺寸（像素，脚底在 groundY，身高 h 已按 170cm 缩放）。 */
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
    val facing: Float // 站在左边朝右 = +1，站在右边朝左 = -1
) {
    val headTop: Float get() = headCy - headR
    val innerShoulder: Offset get() = Offset(x + facing * bodyHalf * 0.62f, shoulderY)
    val outerShoulder: Offset get() = Offset(x - facing * bodyHalf * 0.62f, shoulderY)
    val innerHandIdle: Offset get() = Offset(x + facing * h * 0.20f, shoulderY + h * 0.26f)
    val outerHandIdle: Offset get() = Offset(x - facing * h * 0.20f, shoulderY + h * 0.26f)
}

/**
 * 星空下的纸片小人（v4.3）：
 * - 低精度 2D 平涂拼贴（头/身/腿/双臂都是简单图形，无骨骼、无穿模），性别决定配色与发型；
 * - 身高按 170cm 等比缩放，只改整体高度；
 * - 点一下小人（夜空下半区）轮换动作：抱一下 → 击个掌 → 摸摸头（身高差≥12cm 才出，否则跳过）→ 牵着手；
 * - 动作是部件位移的短补间（约 0.4s 进、1.5s 停、0.4s 回），播完回待机，不常驻耗电。
 */
@Composable
fun CoupleStage(
    myGender: String,
    myHeightCm: Int,
    partnerGender: String,
    partnerHeightCm: Int,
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
        delay(if (next == CoupleAction.HOLD) 1000 else 1500)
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
            val p = pose.value
            // 两人间距：待机/牵手远一点，拥抱贴得最近，击掌/摸头略近
            val idleGap = size.width * 0.185f
            val targetGap = when (action) {
                CoupleAction.HUG -> size.width * 0.135f
                CoupleAction.HIGH_FIVE, CoupleAction.HEAD_PAT -> size.width * 0.165f
                else -> idleGap
            }
            val gap = idleGap + (targetGap - idleGap) * p
            val myX = centerX - gap / 2f
            val taX = centerX + gap / 2f

            val me = geomOf(myX, groundY, myH, facing = 1f)
            val ta = geomOf(taX, groundY, taH, facing = -1f)

            // 脚下阴影
            drawShadow(me)
            drawShadow(ta)
            // 身体（先画身体头发，再画手臂，拥抱时手臂自然盖在对方背前）
            drawFigureBody(me, paletteOf(myGender))
            drawFigureBody(ta, paletteOf(partnerGender))

            // 内侧手的目标点
            val midX = (myX + taX) / 2f
            var myInner = me.innerHandIdle
            var taInner = ta.innerHandIdle
            when (action) {
                CoupleAction.HOLD -> {
                    val handY = me.shoulderY + me.h * 0.30f
                    myInner = Offset(midX - 1.5.dp.toPx(), handY)
                    taInner = Offset(midX + 1.5.dp.toPx(), handY)
                }
                CoupleAction.HUG -> {
                    // 绕过对方背后：手落在对方身体外侧一点，手臂在对方身体前面，不画交叉身体
                    myInner = Offset(taX + ta.bodyHalf * 0.55f, ta.shoulderY + ta.h * 0.10f)
                    taInner = Offset(myX - me.bodyHalf * 0.55f, me.shoulderY + me.h * 0.10f)
                    // 另一只手也环抱（外侧手轻轻抬起）
                }
                CoupleAction.HIGH_FIVE -> {
                    val handY = minOf(me.headTop, ta.headTop) - 12.dp.toPx()
                    myInner = Offset(midX - 2.dp.toPx(), handY)
                    taInner = Offset(midX + 2.dp.toPx(), handY)
                }
                CoupleAction.HEAD_PAT -> {
                    if (meTaller) {
                        myInner = Offset(taX + 4.dp.toPx(), ta.headTop - 2.dp.toPx())
                    } else {
                        taInner = Offset(myX - 4.dp.toPx(), me.headTop - 2.dp.toPx())
                    }
                }
                null -> Unit
            }
            // 待机时内外手自然下垂；动作时按进度 p 从待机位置补间过去
            val myHand = lerpOffset(me.innerHandIdle, myInner, if (action == null) 0f else p)
            val taHand = lerpOffset(ta.innerHandIdle, taInner, if (action == null) 0f else p)
            // 击掌/摸头时被举起的手臂要更高一点；拥抱时外侧手绕到对方身后（被挡住的那一侧）
            val myOuterHand = when (action) {
                CoupleAction.HUG -> lerpOffset(me.outerHandIdle, Offset(taX - ta.bodyHalf * 0.30f, ta.shoulderY + ta.h * 0.16f), p)
                else -> me.outerHandIdle
            }
            val taOuterHand = when (action) {
                CoupleAction.HUG -> lerpOffset(ta.outerHandIdle, Offset(myX + me.bodyHalf * 0.30f, me.shoulderY + me.h * 0.16f), p)
                else -> ta.outerHandIdle
            }
            drawArm(me, me.outerShoulder, myOuterHand, paletteOf(myGender), front = false)
            drawArm(ta, ta.outerShoulder, taOuterHand, paletteOf(partnerGender), front = false)
            // 内侧手画在对方身体之后/之前：拥抱时盖在对方背上，画在最前面
            drawArm(me, me.innerShoulder, myHand, paletteOf(myGender), front = true)
            drawArm(ta, ta.innerShoulder, taHand, paletteOf(partnerGender), front = true)

            // 头顶微微的暖光（让纸片人在夜空里不显得孤零零）
            // 击掌时在两人手之间加一点小闪光
            if (action == CoupleAction.HIGH_FIVE && p > 0.6f) {
                val star = Offset(midX, minOf(me.headTop, ta.headTop) - 14.dp.toPx())
                drawCircle(Color(0xFFFFE7B8).copy(alpha = 0.30f * p), radius = 12.dp.toPx(), center = star)
                drawCircle(Color(0xFFFFF3D9).copy(alpha = 0.85f * p), radius = 3.2.dp.toPx(), center = star)
            }
            if (action == CoupleAction.HEAD_PAT && p > 0.6f) {
                val target = if (meTaller) Offset(taX, ta.headTop) else Offset(myX, me.headTop)
                drawCircle(Color(0xFFFFE7B8).copy(alpha = 0.26f * p), radius = 10.dp.toPx(), center = target)
                drawCircle(Color(0xFFFFF3D9).copy(alpha = 0.7f * p), radius = 2.4.dp.toPx(), center = target)
            }
            if (action == CoupleAction.HUG && p > 0.5f) {
                val heartY = minOf(me.headTop, ta.headTop) - 10.dp.toPx()
                drawHeart(Offset(midX, heartY), 7.dp.toPx(), Color(0xFFFF9AA8).copy(alpha = 0.9f * ((p - 0.5f) / 0.5f)))
            }
        }

        val caption = when {
            shown != null -> shown?.label
            showHint -> "点点我们"
            else -> null
        }
        if (caption != null) {
            Text(
                text = caption,
                style = androidx.compose.material3.MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (showHint) Color.White.copy(alpha = 0.62f) else Color(0xFFFFF0DA),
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
    val headR = h * 0.135f
    val headCy = groundY - h + headR
    val torsoTop = headCy + headR + h * 0.025f
    return Geom(
        x = x,
        groundY = groundY,
        h = h,
        headR = headR,
        headCy = headCy,
        torsoTop = torsoTop,
        torsoBottom = groundY - h * 0.30f,
        shoulderY = torsoTop + h * 0.13f,
        bodyHalf = h * 0.155f,
        facing = facing
    )
}

private fun DrawScope.drawShadow(g: Geom) {
    drawOval(
        color = Color.Black.copy(alpha = 0.22f),
        topLeft = Offset(g.x - g.h * 0.22f, g.groundY - g.h * 0.015f),
        size = Size(g.h * 0.44f, g.h * 0.09f)
    )
}

private fun DrawScope.drawFigureBody(g: Geom, pal: FigurePalette) {
    // 腿（两条圆头短柱）
    val legW = g.h * 0.095f
    for (sign in listOf(-1f, 1f)) {
        drawLine(
            color = LEG,
            start = Offset(g.x + sign * g.h * 0.075f, g.torsoBottom - g.h * 0.02f),
            end = Offset(g.x + sign * g.h * 0.075f, g.groundY - g.h * 0.055f),
            strokeWidth = legW,
            cap = StrokeCap.Round
        )
    }
    // 长发（女生）：头后到肩的圆角片
    if (pal.longHair) {
        drawRoundRect(
            color = pal.hair,
            topLeft = Offset(g.x - g.headR * 1.16f, g.headCy - g.headR * 0.72f),
            size = Size(g.headR * 2.32f, g.h * 0.34f),
            cornerRadius = CornerRadius(g.headR * 0.85f, g.headR * 0.85f)
        )
    }
    // 身体（圆角梯形感就用圆角矩形）
    drawRoundRect(
        color = pal.outfit,
        topLeft = Offset(g.x - g.bodyHalf, g.torsoTop),
        size = Size(g.bodyHalf * 2f, g.torsoBottom - g.torsoTop + g.h * 0.06f),
        cornerRadius = CornerRadius(g.h * 0.115f, g.h * 0.115f)
    )
    // 领口小细节（浅色小弧）
    drawLine(
        color = Color.White.copy(alpha = 0.35f),
        start = Offset(g.x - g.bodyHalf * 0.45f, g.torsoTop + g.h * 0.05f),
        end = Offset(g.x + g.bodyHalf * 0.45f, g.torsoTop + g.h * 0.05f),
        strokeWidth = g.h * 0.028f,
        cap = StrokeCap.Round
    )
    // 头（皮肤圆）
    drawCircle(color = SKIN, radius = g.headR, center = Offset(g.x, g.headCy))
    // 头发：上半圆帽 + 刘海小弧
    drawArc(
        color = pal.hair,
        startAngle = 180f,
        sweepAngle = 180f,
        useCenter = true,
        topLeft = Offset(g.x - g.headR * 1.04f, g.headCy - g.headR * 1.06f),
        size = Size(g.headR * 2.08f, g.headR * 2.08f)
    )
    // 女生两侧发丝
    if (pal.longHair) {
        for (sign in listOf(-1f, 1f)) {
            drawLine(
                color = pal.hair,
                start = Offset(g.x + sign * g.headR * 0.98f, g.headCy - g.headR * 0.25f),
                end = Offset(g.x + sign * g.headR * 0.95f, g.headCy + g.headR * 0.95f),
                strokeWidth = g.h * 0.05f,
                cap = StrokeCap.Round
            )
        }
    }
    // 眼睛与腮红
    val eyeR = g.headR * 0.13f
    for (sign in listOf(-1f, 1f)) {
        drawCircle(
            color = EYE,
            radius = eyeR,
            center = Offset(g.x + sign * g.headR * 0.38f, g.headCy + g.headR * 0.10f)
        )
        drawCircle(
            color = BLUSH,
            radius = g.headR * 0.18f,
            center = Offset(g.x + sign * g.headR * 0.62f, g.headCy + g.headR * 0.42f)
        )
    }
    // 小嘴（一点微笑弧）
    drawArc(
        color = EYE.copy(alpha = 0.75f),
        startAngle = 20f,
        sweepAngle = 140f,
        useCenter = false,
        topLeft = Offset(g.x - g.headR * 0.22f, g.headCy + g.headR * 0.26f),
        size = Size(g.headR * 0.44f, g.headR * 0.34f),
        style = androidx.compose.ui.graphics.drawscope.Stroke(
            width = g.h * 0.018f,
            cap = StrokeCap.Round
        )
    )
}

private fun DrawScope.drawArm(g: Geom, shoulder: Offset, hand: Offset, pal: FigurePalette, front: Boolean) {
    val armW = g.h * 0.085f
    drawLine(
        color = if (front) pal.arm else pal.arm.copy(alpha = 0.92f),
        start = shoulder,
        end = hand,
        strokeWidth = armW,
        cap = StrokeCap.Round
    )
    drawCircle(color = SKIN, radius = g.h * 0.05f, center = hand)
}

private fun lerpOffset(a: Offset, b: Offset, t: Float): Offset =
    Offset(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)

/** 小小的纸片爱心（拥抱时冒出）。 */
private fun DrawScope.drawHeart(center: Offset, r: Float, color: Color) {
    if (color.alpha <= 0.01f) return
    drawCircle(color, radius = r * 0.62f, center = Offset(center.x - r * 0.42f, center.y - r * 0.22f))
    drawCircle(color, radius = r * 0.62f, center = Offset(center.x + r * 0.42f, center.y - r * 0.22f))
    val path = androidx.compose.ui.graphics.Path().apply {
        moveTo(center.x - r * 0.95f, center.y + r * 0.05f)
        lineTo(center.x, center.y + r * 1.15f)
        lineTo(center.x + r * 0.95f, center.y + r * 0.05f)
        close()
    }
    drawPath(path, color)
}
