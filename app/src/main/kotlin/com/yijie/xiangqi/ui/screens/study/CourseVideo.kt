package com.yijie.xiangqi.ui.screens.study

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.view.Gravity
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.yijie.xiangqi.ui.adaptive.LocalAdaptiveLayout
import com.yijie.xiangqi.ui.icons.YiJieIcons
import kotlinx.coroutines.delay

/**
 * 全屏视频方向决策纯逻辑（Cycle 5 · `SPEC-CYCLE5-ADAPTIVE §1`）：
 * - 仅当进入全屏前窗口并非横屏（`width <= height`）时，临时请求 `SCREEN_ORIENTATION_SENSOR_LANDSCAPE`；
 * - 若已在横屏（平板横屏或手机横屏），返回 `null` 不覆盖系统方向；
 * - 退出全屏时统一恢复 `SCREEN_ORIENTATION_UNSPECIFIED`，绝不强锁回竖屏。
 */
object CourseVideoOrientationPolicy {
    const val ORIENTATION_UNSPECIFIED: Int = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    const val ORIENTATION_SENSOR_LANDSCAPE: Int = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE

    fun orientationOnEnterFullscreen(windowWidthDp: Int, windowHeightDp: Int): Int? =
        if (windowWidthDp <= windowHeightDp) ORIENTATION_SENSOR_LANDSCAPE else null

    fun orientationOnExitFullscreen(): Int = ORIENTATION_UNSPECIFIED
}

/** 通过 SAF 文件夹树扫描课程视频（最多下探两层子文件夹），按文件名编号匹配。 */
object CourseVideoLocator {
    /** 扫描结果：可播放的视频，以及编号匹配上但不是标准视频格式的文件（归一编号）。 */
    data class Result(val playable: Map<String, Uri>, val unsupported: Set<String>)

    fun scan(context: Context, tree: Uri): Result {
        val resolver = context.contentResolver
        val files = ArrayList<Pair<String, Uri>>()
        val cols = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
        )
        fun walk(docId: String, depth: Int) {
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
            val dirs = ArrayList<String>()
            resolver.query(children, cols, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0) ?: continue
                    val name = c.getString(1) ?: continue
                    if (c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) dirs += id
                    else if (CourseVideoMatcher.isVideo(name)) files += name to DocumentsContract.buildDocumentUriUsingTree(tree, id)
                }
            }
            if (depth < 2) dirs.forEach { walk(it, depth + 1) }
        }
        walk(DocumentsContract.getTreeDocumentId(tree), 0)
        val matched = CourseVideoMatcher.match(files)
        val playable = LinkedHashMap<String, Uri>()
        val unsupported = LinkedHashSet<String>()
        for ((k, uri) in matched) {
            val head = runCatching {
                resolver.openInputStream(uri)?.use { input ->
                    val buf = ByteArray(189)
                    var n = 0
                    while (n < buf.size) { val r = input.read(buf, n, buf.size - n); if (r < 0) break; n += r }
                    buf.copyOf(n)
                }
            }.getOrNull()
            if (head != null && CourseVideoMatcher.isStandardContainer(head)) playable[k] = uri else unsupported += k
        }
        return Result(playable, unsupported)
    }

    /** 是否仍持有该文件夹的读权限（用户可能在系统设置里撤销）。 */
    fun hasPermission(context: Context, tree: Uri): Boolean =
        context.contentResolver.persistedUriPermissions.any { it.uri == tree && it.isReadPermission }
}

/** 选择课程文件夹（SAF），取得持久读权限后回调树 URI。初始位置指向“Movies”。 */
@Composable
fun rememberCourseFolderPicker(onPicked: (Uri) -> Unit): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            onPicked(uri)
        }
    }
    return {
        val initial = runCatching {
            DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Movies")
        }.getOrNull()
        launcher.launch(initial)
    }
}

/** 视频播放状态（跨“收起/展开/全屏/横竖屏切换”保留进度与全屏态）。 */
class CourseVideoController(val uri: Uri) {
    var positionMs by mutableLongStateOf(0L); private set
    var durationMs by mutableLongStateOf(0L); private set
    var playing by mutableStateOf(false); private set
    var fullscreen by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    private var view: VideoView? = null
    private var wantPlay = false
    /** 内嵌 ⇄ 全屏或横竖屏重排切换中：旧视图释放时不清除“继续播放”意图。 */
    private var swapping = false
    var onCompleted: () -> Unit = {}

    internal fun bind(v: VideoView) {
        // 内嵌 ⇄ 全屏切换时新视图可能先于旧视图绑定：先接过旧视图的进度
        view?.let { old -> old.currentPosition.toLong().takeIf { it > 0 }?.let { positionMs = it } }
        view = v
        swapping = false
        error = null
        v.setOnPreparedListener { mp ->
            durationMs = mp.duration.toLong().coerceAtLeast(0)
            // 未播放时也定位一下，让画面显示首帧/当前帧而不是一片黑
            v.seekTo(positionMs.coerceAtLeast(1).toInt())
            if (wantPlay) v.start()
            playing = v.isPlaying
        }
        v.setOnCompletionListener { playing = false; wantPlay = false; onCompleted() }
        v.setOnErrorListener { _, what, extra -> error = "系统播放器无法解码该视频（错误 $what/$extra）"; playing = false; true }
        v.setVideoURI(uri)
    }

    internal fun unbind(v: VideoView) {
        if (view === v) {
            positionMs = v.currentPosition.toLong().takeIf { it > 0 } ?: positionMs
            view = null
            playing = false
            if (!swapping) wantPlay = false
        }
        v.stopPlayback()
    }

    fun tick() {
        val v = view ?: return
        if (v.isPlaying || positionMs == 0L) positionMs = v.currentPosition.toLong()
        if (durationMs <= 0 && v.duration > 0) durationMs = v.duration.toLong()
        playing = v.isPlaying
    }

    fun prepareSwap() { swapping = true; if (playing) wantPlay = true }

    fun enterFullscreen() {
        prepareSwap()
        fullscreen = true
    }

    fun exitFullscreen() {
        prepareSwap()
        fullscreen = false
    }

    fun play() { wantPlay = true; view?.start(); playing = view?.isPlaying ?: false }
    fun pause() { wantPlay = false; view?.pause(); playing = false }
    fun toggle() = if (playing) pause() else play()

    fun seekTo(ms: Long) {
        positionMs = ms.coerceAtLeast(0)
        view?.seekTo(positionMs.toInt())
    }
}

@Composable
private fun VideoSurface(controller: CourseVideoController, modifier: Modifier) {
    AndroidView(
        factory = { ctx ->
            FrameLayout(ctx).apply {
                setBackgroundColor(android.graphics.Color.BLACK)
                val v = VideoView(ctx)
                addView(v, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.CENTER))
                tag = v
                controller.bind(v)
            }
        },
        onRelease = { frame -> (frame.tag as? VideoView)?.let(controller::unbind) },
        modifier = modifier,
    )
}

/**
 * 内嵌播放器：16:9 画面（限高）+ 播放/进度/全屏。
 * 全屏状态托管于 [CourseVideoController.fullscreen]，请在外层稳定槽位调用 [CourseVideoFullscreenHost]
 * 以避免竖屏切横屏重排时卸载旧播放器导致全屏闪退。
 */
@Composable
fun CourseVideoPlayer(
    controller: CourseVideoController,
    maxHeight: Dp,
    modifier: Modifier = Modifier,
    hostFullscreenLocally: Boolean = false,
) {
    LaunchedEffect(controller) {
        while (true) { controller.tick(); delay(400) }
    }
    Column(modifier.fillMaxWidth().background(Color.Black)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val h = (maxWidth * 9f / 16f).coerceAtMost(maxHeight)
            if (!controller.fullscreen) VideoSurface(controller, Modifier.fillMaxWidth().height(h))
            else Box(Modifier.fillMaxWidth().height(h), contentAlignment = Alignment.Center) { Text("全屏播放中", color = Color.White) }
            controller.error?.let {
                Text(it, color = Color(0xFFFFB4A9), fontSize = 12.sp, modifier = Modifier.align(Alignment.Center))
            }
        }
        VideoControls(controller, onFullscreen = { controller.enterFullscreen() })
    }
    if (hostFullscreenLocally) {
        CourseVideoFullscreenHost(controller)
    }
}

/**
 * 顶层稳定全屏视频宿主：必须挂载在 `CourseStudyPane` / `StudyScreen` 的布局分支之外，
 * 避免竖屏进入全屏触发横屏重排时销毁重建导致瞬间闪退回竖屏。
 */
@Composable
fun CourseVideoFullscreenHost(controller: CourseVideoController?) {
    if (controller == null || !controller.fullscreen) return
    val context = LocalContext.current
    val adaptive = LocalAdaptiveLayout.current
    val targetEnterOrientation = remember(controller) {
        CourseVideoOrientationPolicy.orientationOnEnterFullscreen(adaptive.windowWidthDp, adaptive.windowHeightDp)
    }

    LaunchedEffect(controller) {
        while (true) { controller.tick(); delay(400) }
    }

    DisposableEffect(controller) {
        val activity = context.findActivity()
        if (activity != null && targetEnterOrientation != null) {
            activity.requestedOrientation = targetEnterOrientation
        }
        onDispose {
            activity?.requestedOrientation = CourseVideoOrientationPolicy.orientationOnExitFullscreen()
        }
    }

    Dialog(
        onDismissRequest = { controller.exitFullscreen() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        // 对话框窗口随横竖屏变化重新铺满，开启刘海短边延伸并隐藏系统栏
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        LaunchedEffect(window, adaptive.windowWidthDp, adaptive.windowHeightDp) {
            window ?: return@LaunchedEffect
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            window.setBackgroundDrawable(ColorDrawable(android.graphics.Color.BLACK))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                window.attributes = window.attributes.apply {
                    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
            WindowCompat.getInsetsController(window, window.decorView).apply {
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsetsCompat.Type.systemBars())
            }
        }
        Column(Modifier.fillMaxSize().background(Color.Black)) {
            VideoSurface(controller, Modifier.fillMaxWidth().weight(1f))
            VideoControls(
                controller = controller,
                onFullscreen = { controller.exitFullscreen() },
                exit = true,
                modifier = Modifier.windowInsetsPadding(
                    WindowInsets.displayCutout.union(WindowInsets.navigationBars).only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
                ),
            )
        }
    }
}

@Composable
private fun VideoControls(
    controller: CourseVideoController,
    onFullscreen: () -> Unit,
    exit: Boolean = false,
    modifier: Modifier = Modifier,
) {
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    val dur = controller.durationMs.coerceAtLeast(1)
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides if (exit) 48.dp else Dp.Unspecified) {
        Row(
            modifier.fillMaxWidth().height(if (exit) 44.dp else 28.dp).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(if (exit) 40.dp else 28.dp).clickable { controller.toggle() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (controller.playing) YiJieIcons.Pause else YiJieIcons.Play,
                    if (controller.playing) "暂停" else "播放",
                    tint = Color.White,
                    modifier = Modifier.size(16.dp),
                )
            }
            Slider(
                value = if (dragging) dragValue else (controller.positionMs.toFloat() / dur).coerceIn(0f, 1f),
                onValueChange = { dragging = true; dragValue = it },
                onValueChangeFinished = { controller.seekTo((dragValue * dur).toLong()); dragging = false },
                modifier = Modifier.weight(1f).height(20.dp),
                colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color(0xFFE0B36A), inactiveTrackColor = Color(0x55FFFFFF)),
            )
            Text(
                "${CourseNotes.time((controller.positionMs / 1000).toInt())}/${CourseNotes.time((controller.durationMs / 1000).toInt())}",
                color = Color.White, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 4.dp),
            )
            Text(
                if (exit) "退出" else "全屏",
                color = Color.White,
                fontSize = 11.sp,
                modifier = Modifier
                    .padding(horizontal = 6.dp, vertical = 2.dp)
                    .clickable(onClick = onFullscreen),
            )
        }
    }
    DisposableEffect(Unit) { onDispose { dragging = false } }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
