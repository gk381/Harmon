package com.nimaa.hidara.data.local

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.nimaa.hidara.data.model.AlbumRef
import com.nimaa.hidara.data.model.ArtistRef
import com.nimaa.hidara.data.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Music files stored on the phone, read through Android's media index. */
class DeviceMusic(private val context: Context) {

    val permission: String =
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE

    fun allowed(): Boolean = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    suspend fun songs(): List<Song> = withContext(Dispatchers.IO) {
        if (!allowed()) return@withContext emptyList()
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val columns = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION,
        )
        val out = mutableListOf<Song>()
        context.contentResolver.query(
            collection, columns,
            "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} >= 30000",
            null, "${MediaStore.Audio.Media.DATE_ADDED} DESC",
        )?.use { c ->
            val idCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val albumCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val albumIdCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
            val durationCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            while (c.moveToNext()) {
                val id = c.getLong(idCol)
                val artist = c.getString(artistCol)?.takeUnless { it == MediaStore.UNKNOWN_STRING }
                val albumId = c.getLong(albumIdCol)
                out += Song(
                    id = Song.LOCAL_PREFIX + id,
                    title = c.getString(titleCol) ?: "Unknown",
                    artists = artist?.split(", ", " & ", "; ")?.map { ArtistRef(it) }.orEmpty(),
                    album = c.getString(albumCol)?.let { AlbumRef(it, "localalbum:$albumId") },
                    durationMs = c.getLong(durationCol),
                    thumbnail = "content://media/external/audio/albumart/$albumId",
                    localUri = ContentUris.withAppendedId(collection, id).toString(),
                )
            }
        }
        out
    }
}
