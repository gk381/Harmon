package com.nimaa.hidara.data

import com.nimaa.hidara.data.db.HidaraDb
import com.nimaa.hidara.data.db.PlayEntity
import com.nimaa.hidara.data.db.PlaylistEntity
import com.nimaa.hidara.data.db.SavedAlbumEntity
import com.nimaa.hidara.data.db.SavedArtistEntity
import com.nimaa.hidara.data.db.SearchEntity
import com.nimaa.hidara.data.db.SongEntity
import com.nimaa.hidara.data.model.AlbumItem
import com.nimaa.hidara.data.model.ArtistItem
import com.nimaa.hidara.data.model.Song
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** The person's own music: likes, playlists, saved albums and artists, history. */
class Library(val db: HidaraDb) {



    /** Keep a song's details, refreshing them if it's known already. */
    suspend fun remember(song: Song) {
        val entity = SongEntity.of(song)
        db.songs().insertIfNew(entity)
        db.songs().refresh(
            entity.id, entity.title, entity.artistNames, entity.artistIds,
            entity.albumTitle, entity.albumId, entity.durationMs, entity.thumbnail, entity.audioTrack,
        )
    }

    suspend fun rememberAll(songs: List<Song>) = songs.forEach { remember(it) }

    val likedIds: Flow<Set<String>> = db.songs().likedIds().map { it.toSet() }
    val liked: Flow<List<Song>> = db.songs().liked().map { list -> list.map { it.toSong() } }

    suspend fun setLiked(song: Song, liked: Boolean, at: Long = System.currentTimeMillis()) {
        remember(song)
        db.songs().setLiked(song.id, if (liked) at else null, at)
    }

    suspend fun isLiked(id: String): Boolean = db.songs().get(id)?.likedAt != null

    suspend fun recordPlay(song: Song, msPlayed: Long, skipped: Boolean, source: String, at: Long) {
        remember(song)
        db.plays().insert(PlayEntity(songId = song.id, playedAt = at, msPlayed = msPlayed, skipped = skipped, source = source))
    }

    fun recent(limit: Int = 30): Flow<List<Song>> = db.plays().recentSongs(limit).map { list -> list.map { it.toSong() } }

    // Playlists

    val playlists = db.playlists().all()

    fun playlistSongs(id: Long): Flow<List<Song>> = db.playlists().songs(id).map { list -> list.map { it.toSong() } }

    suspend fun createPlaylist(
        name: String,
        songs: List<Song> = emptyList(),
        ytmId: String? = null,
        thumbnail: String? = null,
        description: String = "",
        origin: String? = if (ytmId != null) "ytmusic" else null,
    ): Long {
        rememberAll(songs)
        val id = db.playlists().insert(
            PlaylistEntity(name = name, createdAt = System.currentTimeMillis(), ytmId = ytmId, thumbnail = thumbnail, description = description, origin = origin),
        )
        db.playlists().replaceSongs(id, songs.map { it.id })
        return id
    }

    /** Adds the songs not in the playlist yet, at the end, and returns them. */
    suspend fun addToPlaylist(id: Long, songs: List<Song>): List<Song> {
        rememberAll(songs)
        val current = db.playlists().songIds(id).toSet()
        val added = songs.distinctBy { it.id }.filter { it.id !in current }
        if (added.isNotEmpty()) {
            db.playlists().replaceSongs(id, db.playlists().songIds(id) + added.map { it.id })
        }
        return added
    }

    suspend fun playlistSongIds(id: Long): List<String> = db.playlists().songIds(id)

    suspend fun setPlaylistOrder(id: Long, songIds: List<String>) {
        db.playlists().replaceSongs(id, songIds)
    }

    suspend fun renamePlaylist(id: Long, name: String) {
        db.playlists().rename(id, name, System.currentTimeMillis())
    }

    suspend fun describePlaylist(id: Long, description: String) {
        db.playlists().setDescription(id, description.trim(), System.currentTimeMillis())
    }

    /** A picture of the person's own for a playlist (a link or a file:// path), or null to go back to the songs' covers. */
    suspend fun setPlaylistCover(id: Long, thumbnail: String?) {
        db.playlists().setThumbnail(id, thumbnail, System.currentTimeMillis())
    }

    suspend fun deletePlaylist(id: Long) {
        db.playlists().softDelete(id, System.currentTimeMillis())
    }

    // Saved albums and artists

    val savedAlbums: Flow<List<AlbumItem>> = db.saved().albums().map { list -> list.map { it.toItem() } }
    val savedArtists: Flow<List<ArtistItem>> = db.saved().artists().map { list -> list.map { it.toItem() } }

    fun isAlbumSaved(id: String) = db.saved().isAlbumSaved(id)
    fun isArtistSaved(id: String) = db.saved().isArtistSaved(id)

    suspend fun setAlbumSaved(album: AlbumItem, saved: Boolean) {
        if (saved) db.saved().saveAlbum(SavedAlbumEntity.of(album)) else db.saved().forgetAlbum(album.id, System.currentTimeMillis())
    }

    suspend fun setArtistSaved(artist: ArtistItem, saved: Boolean) {
        if (saved) db.saved().saveArtist(SavedArtistEntity(artist.id, artist.title, artist.thumbnail, System.currentTimeMillis()))
        else db.saved().forgetArtist(artist.id, System.currentTimeMillis())
    }

    // Searches

    val recentSearches = db.searches().recent()
    suspend fun rememberSearch(query: String) = db.searches().remember(SearchEntity(query.trim(), System.currentTimeMillis()))
    suspend fun forgetSearch(query: String) = db.searches().forget(query)
    suspend fun clearSearches() = db.searches().clear()
}
