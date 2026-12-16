package com.eventflow.couple.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.eventflow.couple.R

/**
 * 圆形成员头像（M9）：有头像且拿到签名链接时用 Coil（缓存键=fileId，跨签名复用）；
 * 未设置或链接未取到时用暖色圆底 + 爱心兜底（称呼文字单独显示在头像旁边）。
 */
@Composable
fun MemberAvatar(
    fileId: String,
    photoUrls: Map<String, String>,
    isMine: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 28.dp,
    onPhotoExpired: (String) -> Unit = {}
) {
    val url = if (fileId.isBlank()) null else photoUrls[fileId]
    if (url != null) {
        val context = LocalContext.current
        val request = remember(url, fileId) {
            ImageRequest.Builder(context)
                .data(url)
                .memoryCacheKey("record-photo:$fileId")
                .diskCacheKey("record-photo:$fileId")
                .build()
        }
        AsyncImage(
            model = request,
            contentDescription = "头像",
            modifier = modifier
                .size(size)
                .clip(CircleShape),
            contentScale = ContentScale.Crop,
            onError = { onPhotoExpired(fileId) }
        )
    } else {
        val bg = if (isMine) MaterialTheme.colorScheme.primaryContainer
        else MaterialTheme.colorScheme.tertiaryContainer
        val fg = if (isMine) MaterialTheme.colorScheme.onPrimaryContainer
        else MaterialTheme.colorScheme.onTertiaryContainer
        Box(
            modifier = modifier
                .size(size)
                .clip(CircleShape)
                .background(bg),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_tab_timeline),
                contentDescription = "默认头像",
                tint = fg,
                modifier = Modifier.size(size * 0.52f)
            )
        }
    }
}
