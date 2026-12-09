package com.nimaa.hidara.data.intelligence

import com.nimaa.hidara.data.model.*
import java.time.ZoneId

fun main() {
    val now = 1765000000000L
    val zone = ZoneId.of("UTC")
    fun track(id:String, artist:String, title:String="Track $id", album:AlbumRef?=null, audio:Boolean?=true) =
        Song(id,title,listOf(ArtistRef(artist)),album,durationMs=180000,audioTrack=audio)
    val liked=track("liked","Sanuka","Adare Sinhala",AlbumRef("Album","album1"))
    val same=track("same","SANUKA - Topic")
    val unrelated=track("other","Other")
    val similar=track("similar","Other","Love Sinhala")
    val album=track("album","Other",album=liked.album)
    val p=AdaptiveRanker.profile(emptyList(),listOf(liked),now,zone)
    val index=p.likedPriority
    var n=0
    fun verify(name:String, ok:Boolean) { check(ok){name}; n++; println("PASS $name") }
    verify("empty likes no bonus",LikedPriority.EMPTY.affinity(same)==0.0)
    verify("liked artist normalization",index.affinity(same)>index.affinity(unrelated))
    verify("same album",index.affinity(album)>0)
    verify("matching mood and language",index.affinity(similar)>0)
    verify("cold start one like prioritizes artist",AdaptiveRanker.rank(p,listOf(unrelated,same),Mode.Radio).first()==same)
    verify("home priority",AdaptiveRanker.rank(p,listOf(unrelated,same),Mode.Home).first()==same)
    verify("daily priority",AdaptiveRanker.rank(p,listOf(unrelated,same),Mode.Daily).first()==same)
    verify("custom preserved",index.bonus(same,Mode.Custom,0.0,5.0)==0.0)
    verify("mood preserved",index.bonus(same,Mode.Mood,0.0,5.0)==0.0)
    verify("strong rejection blocks boost",index.bonus(same,Mode.Radio,.7,5.0)==0.0)
    verify("recent fatigue reduces boost",index.bonus(same,Mode.Radio,0.0,0.0)<index.bonus(same,Mode.Radio,0.0,5.0))
    verify("unlike removes priority",AdaptiveRanker.profile(emptyList(),emptyList(),now,zone).likedPriority.affinity(same)==0.0)
    verify("radio seed",index.radioSeed(unrelated,emptyList(),now,true)==liked)
    verify("queued like remains a discovery seed, not an appended song",index.radioSeed(unrelated,listOf(liked),now,true)==liked)
    verify("local seed excluded",LikedPriority.build(listOf(liked.copy(id="local:9"))).radioSeed(unrelated,emptyList(),now,false)==null)
    verify("unknown video blocked",LikedPriority.build(listOf(liked.copy(audioTrack=null))).radioSeed(unrelated,emptyList(),now,true)==null)
    verify("duplicate likes don't amplify",LikedPriority.build(listOf(liked,liked)).affinity(same)==index.affinity(same))
    val many=(0..650).map{track("local:$it","Unrelated $it")}.toMutableList()
    val target=track("local:target","Sanuka")
    many.add(617,target)
    verify("offline ranking unchanged with priority layer disabled",AdaptiveRanker.rank(p,many,Mode.Offline,limit=12,candidateBudget=150)==AdaptiveRanker.rank(p.copy(likedPriority=LikedPriority.EMPTY),many,Mode.Offline,limit=12,candidateBudget=150))
    verify("offline bonus zero for online catalog song",index.bonus(same,Mode.Offline,0.0,5.0)==0.0)
    verify("offline bonus zero for local song",index.bonus(target,Mode.Offline,0.0,5.0)==0.0)
    verify("local candidate never boosted",index.bonus(target,Mode.Radio,0.0,5.0)==0.0)
    verify("local affinity zero",index.affinity(target)==0.0)
    verify("local likes do not activate extra priority",!LikedPriority.build(listOf(target)).active)
    verify("local likes do not change online priority",LikedPriority.build(listOf(liked,target)).affinity(same)==index.affinity(same))
    verify("local playback cannot request liked radio",index.radioSeed(target,emptyList(),now,true)==null)
    for (budget in listOf(60,150,300)) {
        val history=List(25){Listen(many[it],now-100000L-it*100000L,180000,false)}
        val mixed=AdaptiveRanker.profile(history,listOf(liked,target),now,zone)
        verify("offline regression with history budget $budget",AdaptiveRanker.rank(mixed,many,Mode.Offline,limit=30,candidateBudget=budget)==AdaptiveRanker.rank(mixed.copy(likedPriority=LikedPriority.EMPTY),many,Mode.Offline,limit=30,candidateBudget=budget))
    }
    verify("queued liked artist song not repeated",same !in AdaptiveRanker.rank(p,listOf(same,unrelated),Mode.Radio,queued=listOf(same)))
    val skipped=AdaptiveRanker.profile(List(20){Listen(same,now-100000L-it*100000L,3000,true)},listOf(liked),now,zone)
    verify("repeated skips still demote",AdaptiveRanker.rank(skipped,listOf(same,unrelated),Mode.Radio).first()==unrelated)
    println("Liked priority: $n/$n passed")
}
