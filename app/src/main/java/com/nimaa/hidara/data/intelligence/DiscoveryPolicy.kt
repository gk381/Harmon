package com.nimaa.hidara.data.intelligence

import com.nimaa.hidara.data.model.*
import java.util.Locale

/** Source-backed discovery only. Never infer popularity from the user's listening history. */
internal object DiscoveryPolicy {
    private val releaseTitles = setOf("albums", "singles", "singles & eps", "singles and eps", "eps", "new releases", "latest releases", "latest release", "releases")
    private val topicSuffix = Regex("\\s+-\\s+topic$")
    private val spaces = Regex("\\s+")
    private val chartTop = Regex("\\btop (?:\\d+ )?(?:music )?(?:songs|videos)\\b")
    private val officialVideoSuffix = Regex("\\s*(?:[(-]\\s*official (?:music )?video\\s*\\)?|\\[official (?:music )?video])$")
    fun nameKey(value: String) = value.trim().lowercase(Locale.ROOT).replace(topicSuffix, "").replace(spaces, " ")
    private fun trackKey(value: String) = nameKey(value).replace(officialVideoSuffix, "").trim()
    fun recording(song: Song) = trackKey(song.title) to nameKey(song.artists.firstOrNull()?.name.orEmpty())
    fun artists(likes: List<Song>, strict: Boolean): List<ArtistRef> {
        val refs = likes.asSequence().filter { it.isYouTube && MusicOnly.allows(it, strict) }.take(1000)
            .flatMap { it.artists.asSequence().filter { a -> a.name.isNotBlank() }.distinctBy { a -> nameKey(a.name) } }.toList()
        return refs.groupBy { nameKey(it.name) }.values.sortedByDescending { it.size }
            .map { group -> group.firstOrNull { it.id?.startsWith("UC") == true } ?: group.first() }
            .distinctBy { it.id?.takeIf { id -> id.startsWith("UC") } ?: nameKey(it.name) }.take(4)
    }
    fun matches(a: ArtistRef, b: ArtistRef): Boolean = if (!a.id.isNullOrBlank() && !b.id.isNullOrBlank()) a.id == b.id
        else nameKey(a.name).isNotEmpty() && nameKey(a.name) == nameKey(b.name)
    fun releases(page: ArtistPage, artist: ArtistRef, year: Int): List<AlbumItem> = page.shelves.asSequence()
        .filter { shelf -> nameKey(shelf.title) in releaseTitles }
        .flatMap { it.items.asSequence().filterIsInstance<AlbumItem>() }
        .filter { album -> (album.year?.toIntOrNull() ?: 0) in (year-1)..year && (album.artists.isEmpty() || album.artists.any { matches(it, artist) }) }
        .distinctBy { it.id }.sortedByDescending { it.year }.take(2).toList()
    fun releaseSongs(songs: List<Song>, artist: ArtistRef, strict: Boolean): List<Song> = songs.filter { song ->
        song.isYouTube && MusicOnly.allows(song, strict) && song.artists.any { matches(it, artist) }
    }.distinctBy { it.id }.take(6)
    fun chartTitle(title: String): Boolean {
        val t = nameKey(title)
        return (chartTop.containsMatchIn(t) || t.contains("trending")) &&
            !t.contains("podcast") && !t.contains("artists") && !t.contains("albums")
    }
    fun chartSongs(songs: List<Song>, strict: Boolean): List<Song> = songs.filter { it.isYouTube && MusicOnly.allows(it, strict) }.distinctBy { it.id }.take(24)
    fun likedArtistFallback(likes: List<Song>, shelves: List<Shelf>, strict: Boolean, shown: List<Song> = emptyList(), excluded: Set<String> = emptySet()): List<Song> {
        if (likes.isEmpty() || shelves.isEmpty() || shown.size >= 16) return emptyList()
        val likedIds = likes.mapTo(HashSet()) { it.id }
        val artists = likes.asSequence().filter { it.id !in excluded && MusicOnly.allows(it, strict) }
            .take(1000).flatMap { it.artists.asSequence() }.map { nameKey(it.name) }.filter { it.isNotEmpty() }.toSet()
        val known = likes.mapTo(HashSet(), ::recording)
        shown.mapTo(likedIds) { it.id }
        shown.mapTo(known, ::recording)
        return shelves.asSequence().flatMap { it.items.asSequence().filterIsInstance<Song>() }
            .filter { song -> song.isYouTube && song.id !in likedIds && song.id !in excluded && MusicOnly.allows(song, strict) &&
                song.artists.any { nameKey(it.name) in artists } && known.add(recording(song)) }
            .distinctBy { it.id }.take(16 - shown.size).toList()
    }
    fun matchingAudio(chart: Song, candidates: List<Song>): Song? = candidates.firstOrNull { candidate ->
        candidate.isYouTube && MusicOnly.allows(candidate, true) && trackKey(candidate.title) == trackKey(chart.title) &&
            candidate.artists.any { a -> chart.artists.any { b -> matches(a,b) } }
    }
}
