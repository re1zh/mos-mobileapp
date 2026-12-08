package ru.mos.food

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.os.Build
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

internal class IssuePhotos(private val context: Context) {
    private val directory = File(context.filesDir, "issue-photos")

    fun copyFrom(uri: Uri): String {
        directory.mkdirs()
        val file = File.createTempFile("photo-", ".img", directory)
        try {
            val input = context.contentResolver.openInputStream(uri) ?: throw IOException()
            input.use { source -> file.outputStream().use { source.copyTo(it) } }
            if (preview(file.name) == null) throw IOException()
            return file.name
        } catch (e: Exception) {
            file.delete()
            throw e
        }
    }

    fun remove(path: String?) {
        if (path != null) File(directory, path).delete()
    }

    fun preview(path: String): Bitmap? {
        val file = File(directory, path)
        if (Build.VERSION.SDK_INT >= 28) {
            return try {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
                    decoder.setTargetSampleSize(sampleSize(maxOf(info.size.width, info.size.height)))
                }
            } catch (_: IOException) { null }
        }
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, options)
        if (options.outWidth <= 0 || options.outHeight <= 0) return null
        val longest = maxOf(options.outWidth, options.outHeight)
        options.inSampleSize = sampleSize(longest)
        options.inJustDecodeBounds = false
        return BitmapFactory.decodeFile(file.path, options)
    }

    private fun sampleSize(longest: Int): Int {
        var sample = 1
        while (longest / sample > 1600) sample *= 2
        return sample
    }
}

@Composable
internal fun IssuePhotoSection(path: String?, onPhoto: (Uri) -> Unit) {
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        if (uri != null) onPhoto(uri)
    }
    OutlinedButton(onClick = {
            picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
        }
    ) {
        Text(if (path == null) "Прикрепить фотографию" else "Заменить фотографию")
    }
    if (path != null) key(path) {
        val context = LocalContext.current
        var loaded by remember { mutableStateOf(false) }
        val bitmap by produceState<Bitmap?>(null, path) {
            value = withContext(Dispatchers.IO) { IssuePhotos(context).preview(path) }
            loaded = true
        }
        bitmap?.let {
            Image(it.asImageBitmap(), "Фотография ошибки в рецепте",
                Modifier.fillMaxWidth().heightIn(max = 320.dp))
        } ?: if (loaded) Text("Не удалось открыть сохранённую фотографию.") else Unit
    }
}
