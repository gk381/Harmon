package com.nimaa.hidara.player

import android.net.Uri
import androidx.core.os.bundleOf
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.nimaa.hidara.data.model.AlbumRef
import com.nimaa.hidara.data.model.ArtistRef
import com.nimaa.hidara.data.model.Song

/** Songs as Media3 items and back. Everything the app needs rides in the metadata extras. */
object MediaItems {
    const val SCHEME = "hidara"
    private const val ARTIST_NAMES = "artistNames"
    private const val ARTIST_IDS = "artistIds"
    private const val ALBUM_ID = "albumId"
    private const val IS_VIDEO = "isVideo"
    private const val LOCAL_URI = "localUri"
    const val AUTOPLAY = "autoplay"
    private const val SEP = "\u001F"

    /** YouTube songs play through hidara://yt/<id>, resolved (or found offline) when loading starts. */
    fun uriFor(song: Song): Uri = song.localUri?.let(Uri::parse) ?: Uri.parse("$SCHEME://yt/${song.id}")

    fun of(song: Song, autoplay: Boolean = false): MediaItem {
        val uri = uriFor(song)
        return MediaItem.Builder()
            .setMediaId(song.id)
            .setUri(uri)
            .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(uri).build())
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(song.title)
                    .setArtist(song.artistLine)
                    .setAlbumTitle(song.album?.title)
                    .setArtworkUri(song.thumbnail?.let(Uri::parse))
                    .setDurationMs(song.durationMs)
                    .setIsPlayable(true)
                    .setIsBrowsable(false)
                    .setExtras(
                        bundleOf(
                            ARTIST_NAMES to song.artists.joinToString(SEP) { it.name },
                            ARTIST_IDS to song.artists.joinToString(SEP) { it.id.orEmpty() },
                            ALBUM_ID to song.album?.id,
                            IS_VIDEO to song.isVideo,
                            "audioTrack" to song.audioTrack,
                            LOCAL_URI to song.localUri,
                            AUTOPLAY to autoplay,
                        ),
                    )
                    .build(),
            )
            .build()
    }

    fun toSong(item: MediaItem): Song {
        val meta = item.mediaMetadata
        val extras = meta.extras
        val names = extras?.getString(ARTIST_NAMES)?.split(SEP)?.filter { it.isNotEmpty() }
            ?: listOfNotNull(meta.artist?.toString())
        val ids = extras?.getString(ARTIST_IDS)?.split(SEP).orEmpty()
        val albumId = extras?.getString(ALBUM_ID)
        return Song(
            id = item.mediaId,
            title = meta.title?.toString().orEmpty(),
            artists = names.mapIndexed { i, name -> ArtistRef(name, ids.getOrNull(i)?.ifEmpty { null }) },
            album = if (albumId != null && meta.albumTitle != null) AlbumRef(meta.albumTitle.toString(), albumId) else null,
            durationMs = meta.durationMs,
            thumbnail = meta.artworkUri?.toString(),
            isVideo = extras?.getBoolean(IS_VIDEO) == true,
            audioTrack = extras?.get("audioTrack") as? Boolean,
            localUri = extras?.getString(LOCAL_URI),
        )
    }

    fun isAutoplay(item: MediaItem): Boolean = item.mediaMetadata.extras?.getBoolean(AUTOPLAY) == true

    /** Items that came from a controller lose their URI; put it back from the id. */
    fun restoreUri(item: MediaItem): MediaItem {
        if (item.localConfiguration != null) return item
        val uri = item.requestMetadata.mediaUri ?: toSong(item).let(::uriFor)
        return item.buildUpon().setUri(uri).build()
    }
}
