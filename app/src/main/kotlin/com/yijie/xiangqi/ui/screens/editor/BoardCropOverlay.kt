package com.yijie.xiangqi.ui.screens.editor

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yijie.xiangqi.ocr.GridBox
import com.yijie.xiangqi.ui.adaptive.AdaptiveCenteredBox
import com.yijie.xiangqi.ui.adaptive.LocalAdaptiveLayout
import com.yijie.xiangqi.ui.adaptive.WindowFormFactor
import com.yijie.xiangqi.ui.components.ScreenHeader
import com.yijie.xiangqi.ui.theme.redSideAccent
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 2 秒手动 9×10 透明棋盘网格框选兜底页：
 * - 显示带楚河断档与上下九宫斜线的真实 9×10 透明网格，拖动四角（或拖动内部平移）对齐棋盘外框交点；
 * - 供「自动定位未命中兜底」与「摆盘页顶部『重框棋盘』二次精修」复用。
 */
@Composable
fun BoardCropOverlay(
    cachedImagePath: String,
    initialBox: GridBox? = null,
    onConfirm: (GridBox) -> Unit,
    onRepickImage: () -> Unit,
    onCancel: () -> Unit,
) {
    BackHandler(onBack = onCancel)
    val baseScheme = MaterialTheme.colorScheme
    val darkRoomScheme = remember(baseScheme) {
        baseScheme.copy(
            background = Color(0xFF100E0C),
            onBackground = Color(0xFFF5EBD8),
            surface = Color(0xFF181411),
            onSurface = Color(0xFFF5EBD8),
            surfaceVariant = Color(0xFF28221D),
            onSurfaceVariant = Color(0xFFCBBBA4),
            outline = Color(0xFF8C7D6B),
            outlineVariant = Color(0xFF473D34),
        )
    }
    val crimson = redSideAccent()

    val bitmap = remember(cachedImagePath) { BitmapFactory.decodeFile(cachedImagePath) }
    DisposableEffect(bitmap) {
        onDispose { bitmap?.recycle() }
    }
    if (bitmap == null) {
        onCancel()
        return
    }
    val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }
    val imgW = bitmap.width.toFloat().coerceAtLeast(1f)
    val imgH = bitmap.height.toFloat().coerceAtLeast(1f)

    // 归一化网格交点框 [0..1]
    val defaultInit = remember(initialBox, imgW, imgH) {
        if (initialBox != null) {
            floatArrayOf(
                (initialBox.x0 / imgW).coerceIn(0.01f, 0.85f),
                (initialBox.y0 / imgH).coerceIn(0.01f, 0.85f),
                (initialBox.x1 / imgW).coerceIn(0.15f, 0.99f),
                (initialBox.y1 / imgH).coerceIn(0.15f, 0.99f),
            )
        } else {
            // 默认按 8:9 棋盘比例居中初始化，减少手拖距离
            val targetW = imgW * 0.82f
            val targetH = min(imgH * 0.72f, targetW * (9f / 8f))
            val finalW = min(targetW, targetH * (8f / 9f))
            val x0 = (imgW - finalW) / 2f / imgW
            val y0 = (imgH - targetH) / 2f / imgH
            floatArrayOf(x0, y0, x0 + finalW / imgW, y0 + targetH / imgH)
        }
    }

    var nx0 by remember(defaultInit) { mutableFloatStateOf(defaultInit[0]) }
    var ny0 by remember(defaultInit) { mutableFloatStateOf(defaultInit[1]) }
    var nx1 by remember(defaultInit) { mutableFloatStateOf(defaultInit[2]) }
    var ny1 by remember(defaultInit) { mutableFloatStateOf(defaultInit[3]) }
    // 0=none, 1=TL, 2=TR, 3=BL, 4=BR, 5=MOVE
    var activeHandle by remember { mutableIntStateOf(0) }

    val adaptive = LocalAdaptiveLayout.current
    val compactLandscape = adaptive.formFactor == WindowFormFactor.COMPACT_LANDSCAPE
    val ctaFg = if (crimson.luminance() > 0.45f) Color(0xFF1F120E) else Color.White
    val confirmAction: () -> Unit = {
        onConfirm(
            GridBox(
                x0 = nx0 * imgW,
                y0 = ny0 * imgH,
                x1 = nx1 * imgW,
                y1 = ny1 * imgH,
                confidence = 1.0f,
            ),
        )
    }

    // 暗房容器显式覆盖暗色 ColorScheme，避免宣纸古韵等浅色主题下顶部返回键与标题黑字叠黑底隐身
    MaterialTheme(
        colorScheme = darkRoomScheme,
        typography = MaterialTheme.typography,
        shapes = MaterialTheme.shapes,
    ) {
    Column(
        Modifier
            .fillMaxSize()
            .background(Color(0xFF100E0C))
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        ScreenHeader(
            title = "手动框选棋盘",
            subtitle = "拖动四角对齐棋盘外框 4 角交点，拖内部可平移",
            onBack = onCancel,
        )

        val cropCanvas: @Composable (Modifier) -> Unit = { canvasMod ->
        BoxWithConstraints(
            canvasMod.padding(horizontal = 10.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            val density = LocalDensity.current
            val boxW = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
            val boxH = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)

            // ContentScale.Fit 在容器中的真实绘制矩形
            val scale = min(boxW / imgW, boxH / imgH)
            val dispW = imgW * scale
            val dispH = imgH * scale
            val dispLeft = (boxW - dispW) / 2f
            val dispTop = (boxH - dispH) / 2f
            val touchRadiusPx = with(density) { 40.dp.toPx() }

            Box(Modifier.fillMaxSize()) {
                Image(
                    bitmap = imageBitmap,
                    contentDescription = "待框选棋盘截图",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                )

                Canvas(
                    Modifier
                        .fillMaxSize()
                        .pointerInput(dispLeft, dispTop, dispW, dispH) {
                            detectDragGestures(
                                onDragStart = { pt ->
                                    val l = dispLeft + nx0 * dispW
                                    val t = dispTop + ny0 * dispH
                                    val r = dispLeft + nx1 * dispW
                                    val b = dispTop + ny1 * dispH
                                    val corners = listOf(
                                        1 to Offset(l, t),
                                        2 to Offset(r, t),
                                        3 to Offset(l, b),
                                        4 to Offset(r, b),
                                    )
                                    val nearest = corners.minByOrNull { (_, o) -> hypot(pt.x - o.x, pt.y - o.y) }
                                    activeHandle = when {
                                        nearest != null && hypot(pt.x - nearest.second.x, pt.y - nearest.second.y) <= touchRadiusPx -> nearest.first
                                        pt.x in l..r && pt.y in t..b -> 5
                                        else -> 0
                                    }
                                },
                                onDragEnd = { activeHandle = 0 },
                                onDragCancel = { activeHandle = 0 },
                                onDrag = { change, drag ->
                                    change.consume()
                                    val dnx = drag.x / dispW
                                    val dny = drag.y / dispH
                                    val minSpan = 0.18f
                                    when (activeHandle) {
                                        1 -> {
                                            nx0 = (nx0 + dnx).coerceIn(0.005f, nx1 - minSpan)
                                            ny0 = (ny0 + dny).coerceIn(0.005f, ny1 - minSpan)
                                        }
                                        2 -> {
                                            nx1 = (nx1 + dnx).coerceIn(nx0 + minSpan, 0.995f)
                                            ny0 = (ny0 + dny).coerceIn(0.005f, ny1 - minSpan)
                                        }
                                        3 -> {
                                            nx0 = (nx0 + dnx).coerceIn(0.005f, nx1 - minSpan)
                                            ny1 = (ny1 + dny).coerceIn(ny0 + minSpan, 0.995f)
                                        }
                                        4 -> {
                                            nx1 = (nx1 + dnx).coerceIn(nx0 + minSpan, 0.995f)
                                            ny1 = (ny1 + dny).coerceIn(ny0 + minSpan, 0.995f)
                                        }
                                        5 -> {
                                            val wSpan = nx1 - nx0
                                            val hSpan = ny1 - ny0
                                            val newX0 = (nx0 + dnx).coerceIn(0.005f, 0.995f - wSpan)
                                            val newY0 = (ny0 + dny).coerceIn(0.005f, 0.995f - hSpan)
                                            nx0 = newX0; nx1 = newX0 + wSpan
                                            ny0 = newY0; ny1 = newY0 + hSpan
                                        }
                                    }
                                },
                            )
                        },
                ) {
                    val l = dispLeft + nx0 * dispW
                    val t = dispTop + ny0 * dispH
                    val r = dispLeft + nx1 * dispW
                    val b = dispTop + ny1 * dispH
                    val gw = r - l
                    val gh = b - t
                    val dx = gw / 8f
                    val dy = gh / 9f

                    // 四周轻度暗幕（略留半格边距不遮挡边线棋子）
                    val padX = dx * 0.45f
                    val padY = dy * 0.45f
                    val sl = max(dispLeft, l - padX)
                    val st = max(dispTop, t - padY)
                    val sr = min(dispLeft + dispW, r + padX)
                    val sb = min(dispTop + dispH, b + padY)
                    val scrim = Color.Black.copy(alpha = 0.56f)
                    drawRect(scrim, Offset(0f, 0f), Size(size.width, st.coerceAtLeast(0f)))
                    drawRect(scrim, Offset(0f, sb), Size(size.width, (size.height - sb).coerceAtLeast(0f)))
                    drawRect(scrim, Offset(0f, st), Size(sl.coerceAtLeast(0f), (sb - st).coerceAtLeast(0f)))
                    drawRect(scrim, Offset(sr, st), Size((size.width - sr).coerceAtLeast(0f), (sb - st).coerceAtLeast(0f)))

                    // 9×10 象棋网格预览（含楚河内 7 列断档 + 上下九宫斜线）
                    val gridGold = Color(0xFFFFD56B)
                    val outerStroke = Stroke(width = 2.6f)
                    drawRect(gridGold, Offset(l, t), Size(gw, gh), style = outerStroke)

                    for (row in 1..8) {
                        val y = t + row * dy
                        drawLine(gridGold.copy(alpha = 0.78f), Offset(l, y), Offset(r, y), strokeWidth = 1.6f)
                    }
                    for (col in 1..7) {
                        val x = l + col * dx
                        drawLine(gridGold.copy(alpha = 0.78f), Offset(x, t), Offset(x, t + 4f * dy), strokeWidth = 1.6f)
                        drawLine(gridGold.copy(alpha = 0.78f), Offset(x, t + 5f * dy), Offset(x, b), strokeWidth = 1.6f)
                    }
                    // 上下九宫 X 斜线
                    for ((r0, r1) in listOf(0 to 2, 7 to 9)) {
                        drawLine(
                            gridGold.copy(alpha = 0.72f),
                            Offset(l + 3f * dx, t + r0 * dy),
                            Offset(l + 5f * dx, t + r1 * dy),
                            strokeWidth = 1.5f,
                        )
                        drawLine(
                            gridGold.copy(alpha = 0.72f),
                            Offset(l + 5f * dx, t + r0 * dy),
                            Offset(l + 3f * dx, t + r1 * dy),
                            strokeWidth = 1.5f,
                        )
                    }

                    // 四角高可见拖拽手柄
                    val corners = listOf(
                        1 to Offset(l, t),
                        2 to Offset(r, t),
                        3 to Offset(l, b),
                        4 to Offset(r, b),
                    )
                    for ((id, c) in corners) {
                        val isAct = activeHandle == id
                        val rad = if (isAct) 20f else 15f
                        drawCircle(Color.Black.copy(alpha = 0.5f), radius = rad + 3f, center = c)
                        drawCircle(if (isAct) crimson else gridGold, radius = rad, center = c)
                        drawCircle(Color.White, radius = rad * 0.42f, center = c)
                    }

                    // 拖动任意角点时浮现 2.2× 局部十字放大镜（对侧顶角避让手指，便于小棋盘微调）
                    if (activeHandle in 1..4 && bitmap.width >= 4 && bitmap.height >= 4) {
                        val cnx = if (activeHandle == 1 || activeHandle == 3) nx0 else nx1
                        val cny = if (activeHandle == 1 || activeHandle == 2) ny0 else ny1
                        val cxImg = cnx * imgW
                        val cyImg = cny * imgH
                        val loupeRad = 46.dp.toPx()
                        val marginPx = 12.dp.toPx()
                        val loupeCx = if (activeHandle == 1 || activeHandle == 3) {
                            size.width - loupeRad - marginPx
                        } else {
                            loupeRad + marginPx
                        }
                        val loupeCy = loupeRad + marginPx
                        val halfSrc = (loupeRad / (scale * 2.2f)).coerceIn(14f, min(imgW, imgH) * 0.16f)
                        val win = (halfSrc * 2f).roundToInt().coerceIn(2, min(bitmap.width, bitmap.height).coerceAtLeast(2))
                        val srcL = (cxImg - win / 2f).roundToInt().coerceIn(0, (bitmap.width - win).coerceAtLeast(0))
                        val srcT = (cyImg - win / 2f).roundToInt().coerceIn(0, (bitmap.height - win).coerceAtLeast(0))
                        val srcW = win.coerceAtMost(bitmap.width - srcL).coerceAtLeast(1)
                        val srcH = win.coerceAtMost(bitmap.height - srcT).coerceAtLeast(1)
                        val dstL = (loupeCx - loupeRad).roundToInt()
                        val dstT = (loupeCy - loupeRad).roundToInt()
                        val dstD = (loupeRad * 2f).roundToInt().coerceAtLeast(1)

                        drawCircle(Color.Black.copy(alpha = 0.72f), radius = loupeRad + 4f, center = Offset(loupeCx, loupeCy))
                        val clip = Path().apply {
                            addOval(Rect(loupeCx - loupeRad, loupeCy - loupeRad, loupeCx + loupeRad, loupeCy + loupeRad))
                        }
                        clipPath(clip) {
                            drawRect(Color(0xFF100E0C), Offset(dstL.toFloat(), dstT.toFloat()), Size(dstD.toFloat(), dstD.toFloat()))
                            drawImage(
                                image = imageBitmap,
                                srcOffset = IntOffset(srcL, srcT),
                                srcSize = IntSize(srcW, srcH),
                                dstOffset = IntOffset(dstL, dstT),
                                dstSize = IntSize(dstD, dstD),
                            )
                            val crossX = dstL + ((cxImg - srcL) / srcW.toFloat()).coerceIn(0f, 1f) * dstD
                            val crossY = dstT + ((cyImg - srcT) / srcH.toFloat()).coerceIn(0f, 1f) * dstD
                            drawLine(gridGold, Offset(dstL.toFloat(), crossY), Offset((dstL + dstD).toFloat(), crossY), strokeWidth = 1.8f)
                            drawLine(gridGold, Offset(crossX, dstT.toFloat()), Offset(crossX, (dstT + dstD).toFloat()), strokeWidth = 1.8f)
                            drawCircle(crimson, radius = 4.5f, center = Offset(crossX, crossY))
                            drawCircle(Color.White, radius = 2f, center = Offset(crossX, crossY))
                        }
                        drawCircle(gridGold, radius = loupeRad, center = Offset(loupeCx, loupeCy), style = Stroke(width = 2.6f))
                    }
                }
            }
        }
        }

        if (compactLandscape) {
            Row(Modifier.weight(1f).fillMaxWidth()) {
                cropCanvas(Modifier.weight(1f).fillMaxHeight())
                Column(
                    Modifier
                        .width(156.dp)
                        .fillMaxHeight()
                        .padding(end = 12.dp, top = 8.dp, bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
                ) {
                    Button(
                        onClick = confirmAction,
                        colors = ButtonDefaults.buttonColors(containerColor = crimson, contentColor = ctaFg),
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(vertical = 12.dp, horizontal = 10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("确认对齐识盘", fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onRepickImage,
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(vertical = 10.dp, horizontal = 10.dp),
                    ) {
                        Text("重选图片", color = Color(0xFFF5EBD8), fontSize = 13.sp, maxLines = 1)
                    }
                }
            }
        } else {
            cropCanvas(Modifier.weight(1f).fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            AdaptiveCenteredBox(maxWidth = 600.dp) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        onClick = onRepickImage,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(vertical = 12.dp),
                    ) {
                        Text("重选图片", color = Color(0xFFF5EBD8), fontSize = 13.sp, maxLines = 1)
                    }
                    Button(
                        onClick = confirmAction,
                        colors = ButtonDefaults.buttonColors(containerColor = crimson, contentColor = ctaFg),
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(vertical = 12.dp),
                        modifier = Modifier.weight(1.6f),
                    ) {
                        Text("确认对齐并识盘", fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1)
                    }
                }
            }
        }
    }
    }
}
