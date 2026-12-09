package com.nimaa.hidara.data.model

/** Fail closed for unknown online metadata; local device files are never affected. */
object MusicOnly {
    fun classify(videoType: String?, label: String?): Boolean? = when {
        videoType != null && videoType != "MUSIC_VIDEO_TYPE_ATV" -> false
        label == "Video" || label == "Episode" || label == "Podcast" -> false
        videoType == "MUSIC_VIDEO_TYPE_ATV" || label == "Song" -> true
        else -> null
    }
    fun allows(song: Song, enabled: Boolean): Boolean = !enabled || song.isLocalFile || (!song.isVideo && song.audioTrack == true)
    fun songs(songs: List<Song>, enabled: Boolean): List<Song> = if (!enabled) songs else songs.filter { allows(it, true) }
    private fun nonMusicLabel(value: String?): Boolean = value?.trim()?.lowercase()?.let {
        it in setOf("video", "videos", "music videos", "episode", "episodes", "podcast", "podcasts", "shorts")
    } == true
    fun item(item: MusicItem, enabled: Boolean): Boolean = !enabled || when (item) {
        is Song -> allows(item, true)
        is PlaylistItem -> !nonMusicLabel(item.subtitle)
        is ArtistItem -> !nonMusicLabel(item.subtitle)
        is AlbumItem -> true
    }
    fun shelves(shelves: List<Shelf>, enabled: Boolean): List<Shelf> = if (!enabled) shelves else shelves.mapNotNull { shelf ->
        if (nonMusicLabel(shelf.title)) return@mapNotNull null
        val items = shelf.items.filter { item(it, true) }
        if (items.isEmpty()) null else shelf.copy(items = items)
    }
    fun search(page: SearchPage, enabled: Boolean): SearchPage = if (!enabled) page else page.copy(top = page.top?.takeIf { item(it, true) }, shelves = shelves(page.shelves, true))
    fun suggestions(page: Suggestions, enabled: Boolean): Suggestions = if (!enabled) page else Suggestions(items = page.items.filter { item(it, true) })
    fun filter(filter: SearchFilter, enabled: Boolean): SearchFilter = if (enabled && filter == SearchFilter.Videos) SearchFilter.Songs else filter
    /** Keep the chosen index when removing earlier entries; otherwise choose the next allowed track. */
    fun <T> selection(items: List<T>, start: Int, allowed: (T) -> Boolean): Pair<List<T>, Int> {
        val indexed = items.withIndex().filter { allowed(it.value) }
        val index = indexed.indexOfFirst { it.index >= start }.takeIf { it >= 0 } ?: (indexed.size - 1).coerceAtLeast(0)
        return indexed.map { it.value } to index
    }
}
