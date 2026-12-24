package com.yijie.xiangqi.ui.board

import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import com.yijie.xiangqi.ui.theme.BoardPalette

/**
 * 棋盘材质缓存：按（尺寸 + 主题配色）生成一次并缓存为 [ImageBitmap]。
 * 生成在后台线程执行（见 XiangqiBoard 中的 produceState），绘制时只做一次位图贴图。
 */
object BoardTextureCache {
    private const val TAG = "BoardTexture"

    data class Key(val width: Int, val height: Int, val palette: BoardPalette)

    private val cache = object : LruCache<Key, ImageBitmap>(4) {}

    fun peek(key: Key): ImageBitmap? = cache.get(key)

    /** 阻塞生成（请在后台线程调用）。 */
    fun getOrCreate(key: Key): ImageBitmap {
        cache.get(key)?.let { return it }
        val t0 = SystemClock.elapsedRealtime()
        val p = key.palette
        val pixels = ProceduralTexture.generate(
            kind = p.texture,
            width = key.width,
            height = key.height,
            light = p.baseLight.toArgb(),
            dark = p.baseDark.toArgb(),
            grain = p.grain.toArgb(),
        )
        val bmp = Bitmap.createBitmap(key.width, key.height, Bitmap.Config.ARGB_8888)
        bmp.setPixels(pixels, 0, key.width, 0, 0, key.width, key.height)
        bmp.prepareToDraw()
        val image = bmp.asImageBitmap()
        cache.put(key, image)
        Log.d(TAG, "${p.texture} ${key.width}x${key.height} generated in ${SystemClock.elapsedRealtime() - t0} ms")
        return image
    }
}
