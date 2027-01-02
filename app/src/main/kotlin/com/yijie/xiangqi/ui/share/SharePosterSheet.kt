package com.yijie.xiangqi.ui.share

import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yijie.xiangqi.ui.adaptive.LocalAdaptiveLayout
import com.yijie.xiangqi.ui.board.LocalBoardDisplay
import com.yijie.xiangqi.ui.theme.BrandKaiFamily
import com.yijie.xiangqi.ui.theme.redSideAccent
import kotlinx.coroutines.launch

/**
 * 新中式战报分享图预览与导出弹层：
 * - 双美学风格实时切换：「宣纸古韵」/「胡桃木金漆」；
 * - 复盘战报附带「隐藏双方棋手名」隐私保护开关；
 * - 两个一键动作：保存至相册（Pictures/YiJie）与系统分享（微信/QQ/系统分享）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SharePosterSheet(
    payload: SharePosterPayload,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val crimson = redSideAccent()
    val glyphStyle = LocalBoardDisplay.current.glyphStyle
    val scope = rememberCoroutineScope()

    var style by remember { mutableStateOf(SharePosterStyle.PAPER) }
    var hideNames by remember { mutableStateOf(false) }
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var rendering by remember { mutableStateOf(true) }
    var busyAction by remember { mutableStateOf(false) }

    LaunchedEffect(payload, style, hideNames, glyphStyle) {
        rendering = true
        val prev = bitmap
        val rendered = runCatching {
            SharePosterRenderer.render(
                context = context,
                payload = payload,
                style = style,
                hidePlayerNames = hideNames,
                glyphStyle = glyphStyle,
            )
        }.getOrNull()
        bitmap = rendered
        rendering = false
        if (rendered != null) {
            // 同步落一份高清 PNG 进 cacheDir/share_cards 供系统分享秒发
            runCatching { SharePosterRenderer.writeToShareCache(context, rendered, "${payload.filePrefix}_${style.name.lowercase()}") }
        }
        if (prev != null && prev !== rendered && !prev.isRecycled) prev.recycle()
    }

    DisposableEffect(Unit) {
        onDispose {
            bitmap?.takeIf { !it.isRecycled }?.recycle()
        }
    }

    val adaptive = LocalAdaptiveLayout.current
    val previewMaxH = (adaptive.windowHeightDp * 0.44f).coerceIn(150f, 440f).dp
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        sheetMaxWidth = adaptive.shareSheetMaxWidthDp.dp,
        containerColor = scheme.surface,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = (adaptive.windowHeightDp * 0.85f).coerceIn(280f, 680f).dp)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("新中式战报图", fontFamily = BrandKaiFamily, fontSize = 21.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface, modifier = Modifier.weight(1f))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SharePosterStyle.entries.forEach { s ->
                        val selected = style == s
                        val shape = RoundedCornerShape(10.dp)
                        Box(
                            Modifier
                                .clip(shape)
                                .background(if (selected) crimson.copy(alpha = 0.16f) else scheme.surfaceContainer)
                                .border(1.dp, if (selected) crimson else scheme.outlineVariant.copy(alpha = 0.6f), shape)
                                .clickable { style = s }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Text(
                                s.label,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) crimson else scheme.onSurface,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            // 预览图区域（精确 1080:1560 纵横比）
            Box(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = previewMaxH),
                contentAlignment = Alignment.Center,
            ) {
                val bmp = bitmap
                if (bmp != null && !bmp.isRecycled) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "弈阶战报分享图预览",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .heightIn(max = previewMaxH)
                            .aspectRatio(SharePosterRenderer.WIDTH.toFloat() / SharePosterRenderer.HEIGHT.toFloat())
                            .clip(RoundedCornerShape(14.dp))
                            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.6f), RoundedCornerShape(14.dp)),
                    )
                } else {
                    Box(
                        Modifier
                            .height(previewMaxH.coerceAtMost(340.dp))
                            .aspectRatio(SharePosterRenderer.WIDTH.toFloat() / SharePosterRenderer.HEIGHT.toFloat())
                            .clip(RoundedCornerShape(14.dp))
                            .background(scheme.surfaceContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(color = crimson)
                    }
                }
                if (rendering && bmp != null) {
                    CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.5.dp, color = crimson)
                }
            }

            if (payload is SharePosterPayload.ReviewReport) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(scheme.surfaceContainer.copy(alpha = 0.72f))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("隐藏双方棋手名", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = scheme.onSurface)
                        Text("开启后仅显示「红方 对 黑方」，发群更省心", fontSize = 11.sp, color = scheme.onSurfaceVariant)
                    }
                    Switch(checked = hideNames, onCheckedChange = { hideNames = it })
                }
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = {
                        val bmp = bitmap ?: return@OutlinedButton
                        if (busyAction) return@OutlinedButton
                        busyAction = true
                        scope.launch {
                            val ok = SharePosterRenderer.saveToGallery(context, bmp, payload.filePrefix)
                            busyAction = false
                            Toast.makeText(
                                context,
                                if (ok) "已保存至相册 Pictures/YiJie" else "保存失败，请重试",
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    },
                    enabled = bitmap != null && !rendering && !busyAction,
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(vertical = 12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("保存到相册", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
                val ctaFg = if (crimson.luminance() > 0.45f) Color(0xFF1F120E) else Color.White
                Button(
                    onClick = {
                        val bmp = bitmap ?: return@Button
                        if (busyAction) return@Button
                        busyAction = true
                        scope.launch {
                            val res = runCatching {
                                val (_, uri) = SharePosterRenderer.writeToShareCache(context, bmp, "${payload.filePrefix}_${style.name.lowercase()}")
                                SharePosterRenderer.launchSystemShare(context, uri)
                            }
                            busyAction = false
                            if (res.isFailure) {
                                Toast.makeText(context, "调起系统分享失败", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    enabled = bitmap != null && !rendering && !busyAction,
                    colors = ButtonDefaults.buttonColors(containerColor = crimson, contentColor = ctaFg),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(vertical = 12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("分享给棋友", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}
