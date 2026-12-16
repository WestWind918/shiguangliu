package com.eventflow.couple.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.eventflow.couple.data.ImageCompressor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** 待裁剪的图片：头像 1:1，名片背景按上半屏比例；[avatar] 决定裁剪框形状与标题。 */
data class CropRequest(
    val uri: Uri,
    val aspect: Float,
    val avatar: Boolean
)

/**
 * 全屏图片裁剪框选（M9 补齐）：固定比例裁剪框 + 框外压暗，
 * 单指拖动、双指缩放，确认后输出裁剪好的 Bitmap 交给上传。
 */
@Composable
fun ImageCropDialog(
    request: CropRequest,
    onCancel: () -> Unit,
    onDone: (Bitmap) -> Unit
) {
    val context = LocalContext.current
    var bitmap by remember(request.uri) { mutableStateOf<Bitmap?>(null) }
    var loadError by remember(request.uri) { mutableStateOf<String?>(null) }
    var delivered by remember(request.uri) { mutableStateOf<Bitmap?>(null) }
    var preview by remember(request.uri) { mutableStateOf<ImageBitmap?>(null) }
    var areaSize by remember { mutableStateOf(IntSize.Zero) }
    var zoom by remember(request.uri) { mutableStateOf(1f) }
    var offset by remember(request.uri) { mutableStateOf(Offset.Zero) }

    LaunchedEffect(request.uri) {
        try {
            val decoded = withContext(Dispatchers.IO) {
                ImageCompressor.decodeForCrop(context, request.uri)
            }
            bitmap = decoded
            preview = decoded.asImageBitmap()
        } catch (_: Throwable) {
            loadError = "这张图片读不出来，换一张试试"
        }
    }

    // 退出裁剪界面时回收预览大图（已交付出去的结果图另算）
    DisposableEffect(Unit) {
        onDispose {
            val source = bitmap
            if (source != null && !source.isRecycled && source !== delivered) {
                source.recycle()
            }
        }
    }

    val cropSize = remember(areaSize, request.aspect) {
        if (areaSize.width <= 0 || areaSize.height <= 0) {
            IntSize.Zero
        } else {
            val maxW = areaSize.width * 0.88f
            val maxH = areaSize.height * 0.80f
            var w = maxW
            var h = w / request.aspect
            if (h > maxH) {
                h = maxH
                w = h * request.aspect
            }
            IntSize(w.roundToInt().coerceAtLeast(1), h.roundToInt().coerceAtLeast(1))
        }
    }
    val cropLeft = ((areaSize.width - cropSize.width) / 2f).coerceAtLeast(0f)
    val cropTop = ((areaSize.height - cropSize.height) / 2f).coerceAtLeast(0f)

    LaunchedEffect(preview, cropSize) {
        zoom = 1f
        offset = Offset.Zero
    }

    fun baseScale(bmp: Bitmap): Float =
        maxOf(cropSize.width / bmp.width.toFloat(), cropSize.height / bmp.height.toFloat())

    fun clampOffset(raw: Offset, z: Float, bmp: Bitmap): Offset {
        val base = baseScale(bmp)
        val drawnW = bmp.width * base * z
        val drawnH = bmp.height * base * z
        val maxX = ((drawnW - cropSize.width) / 2f).coerceAtLeast(0f)
        val maxY = ((drawnH - cropSize.height) / 2f).coerceAtLeast(0f)
        return Offset(raw.x.coerceIn(-maxX, maxX), raw.y.coerceIn(-maxY, maxY))
    }

    fun confirm() {
        val bmp = bitmap ?: return
        if (cropSize.width <= 0 || cropSize.height <= 0) return
        val scale = baseScale(bmp) * zoom
        val drawnW = bmp.width * scale
        val drawnH = bmp.height * scale
        val off = clampOffset(offset, zoom, bmp)
        val left = cropLeft + (cropSize.width - drawnW) / 2f + off.x
        val top = cropTop + (cropSize.height - drawnH) / 2f + off.y
        val x = (-left / scale).roundToInt().coerceIn(0, bmp.width - 1)
        val y = (-top / scale).roundToInt().coerceIn(0, bmp.height - 1)
        val w = (cropSize.width / scale).roundToInt().coerceAtLeast(1).coerceAtMost(bmp.width - x)
        val h = (cropSize.height / scale).roundToInt().coerceAtLeast(1).coerceAtMost(bmp.height - y)
        val cropped = Bitmap.createBitmap(bmp, x, y, w, h)
        // 处理整图未裁剪时 createBitmap 可能直接返回原图的情况，避免退出时被回收
        val result = if (cropped === bmp) bmp.copy(Bitmap.Config.ARGB_8888, false) else cropped
        if (result == null) {
            loadError = "裁剪失败，换一张试试"
            return
        }
        delivered = result
        onDone(result)
    }

    Dialog(
        onDismissRequest = onCancel,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = Color.Black
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 4.dp)
                ) {
                    TextButton(
                        onClick = onCancel,
                        modifier = Modifier.align(Alignment.CenterStart)
                    ) {
                        Text("取消", color = Color.White)
                    }
                    Text(
                        text = if (request.avatar) "裁剪头像" else "调整名片背景",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.align(Alignment.Center)
                    )
                    TextButton(
                        onClick = { confirm() },
                        enabled = bitmap != null && loadError == null,
                        modifier = Modifier.align(Alignment.CenterEnd)
                    ) {
                        Text(
                            text = "完成",
                            color = if (bitmap != null && loadError == null) Color.White
                            else Color.White.copy(alpha = 0.4f)
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .background(Color.Black)
                        .onSizeChanged { areaSize = it }
                ) {
                    val img = preview
                    val bmp = bitmap
                    if (img != null && bmp != null && cropSize.width > 0 && cropSize.height > 0) {
                        Canvas(
                            modifier = Modifier
                                .fillMaxSize()
                                .pointerInput(bmp, cropSize) {
                                    detectTransformGestures { _, pan, gestureZoom, _ ->
                                        val newZoom = (zoom * gestureZoom).coerceIn(1f, 5f)
                                        zoom = newZoom
                                        offset = clampOffset(offset + pan, newZoom, bmp)
                                    }
                                }
                        ) {
                            val cropW = cropSize.width.toFloat()
                            val cropH = cropSize.height.toFloat()
                            val scale = baseScale(bmp) * zoom
                            val drawnW = bmp.width * scale
                            val drawnH = bmp.height * scale
                            val off = clampOffset(offset, zoom, bmp)
                            val left = cropLeft + (cropW - drawnW) / 2f + off.x
                            val top = cropTop + (cropH - drawnH) / 2f + off.y

                            clipRect(cropLeft, cropTop, cropLeft + cropW, cropTop + cropH) {
                                drawImage(
                                    image = img,
                                    dstOffset = IntOffset(left.roundToInt(), top.roundToInt()),
                                    dstSize = IntSize(
                                        drawnW.roundToInt().coerceAtLeast(1),
                                        drawnH.roundToInt().coerceAtLeast(1)
                                    ),
                                    filterQuality = FilterQuality.High
                                )
                            }

                            // 框外压暗
                            val dim = Color.Black.copy(alpha = 0.62f)
                            drawRect(dim, Offset(0f, 0f), Size(size.width, cropTop))
                            drawRect(
                                dim,
                                Offset(0f, cropTop + cropH),
                                Size(size.width, (size.height - cropTop - cropH).coerceAtLeast(0f))
                            )
                            drawRect(dim, Offset(0f, cropTop), Size(cropLeft, cropH))
                            drawRect(
                                dim,
                                Offset(cropLeft + cropW, cropTop),
                                Size((size.width - cropLeft - cropW).coerceAtLeast(0f), cropH)
                            )

                            // 裁剪框 + 三分线
                            val frameColor = Color.White.copy(alpha = 0.92f)
                            drawRect(
                                color = frameColor,
                                topLeft = Offset(cropLeft, cropTop),
                                size = Size(cropW, cropH),
                                style = Stroke(width = 1.5.dp.toPx())
                            )
                            val grid = Color.White.copy(alpha = 0.32f)
                            val gridStroke = 1.dp.toPx()
                            for (i in 1..2) {
                                val x = cropLeft + cropW * i / 3f
                                drawLine(grid, Offset(x, cropTop), Offset(x, cropTop + cropH), gridStroke)
                                val y = cropTop + cropH * i / 3f
                                drawLine(grid, Offset(cropLeft, y), Offset(cropLeft + cropW, y), gridStroke)
                            }
                            if (request.avatar) {
                                drawCircle(
                                    color = frameColor,
                                    radius = cropW / 2f,
                                    center = Offset(cropLeft + cropW / 2f, cropTop + cropH / 2f),
                                    style = Stroke(width = 1.5.dp.toPx())
                                )
                            }
                        }
                    } else if (loadError == null) {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .size(26.dp),
                            color = Color.White,
                            strokeWidth = 2.dp
                        )
                    }
                    loadError?.let { message ->
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.85f),
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(horizontal = 32.dp)
                        )
                    }
                }

                Text(
                    text = if (request.avatar) {
                        "拖动或双指缩放，头像会按圆框裁成方形图片"
                    } else {
                        "拖动或双指缩放，框选的部分会铺满上半屏名片"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.68f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp)
                )
            }
        }
    }
}
