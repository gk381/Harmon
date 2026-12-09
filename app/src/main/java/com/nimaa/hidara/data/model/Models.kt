package com.nimaa.hidara.data.model

/** Something that can sit in a shelf or a search result. */
sealed interface MusicItem {
    val id: String
    val title: String
    val thumbnail: String?
}

/** Stable identity across provider pages, including mixed artist and track results. */
val MusicItem.shelfKey: String get() = when (this) {
    is Song -> "song:$id"
    is ArtistItem -> "artist:$id"
    is AlbumItem -> "album:$id"
    is PlaylistItem -> "playlist:$id"
}

data class ArtistRef(val name: String, val id: String? = null)

data class AlbumRef(val title: String, val id: String)

data class Song(
    /** YouTube video id, or "local:<MediaStore id>" for files on the phone. */
    override val id: String,
    override val title: String,
    val artists: List<ArtistRef> = emptyList(),
    val album: AlbumRef? = null,
    val durationMs: Long? = null,
    override val thumbnail: String? = null,
    val isVideo: Boolean = false,
    val explicit: Boolean = false,
    /** Set for downloaded and phone files: what to play instead of streaming. */
    val localUri: String? = null,
    val audioTrack: Boolean? = null,
) : MusicItem {
    val artistLine: String get() = artists.joinToString(", ") { it.name }
    val isLocalFile: Boolean get() = id.startsWith(LOCAL_PREFIX)
    val isYouTube: Boolean get() = !isLocalFile

    companion object {
        const val LOCAL_PREFIX = "local:"
    }
}

data class AlbumItem(
    override val id: String,
    override val title: String,
    val artists: List<ArtistRef> = emptyList(),
    val year: String? = null,
    override val thumbnail: String? = null,
    val isSingle: Boolean = false,
) : MusicItem {
    val artistLine: String get() = artists.joinToString(", ") { it.name }
}

data class ArtistItem(
    override val id: String,
    override val title: String,
    val subtitle: String? = null,
    override val thumbnail: String? = null,
) : MusicItem

data class PlaylistItem(
    /** Without the "VL" browse prefix. */
    override val id: String,
    override val title: String,
    val subtitle: String? = null,
    override val thumbnail: String? = null,
) : MusicItem

/** A titled row of items: a home shelf, a search category, an artist's albums. */
data class Shelf(
    val title: String,
    val items: List<MusicItem>,
    val subtitle: String? = null,
)

data class AlbumPage(
    val album: AlbumItem,
    val songs: List<Song>,
    val description: String? = null,
    val otherVersions: List<AlbumItem> = emptyList(),
)

data class ArtistPage(
    val artist: ArtistItem,
    val description: String? = null,
    val subscribers: String? = null,
    val shelves: List<Shelf> = emptyList(),
    /** Playlist id that plays a radio from this artist. */
    val radioId: String? = null,
)

data class PlaylistPage(
    val playlist: PlaylistItem,
    val songs: List<Song>,
    val author: String? = null,
    val count: String? = null,
)

data class SearchPage(
    val top: MusicItem? = null,
    val shelves: List<Shelf> = emptyList(),
)

/** What the YouTube Music "next" endpoint says about a song. */
data class NextPage(
    val songs: List<Song>,
    val lyricsBrowseId: String? = null,
    val relatedBrowseId: String? = null,
    /** The radio's tuner: "Chill", "Pump-up", "1990s", "Tamil"..., each its own take on the radio. */
    val tuners: List<Tuner> = emptyList(),
)

/** One of YouTube Music's radio tuner chips. */
data class Tuner(val label: String, val playlistId: String, val params: String?)

/** What shows while typing a search: words to search for, and results to open straight away. */
data class Suggestions(val texts: List<String> = emptyList(), val items: List<MusicItem> = emptyList())

enum class SearchFilter(val params: String?) {
    All(null),
    Songs("EgWKAQIIAWoMEA4QChADEAQQCRAF"),
    Videos("EgWKAQIQAWoMEA4QChADEAQQCRAF"),
    Albums("EgWKAQIYAWoMEA4QChADEAQQCRAF"),
    Artists("EgWKAQIgAWoMEA4QChADEAQQCRAF"),
    Playlists("EgeKAQQoAEABagwQDhAKEAMQBBAJEAU="),
}

/** A tile that opens a page of shelves: a mood, a genre, "Charts". [color] is YouTube Music's own (ARGB). */
data class Category(val title: String, val browseId: String, val params: String?, val color: Long? = null)

/** Explore: the shortcuts at its top, the moods and genres, and whatever shelves follow. */
data class ExplorePage(val shortcuts: List<Category>, val moods: List<Category>, val shelves: List<Shelf>)
