package com.nimaa.hidara.data.intelligence
import com.nimaa.hidara.data.model.*
fun main() {
    val a=ArtistRef("Singer A","UCa"); val b=ArtistRef("Singer B","UCb")
    fun song(id:String,artist:ArtistRef=a,audio:Boolean?=true)=Song(id,"Track $id",listOf(artist),audioTrack=audio,isVideo=audio==false)
    fun album(id:String,year:String?,artist:ArtistRef=a)=AlbumItem(id,id,listOf(artist),year)
    var n=0
    fun test(label:String,ok:Boolean){check(ok){label};n++;println("PASS $label")}
    test("liked artists weighted",DiscoveryPolicy.artists(listOf(song("1",b),song("2"),song("3")),true)==listOf(a,b))
    test("offline excluded",DiscoveryPolicy.artists(listOf(song("local:1")),false).isEmpty())
    test("strict likes excluded",DiscoveryPolicy.artists(listOf(song("1",a,false)),true).isEmpty())
    test("known artist ID preferred",DiscoveryPolicy.artists(listOf(song("1",a.copy(id=null)),song("2")),true)==listOf(a))
    test("artist cap",DiscoveryPolicy.artists((1..10).map { song("$it",ArtistRef("Singer $it","UC$it")) },true).size==4)
    val page=ArtistPage(ArtistItem("UCa","Singer A"),shelves=listOf(Shelf("Singles",listOf(album("old","2021"),album("new","2026"),album("recent","2025"),album("future","2027"),album("unknown",null),album("wrong","2026",b))),Shelf("Related artists",listOf(album("related","2026")))))
    test("dated recent releases only",DiscoveryPolicy.releases(page,a,2026).map{it.id}==listOf("new","recent"))
    test("stable IDs distinguish artists",!DiscoveryPolicy.matches(a,b.copy(name=a.name)))
    test("missing ID exact name",DiscoveryPolicy.matches(a,ArtistRef("Singer A - Topic")))
    test("wrong artist omitted",DiscoveryPolicy.releaseSongs(listOf(song("1",b),song("2")),a,true).map{it.id}==listOf("2"))
    test("video omitted strict",DiscoveryPolicy.releaseSongs(listOf(song("1",a,false)),a,true).isEmpty())
    test("chart title recognition",listOf("Daily Top Music Videos - Global","Weekly Top Songs","Trending songs","Top 100 Songs").all(DiscoveryPolicy::chartTitle))
    test("not arbitrary recommendations",listOf("Quick picks","Top artists","Trending podcasts","New releases").none(DiscoveryPolicy::chartTitle))
    test("chart order and dedup",DiscoveryPolicy.chartSongs(listOf(song("2"),song("1"),song("2"),song("local:1")),true).map{it.id}==listOf("2","1"))
    test("chart limit",DiscoveryPolicy.chartSongs((1..50).map{song("$it")},true).size==24)
    val video=song("1",a,false); val audio=song("2").copy(title=video.title)
    test("resolve only matching audio",DiscoveryPolicy.matchingAudio(video,listOf(audio.copy(artists=listOf(b)),audio))==audio)
    test("no fake match",DiscoveryPolicy.matchingAudio(video,listOf(audio.copy(title="Different")))==null)
    test("unknown audio rejected",DiscoveryPolicy.matchingAudio(video,listOf(audio.copy(audioTrack=null)))==null)
    val card = song("a")
    val cards = listOf(card, card.copy(title = "Renamed"), ArtistItem("a",card.title))
    test("duplicate cards collapse but different item types retain separate keys", cards.distinctBy { it.shelfKey }.size == 2)
    val fallback = (1..20).map { song("pick$it") }
    test("excluded results do not consume fallback capacity", DiscoveryPolicy.likedArtistFallback(listOf(card),
        listOf(Shelf("home",fallback)),true,excluded=fallback.take(4).map { it.id }.toSet()) == fallback.drop(4))
    println("$n checks passed")
}
