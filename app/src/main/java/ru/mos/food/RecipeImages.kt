package ru.mos.food

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.util.LruCache
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal const val PHOTO_RATIO = 1.73f

/** Only public catalog images. User attachments are managed separately. */
internal class RecipeImages(
    directoryProvider: () -> File,
    private val diskLimit: Long = 32L * 1024 * 1024,
    private val fetch: (String) -> ByteArray = { url -> readUrl(url) { it.readBytes() } }
) {
    constructor(directory: File, diskLimit: Long = 32L * 1024 * 1024,
                fetch: (String) -> ByteArray) : this({ directory }, diskLimit, fetch)

    private val directory by lazy(directoryProvider)
    private data class Key(val url: String, val width: Int)
    private data class Entry(val bitmap: Bitmap, val stored: Long)

    private val memory = object : LruCache<Key, Entry>(8 * 1024 * 1024) {
        override fun sizeOf(key: Key, value: Entry) = value.bitmap.allocationByteCount
    }
    private val locks = Array(16) { Mutex() }
    private val diskLock = Any()

    private fun fresh(stored: Long) = System.currentTimeMillis() - stored in 0 until 86_400_000L

    fun cached(url: String, width: Int): Bitmap? =
        memory.get(Key(url, width))?.takeIf { fresh(it.stored) }?.bitmap

    suspend fun load(url: String, width: Int): Bitmap? = withContext(Dispatchers.IO) {
        require(width > 0)
        locks[url.hashCode() and 15].withLock {
            cached(url, width)?.let { return@withLock it }
            val hash = MessageDigest.getInstance("SHA-256").digest(url.toByteArray())
                .joinToString("") { "%02x".format(it) }
            val file = File(directory, "$hash.img")
            val key = Key(url, width)
            val stored = file.lastModified()
            if (fresh(stored)) {
                val bytes = try { file.readBytes() } catch (_: IOException) { null }
                bytes?.let { decode(it, width) }?.let {
                    memory.put(key, Entry(it, stored))
                    return@withLock it
                }
                file.delete()
            }
            val bytes = try { fetch(url) } catch (_: IOException) { return@withLock null }
            val bitmap = decode(bytes, width) ?: return@withLock null
            memory.put(key, Entry(bitmap, System.currentTimeMillis()))
            try {
                save(file, bytes)
            } catch (_: IOException) {
                // Storage may be full. The decoded image is still usable.
            }
            bitmap
        }
    }

    private fun save(file: File, bytes: ByteArray) = synchronized(diskLock) {
        if (bytes.size > diskLimit) return@synchronized
        directory.mkdirs()
        val tmp = File(directory, file.name + ".part")
        try {
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(file)) throw IOException("Cannot publish cached image")
        } finally {
            tmp.delete()
        }
        val files = directory.listFiles { f -> f.extension == "img" } ?: return@synchronized
        var total = files.sumOf { it.length() }
        for (old in files.sortedBy { it.lastModified() }) {
            if (total <= diskLimit) break
            val size = old.length()
            if (old.delete()) total -= size
        }
    }

    // Decode the centered region actually visible under ContentScale.Crop.
    @Suppress("DEPRECATION")
    private fun decode(bytes: ByteArray, width: Int): Bitmap? {
        val decoder = try {
            BitmapRegionDecoder.newInstance(bytes, 0, bytes.size, false) ?: return null
        } catch (_: IOException) { return null }
        try {
            val w = minOf(decoder.width, (decoder.height * PHOTO_RATIO).roundToInt())
            val h = minOf(decoder.height, (decoder.width / PHOTO_RATIO).roundToInt().coerceAtLeast(1))
            val x = (decoder.width - w) / 2
            val y = (decoder.height - h) / 2
            val options = BitmapFactory.Options().apply { inSampleSize = 1 }
            while (w / 2 / options.inSampleSize >= width) options.inSampleSize *= 2
            return decoder.decodeRegion(Rect(x, y, x + w, y + h), options)
        } finally {
            decoder.recycle()
        }
    }
}
