package com.nimaa.hidara

import com.nimaa.hidara.data.model.*
import org.junit.Test

class MusicOnlyPolicyTest {
    private val audio = Song("a", "Audio", audioTrack = true)
    private val video = Song("v", "Video", isVideo = true, audioTrack = false)
    private val unknown = Song("u", "Unknown")
    private val local = Song("local:42", "Local")
    @Test fun classification() {
        check(MusicOnly.classify("MUSIC_VIDEO_TYPE_ATV", null) == true)
        check(MusicOnly.classify("MUSIC_VIDEO_TYPE_OMV", "Song") == false)
        check(MusicOnly.classify("MUSIC_VIDEO_TYPE_UGC", null) == false)
        check(MusicOnly.classify(null, "Episode") == false)
        check(MusicOnly.classify(null, null) == null)
        check(MusicOnly.classify(null, "Song") == true)
    }
    @Test fun toggleAndLocal() {
        val tracks = listOf(audio, video, unknown, local)
        check(MusicOnly.songs(tracks, true) == listOf(audio, local))
        check(MusicOnly.songs(tracks, false) == tracks)
        check(!MusicOnly.allows(video.copy(audioTrack = true), true))
    }
    @Test fun searchAndSuggestions() {
        val page = SearchPage(video, listOf(Shelf("Songs", listOf(audio, unknown)), Shelf("Videos", listOf(video)), Shelf("Albums", listOf(AlbumItem("album", "Album")))))
        val strict = MusicOnly.search(page, true)
        check(strict.top == null && strict.shelves.map { it.title } == listOf("Songs", "Albums"))
        check(strict.shelves.first().items == listOf(audio))
        val suggestions = Suggestions(listOf("unverified words"), listOf(audio, video))
        check(MusicOnly.suggestions(suggestions, true) == Suggestions(items = listOf(audio)))
        check(MusicOnly.suggestions(suggestions, false) == suggestions)
        check(MusicOnly.filter(SearchFilter.Videos, true) == SearchFilter.Songs)
    }
    @Test fun queueSelection() {
        val tracks = listOf(video, audio, unknown, local)
        check(MusicOnly.selection(tracks, 1) { MusicOnly.allows(it, true) } == (listOf(audio, local) to 0))
        check(MusicOnly.selection(tracks, 2) { MusicOnly.allows(it, true) } == (listOf(audio, local) to 1))
        check(MusicOnly.selection(listOf(video), 0) { MusicOnly.allows(it, true) }.first.isEmpty())
    }
}
