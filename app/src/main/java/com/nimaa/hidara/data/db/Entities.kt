package com.nimaa.hidara.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.nimaa.hidara.data.model.AlbumItem
import com.nimaa.hidara.data.model.AlbumRef
import com.nimaa.hidara.data.model.ArtistItem
import com.nimaa.hidara.data.model.ArtistRef
import com.nimaa.hidara.data.model.Song

private const val SEP = "\u001F"

/** Every song hidara has seen played, liked, saved or downloaded. */
@Entity(tableName = "songs")
data class SongEntity(
    @PrimaryKey val id: String,
    val title: String,
    /** Artist names joined by U+001F, ids likewise (empty where unknown). */
    val artistNames: String,
    val artistIds: String,
    val albumTitle: String?,
    val albumId: String?,
    val durationMs: Long?,
    val thumbnail: String?,
    val isVideo: Boolean,
    val localUri: String?,
    /** When it was liked; null when it isn't. */
    val likedAt: Long? = null,
    /** When the like (or the un-like) last changed, and whether the account hasn't heard of it yet. */
    val likeChangedAt: Long = 0,
    val likeDirty: Boolean = false,
    val audioTrack: Boolean? = null,
) {
    fun toSong() = Song(
        id = id,
        title = title,
        artists = artistNames.split(SEP).zip(artistIds.split(SEP) + List(16) { "" }) { name, artistId ->
            ArtistRef(name, artistId.ifEmpty { null })
        }.filter { it.name.isNotEmpty() },
        album = if (albumTitle != null && albumId != null) AlbumRef(albumTitle, albumId) else null,
        durationMs = durationMs,
        thumbnail = thumbnail,
        isVideo = isVideo,
        audioTrack = audioTrack,
        localUri = localUri,
    )

    companion object {
        fun of(song: Song, likedAt: Long? = null) = SongEntity(
            id = song.id,
            title = song.title,
            artistNames = song.artists.joinToString(SEP) { it.name },
            artistIds = song.artists.joinToString(SEP) { it.id.orEmpty() },
            albumTitle = song.album?.title,
            albumId = song.album?.id,
            durationMs = song.durationMs,
            thumbnail = song.thumbnail,
            isVideo = song.isVideo,
            audioTrack = song.audioTrack,
            localUri = song.localUri,
            likedAt = likedAt,
        )
    }
}

/** One listen. [source] is "phone" for plays here, "ytmusic" for plays counted from the account's history. */
@Entity(tableName = "plays", indices = [Index("songId"), Index("playedAt"), Index("uid", unique = true)])
data class PlayEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val songId: String,
    val playedAt: Long,
    val msPlayed: Long,
    val skipped: Boolean,
    val source: String,
    /** The same on every device this play reaches, so it is never counted twice. */
    val uid: String = java.util.UUID.randomUUID().toString(),
    /** Whether the account has it. */
    val pushed: Boolean = false,
)

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long,
    /** Set when this playlist was saved from YouTube Music. */
    val ytmId: String? = null,
    val thumbnail: String? = null,
    /** The same on every device the playlist reaches. */
    val uid: String = java.util.UUID.randomUUID().toString(),
    val description: String = "",
    /** When it last changed (name, songs, picture, description), for settling edits made on two devices. */
    val updatedAt: Long = createdAt,
    /** Removed, but kept until the account has heard of it. */
    val deleted: Boolean = false,
    /** Changed here and not yet sent to the account. */
    val dirty: Boolean = true,
    /** Where it came from: "spotify" for an import, "ytmusic" when saved from there. */
    val origin: String? = null,
)

@Entity(tableName = "playlist_songs", primaryKeys = ["playlistId", "position"], indices = [Index("songId")])
data class PlaylistSongEntity(
    val playlistId: Long,
    val position: Int,
    val songId: String,
)

@Entity(tableName = "saved_albums")
data class SavedAlbumEntity(
    @PrimaryKey val id: String,
    val title: String,
    val artistNames: String,
    val year: String?,
    val thumbnail: String?,
    val savedAt: Long,
    val deleted: Boolean = false,
    val dirty: Boolean = true,
) {
    fun toItem() = AlbumItem(id, title, artistNames.split(SEP).filter { it.isNotEmpty() }.map { ArtistRef(it) }, year, thumbnail)

    companion object {
        fun of(album: AlbumItem) =
            SavedAlbumEntity(album.id, album.title, album.artists.joinToString(SEP) { it.name }, album.year, album.thumbnail, System.currentTimeMillis())
    }
}

@Entity(tableName = "saved_artists")
data class SavedArtistEntity(
    @PrimaryKey val id: String,
    val name: String,
    val thumbnail: String?,
    val savedAt: Long,
    val deleted: Boolean = false,
    val dirty: Boolean = true,
) {
    fun toItem() = ArtistItem(id, name, null, thumbnail)
}

enum class DownloadState { Queued, Running, Done, Failed }

@Entity(tableName = "downloads")
data class DownloadEntity(
    @PrimaryKey val songId: String,
    val state: DownloadState,
    val path: String?,
    val bytes: Long,
    val totalBytes: Long,
    val addedAt: Long,
    val error: String? = null,
)

/** Lyrics as found, so they work offline and aren't fetched twice. */
@Entity(tableName = "lyrics")
data class LyricsEntity(
    @PrimaryKey val songId: String,
    /** "lrclib", "youtube" or "none" (a remembered miss). */
    val source: String,
    /** LRC text when timed, plain text otherwise. */
    val text: String?,
    val synced: Boolean,
    val fetchedAt: Long,
    val offsetMs: Long = 0,
)

@Entity(tableName = "searches")
data class SearchEntity(
    @PrimaryKey val query: String,
    val at: Long,
)
