package dev.voiceday.reminders

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object DaybreakSound {
    internal fun uri(context: Context): Uri =
        Uri.parse("android.resource://${context.packageName}/raw/daybreak")

    suspend fun addToAndroidSounds(context: Context) = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val sounds = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val path = "${Environment.DIRECTORY_NOTIFICATIONS}/VoiceDay/"
        val name = "Daybreak.mp3"
        val exists = resolver.query(
            sounds, arrayOf(MediaStore.Audio.Media._ID),
            "${MediaStore.Audio.Media.RELATIVE_PATH} = ? AND ${MediaStore.Audio.Media.DISPLAY_NAME} = ? " +
                "AND ${MediaStore.Audio.Media.IS_PENDING} = 0",
            arrayOf(path, name), null,
        )?.use { it.moveToFirst() } == true
        if (exists) return@withContext
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, name)
            put(MediaStore.Audio.Media.TITLE, "Daybreak")
            put(MediaStore.Audio.Media.MIME_TYPE, "audio/mpeg")
            put(MediaStore.Audio.Media.RELATIVE_PATH, path)
            put(MediaStore.Audio.Media.IS_NOTIFICATION, 1)
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }
        val entry = checkNotNull(resolver.insert(sounds, values))
        var published = false
        try {
            checkNotNull(resolver.openOutputStream(entry)).use { output ->
                context.resources.openRawResource(R.raw.daybreak).use { it.copyTo(output) }
            }
            val ready = ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }
            check(resolver.update(entry, ready, null, null) == 1)
            published = true
        } finally {
            if (!published) resolver.delete(entry, null, null)
        }
    }
}
