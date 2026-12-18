package com.sonora.tv.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import android.widget.ImageView
import com.sonora.tv.data.NetworkClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.concurrent.Executors

/** Small, bounded bitmap cache with sampled decoding instead of a large image-loading library. */
class ArtworkLoader(initialSizeMb: Int) {
    private val executor = Executors.newSingleThreadExecutor()
    private val cache = object : LruCache<String, Bitmap>(initialSizeMb.coerceIn(8, 64) * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }

    fun setMaxSizeMb(size: Int) {
        cache.resize(size.coerceIn(8, 64) * 1024)
    }

    fun load(url: String?, target: ImageView, sizePx: Int) {
        if (url.isNullOrBlank()) {
            target.setImageDrawable(null)
            target.tag = null
            return
        }
        target.tag = url
        cache.get(url)?.let {
            target.setImageBitmap(it)
            return
        }
        target.setImageDrawable(null)
        executor.execute {
            val bitmap = try { downloadSampled(url, sizePx.coerceAtLeast(96)) } catch (_: Exception) { null }
            if (bitmap != null) cache.put(url, bitmap)
            target.post {
                if (target.tag == url && bitmap != null) target.setImageBitmap(bitmap)
            }
        }
    }

    private fun downloadSampled(url: String, targetPx: Int): Bitmap? {
        val request = Request.Builder().url(url).header("Accept", "image/*").get().build()
        val bytes = NetworkClient.client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val stream = response.body?.byteStream() ?: return null
            readLimited(stream, MAX_DOWNLOAD_BYTES)
        }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= targetPx && bounds.outHeight / (sample * 2) >= targetPx) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.RGB_565
        })
    }

    private fun readLimited(input: InputStream, limit: Int): ByteArray {
        input.use {
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var count = 0
            while (count < limit) {
                val read = it.read(buffer, 0, minOf(buffer.size, limit - count))
                if (read < 0) break
                output.write(buffer, 0, read)
                count += read
            }
            return output.toByteArray()
        }
    }

    companion object { private const val MAX_DOWNLOAD_BYTES = 4 * 1024 * 1024 }
}
