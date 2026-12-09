package com.nimaa.hidara.data.intelligence

import com.nimaa.hidara.data.model.ArtistRef
import com.nimaa.hidara.data.model.Song
import java.time.ZoneId
import java.time.Instant

private val now = Instant.parse("2026-12-04T14:00:00Z").toEpochMilli()
private val zone = ZoneId.of("Asia/Colombo")
private val day = 86_400_000L
private fun song(id: String, title: String=id, artist: String="artist-$id") = Song(id,title,listOf(ArtistRef(artist)),durationMs=180000)
private fun heard(s: Song, age: Long=day, skip: Boolean=false, ms: Long=170000, imported: Boolean=false) = Listen(s,now-age,ms,skip,imported)
private fun profile(events: List<Listen> = emptyList(), likes: List<Song> = emptyList()) = AdaptiveRanker.profile(events,likes,now,zone)
private var checks=0
private fun verify(name: String, result: Boolean) { check(result) { name }; checks++; println("PASS $name") }
fun main() {
    val empty=profile()
    val a=song("a","Moon","Artist A"); val b=song("b","Sun","Artist B")
    verify("cold start preserves first upstream song",AdaptiveRanker.rank(empty,listOf(a,b),Mode.Home).first()==a)
    verify("no candidates",AdaptiveRanker.rank(empty,emptyList(),Mode.Radio).isEmpty())
    verify("zero limit",AdaptiveRanker.rank(empty,listOf(a),Mode.Radio,limit=0).isEmpty())
    val skips=profile(List(10){heard(a,day+it*1000L,true,8000)}+List(8){heard(b,day+it*1000L)})
    verify("repeated skips demote song",AdaptiveRanker.rank(skips,listOf(a,b),Mode.Radio).first()==b)
    verify("negative feedback score",skips.tracks.getValue(a.id)<0)
    verify("positive completion score",skips.tracks.getValue(b.id)>0)
    val completed=profile(listOf(heard(a,day,ms=175000),heard(b,day,ms=31000)))
    verify("completion differentiates feedback",completed.tracks.getValue(a.id)>completed.tracks.getValue(b.id))
    val recency=profile(listOf(heard(a,2*day),heard(b,70*day)))
    verify("recent taste outweighs older taste",recency.tracks.getValue(a.id)>recency.tracks.getValue(b.id))
    verify("liked songs boost ranking",AdaptiveRanker.rank(profile(likes=List(15){song("like$it",artist="Artist B")}+b),listOf(a,b),Mode.Home).first()==b)
    verify("imported history lower confidence",profile(listOf(heard(a,imported=true))).confidence<profile(listOf(heard(a))).confidence)
    verify("no inferred context from imported time",profile(listOf(heard(a,imported=true))).time.isEmpty())
    val alt=song("alt","Moon (Official Video)","Artist A - Topic")
    verify("recording key handles topic and video suffix",AdaptiveRanker.recording(a)==AdaptiveRanker.recording(alt))
    verify("duplicate IDs and recordings removed",AdaptiveRanker.rank(empty,listOf(a,a,alt,b),Mode.Radio).size==2)
    verify("queued recordings excluded",AdaptiveRanker.rank(empty,listOf(alt,b),Mode.Radio,queued=listOf(a))==listOf(b))
    verify("seed excluded",AdaptiveRanker.rank(empty,listOf(a,b),Mode.Radio,seed=a)==listOf(b))
    val cover=song("cover","Moon","Different Artist")
    verify("different artist cover retained",AdaptiveRanker.rank(empty,listOf(a,cover),Mode.Radio).size==2)
    val remix=song("remix","Moon (Remix)","Artist A")
    verify("remix retained",AdaptiveRanker.rank(empty,listOf(a,remix),Mode.Radio).size==2)
    val same=(1..12).map{song("same$it",artist="A")}; val others=(1..12).map{song("other$it",artist="B$it")}
    val diverse=AdaptiveRanker.rank(empty,same+others,Mode.Radio,limit=12)
    verify("artist diversity cap with alternatives",diverse.count{it.artistLine=="A"}<=3)
    verify("same artist fallback when no alternative",AdaptiveRanker.rank(empty,same,Mode.Radio,limit=10).size==10)
    val si=song("si","ආදරේ","Sanuka Wickramasinghe"); val roman=song("roman","Adare","Dinesh Gamage"); val ta=song("ta","தமிழ் பாடல்","Tamil singer")
    val siProfile=profile(List(14){heard(si,day+it*1000L)})
    verify("Sinhala script profile",siProfile.language.getValue("si")>0)
    verify("Sinhala transliterated artist match",AdaptiveRanker.rank(siProfile,listOf(ta,roman),Mode.Radio,seed=si).first()==roman)
    verify("Unicode marks preserved",AdaptiveRanker.norm("ආදරේ")=="ආදරේ")
    verify("unidentified Latin title not assumed English",profile(listOf(heard(a))).language.isEmpty())
    val morning=profile(listOf(heard(a,day),heard(b,day+12*3600000)))
    verify("time context learned",morning.time.getValue("artist a")>morning.time.getValue("artist b"))
    val transitions=profile(listOf(heard(a,day+180000),heard(b,day)))
    verify("session transition learned",transitions.transitions.getValue("artist a" to "artist b")>0)
    verify("skip transition excluded",profile(listOf(heard(a,day+180000),heard(b,day,true))).transitions.isEmpty())
    verify("long gap transition excluded",profile(listOf(heard(a,day*2),heard(b,day))).transitions.isEmpty())
    val local=song("local:3"); verify("online mode excludes local file",AdaptiveRanker.rank(empty,listOf(local),Mode.Radio).isEmpty())
    verify("offline mode supports local file",AdaptiveRanker.rank(empty,listOf(local),Mode.Offline)==listOf(local))
    val radio=(1..60).map{song("r$it")}
    verify("previous mix demotion",AdaptiveRanker.rank(empty,radio,Mode.Daily,previous=radio.take(30).map{it.id}.toSet()).none{it in radio.take(30)})
    verify("rank output bounded",AdaptiveRanker.rank(empty,radio,Mode.Radio,limit=20).size==20)
    verify("rank deterministic",AdaptiveRanker.rank(siProfile,radio,Mode.Radio)==AdaptiveRanker.rank(siProfile,radio,Mode.Radio))
    val localMany=(1..600).map{song("local:$it")}; val old=localMany.last(); val oldProfile=profile(List(20){heard(old,day*2+it*1000L)},listOf(old))
    verify("known offline songs outside first 300 included",AdaptiveRanker.rank(oldProfile,localMany,Mode.Offline).contains(old))
    val skippedRecording = profile(List(12){heard(a,day+it*1000L,true,3000)})
    verify("alternate upload inherits strong rejection",AdaptiveRanker.rank(skippedRecording,listOf(alt,b),Mode.Radio)==listOf(b))
    verify("narrow radio retains a fallback",AdaptiveRanker.rank(skippedRecording,listOf(alt),Mode.Radio)==listOf(alt))
    verify("custom intent does not suppress recording",AdaptiveRanker.rank(skippedRecording,listOf(alt,b),Mode.Custom).size==2)
    val recovered=profile(List(12){heard(a,day*30+it*1000L,true,3000)}+List(12){heard(alt,day+it*1000L)})
    verify("positive recent plays recover recording preference",recovered.feedback.values.single().preference>0)
    verify("one skip is not strong rejection",profile(listOf(heard(a,skip=true,ms=3000))).feedback.values.single().rejection<.55)
    val discoverySongs=(1..30).map{song("discover$it")}
    val adventurous=profile(discoverySongs.map{heard(it)})
    val cautious=profile(discoverySongs.map{heard(it,skip=true,ms=3000)})
    verify("discovery adapts to observed first plays",adventurous.discoveryRate>cautious.discoveryRate)
    verify("discovery bounded",adventurous.discoveryRate in .12.. .45 && cautious.discoveryRate in .12.. .45)
    verify("future events ignored",profile(listOf(Listen(a,now+1000,170000,false))).tracks.isEmpty())
    verify("expired events ignored",profile(listOf(heard(a,121*day))).tracks.isEmpty())
    val queueTail=(1..3).map{song("tail$it",artist="A")}
    verify("queue tail affects artist diversity",AdaptiveRanker.rank(empty,same+others,Mode.Radio,queued=queueTail,limit=4).none{it.artistLine=="A"})
    val offlineSample=AdaptiveRanker.rank(empty,localMany,Mode.Offline,limit=60)
    verify("offline sampling explores beyond first 300",offlineSample.any{it.id.substringAfter(':').toInt()>300})
    val x=song("x",artist="Artist X"); val y=song("y",artist="Artist Y"); val z=song("z",artist="Artist Z")
    val sequential=empty.copy(transitions=mapOf(("artist x" to "artist z") to 20.0))
    verify("continuity adapts after each selected track",AdaptiveRanker.rank(sequential,listOf(x,y,z),Mode.Radio,limit=2)==listOf(x,z))
    val big=(1..300).map{song("big$it",artist="Artist ${it%40}")}
    val large=profile(List(2400){heard(big[it%300],(it/20+1)*day, it%9==0, (it%180)*1000L)})
    val start=System.nanoTime(); repeat(20){AdaptiveRanker.rank(large,big,Mode.Radio,limit=20)}; val elapsed=(System.nanoTime()-start)/20/1_000_000.0
    println("PASS $checks checks; JVM average 300-candidate rank (20 iterations): %.2f ms; not an Android benchmark".format(elapsed))
}
