package com.example.mssgr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID

internal enum class Wallpaper(val title: String, val scene: Int? = null) {
    FOREST("Лес", -1), CITY("Закат", 0), STARS("Сумерки", 1), LAKE("Рассвет", 2),
    PLAIN("Без рисунка"), PHOTO("Фото")
}

internal data class ChatAppearance(
    val wallpaper: Wallpaper = Wallpaper.FOREST,
    val dim: Boolean = false,
    val largeText: Boolean = false,
    val photo: Bitmap? = null
)

// Human history is keyed by login. The AI stores already have separate account suffixes.
internal fun humanStyle(login: String, peer: String) = "person:${login.length}:$login:$peer"
internal fun ollamaStyle(suffix: String, id: String) = "ollama:$suffix:$id"
internal fun archiveStyle(suffix: String, export: String, id: String) =
    "archive:$suffix:${export.length}:$export:$id"

internal class ChatAppearanceStore(context: Context) {
    private val app = context.applicationContext
    private val prefs by lazy { app.getSharedPreferences("chat_appearance", Context.MODE_PRIVATE) }

    private fun photoFile(key: String) =
        File(app.noBackupFilesDir, "wallpaper-${UUID.nameUUIDFromBytes(key.toByteArray())}.jpg")

    suspend fun load(key: String): ChatAppearance = withContext(Dispatchers.IO) {
        lock.withLock {
            val name = prefs.getString("wall:$key", null)
            val wallpaper = Wallpaper.entries.find { it.name == name } ?: Wallpaper.FOREST
            val photo = if (wallpaper == Wallpaper.PHOTO) {
                BitmapFactory.decodeFile(photoFile(key).path)
            } else null
            ChatAppearance(
                if (wallpaper == Wallpaper.PHOTO && photo == null) Wallpaper.FOREST else wallpaper,
                prefs.getBoolean("dim:$key", false), prefs.getBoolean("large:$key", false), photo
            )
        }
    }

    suspend fun save(key: String, style: ChatAppearance, replacePhoto: Boolean) = withContext(Dispatchers.IO) {
        lock.withLock {
            if (style.wallpaper == Wallpaper.PHOTO && replacePhoto) {
                val photo = requireNotNull(style.photo)
                val target = android.util.AtomicFile(photoFile(key))
                val output = target.startWrite()
                try {
                    if (!photo.compress(Bitmap.CompressFormat.JPEG, 90, output)) throw IOException()
                    target.finishWrite(output)
                } catch (failure: Throwable) {
                    target.failWrite(output)
                    throw failure
                }
            }
            if (style.wallpaper != Wallpaper.PHOTO) removePhoto(key)
            prefs.edit {
                putString("wall:$key", style.wallpaper.name)
                putBoolean("dim:$key", style.dim)
                putBoolean("large:$key", style.largeText)
            }
        }
    }

    private fun removePhoto(key: String) {
        if (prefs.getString("wall:$key", null) == Wallpaper.PHOTO.name) {
            val file = photoFile(key)
            if (file.exists() && !file.delete()) Log.w("ChatAppearance", "Could not delete wallpaper")
        }
    }

    suspend fun clear(keys: List<String>) = withContext(Dispatchers.IO) {
        lock.withLock {
            prefs.edit {
                for (key in keys) {
                    removePhoto(key)
                    remove("wall:$key").remove("dim:$key").remove("large:$key")
                }
            }
        }
    }

    private companion object {
        val lock = Mutex()
    }
}

// Decode at display resolution, then persist only the resized pixels without EXIF or a URI grant.
internal suspend fun readWallpaper(context: Context, uri: Uri): Bitmap = withContext(Dispatchers.IO) {
    if (uri.scheme != "content") throw IOException()
    val resolver = context.contentResolver
    if (Build.VERSION.SDK_INT >= 28) {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
            val size = info.size
            val scale = maxOf(size.width, size.height) / 1920f
            if (scale > 1f) decoder.setTargetSize(
                (size.width / scale).toInt().coerceAtLeast(1),
                (size.height / scale).toInt().coerceAtLeast(1)
            )
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    } else {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        if (options.outWidth < 1 || options.outHeight < 1) throw IOException()
        options.inJustDecodeBounds = false
        while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > 1920) {
            options.inSampleSize *= 2
        }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
            ?: throw IOException()
    }
}
