package com.nimaa.hidara.data.intelligence
import com.nimaa.hidara.data.model.*
import java.time.ZoneId
fun main() {
    val now=1765000000000L
    val zone=ZoneId.of("UTC")
    fun song(id:String, artist:String, title:String="Track $id", artistId:String?=null, album:AlbumRef?=null)=Song(id,title,listOf(ArtistRef(artist,artistId)),album,durationMs=180000,audioTrack=true)
    val like=song("like","Sanuka","Sinhala Acoustic Love","artist-1",AlbumRef("Acoustic collection","album-a"))
    val artist=song("artist","SANUKA - Topic")
    val alias=song("alias","Another spelling",artistId="artist-1")
    val style=song("style","Other","Unplugged session")
    val language=song("language","Dinesh Gamage")
    val radio=song("radio","Unknown singer")
    val other=song("other","Different")
    val album=song("album","Various",album=like.album)
    val local=like.copy(id="local:7")
    val history=List(100){ Listen(other,now-4*86400000L-it*100000L,180000,false) }
    val p=AdaptiveRanker.profile(history,listOf(like),now,zone)
    val index=p.likedPriority
    var n=0
    fun verify(name:String,ok:Boolean){ check(ok){name}; n++; println("PASS $name") }
    fun tier(s:Song,mode:Mode=Mode.Radio,related:Boolean=false,age:Double=4.0,rejection:Double=0.0,previous:Boolean=false)=index.tier(s,mode,rejection,age,related,previous)
    verify("one like cold start",AdaptiveRanker.rank(AdaptiveRanker.profile(emptyList(),listOf(like),now,zone),listOf(other,artist),Mode.Radio).first()==artist)
    verify("liked artist above long listening history",AdaptiveRanker.rank(p,listOf(other,artist),Mode.Radio).first()==artist)
    verify("artist stable ID alias",tier(alias)==4)
    verify("artist normalized name",tier(artist)==4)
    verify("album match",tier(album)==3)
    verify("style synonym",tier(style)==2)
    verify("language match",tier(language)==1)
    verify("unrelated not boosted",tier(other)==0)
    verify("provider related with unknown metadata",tier(radio,related=true)==3)
    verify("provider radio match ranks before unrelated",AdaptiveRanker.rank(p,listOf(other,radio),Mode.Radio,likedRelated=setOf(radio.id)).first()==radio)
    verify("style ranks before unrelated history",AdaptiveRanker.rank(p,listOf(other,style),Mode.Home).first()==style)
    verify("language ranks before unrelated history",AdaptiveRanker.rank(p,listOf(other,language),Mode.Daily).first()==language)
    verify("recent repeat demoted",tier(artist,age=.01)==0)
    verify("previous daily song demoted",tier(artist,previous=true)==3)
    verify("rejection overrides",tier(artist,rejection=.6)==0)
    verify("local never boosted",tier(local,related=true)==0)
    verify("offline unaffected",tier(artist,Mode.Offline,true)==0)
    verify("manual custom unaffected",tier(artist,Mode.Custom,true)==0)
    verify("manual mood unaffected",tier(artist,Mode.Mood,true)==0)
    verify("unlike removes tier",LikedPriority.EMPTY.tier(artist,Mode.Radio,0.0,4.0,true)==0)
    verify("no likes retains upstream",AdaptiveRanker.rank(AdaptiveRanker.profile(emptyList(),emptyList(),now,zone),listOf(other,radio),Mode.Radio,likedRelated=setOf(radio.id)).first()==other)
    verify("queued recording excluded",artist !in AdaptiveRanker.rank(p,listOf(artist,other),Mode.Radio,queued=listOf(artist)))
    verify("explicit artist tier overrides diversity",AdaptiveRanker.rank(p,listOf(artist,other),Mode.Radio,queued=List(3){song("q$it","Sanuka")},limit=1)==listOf(artist))
    val rejected=AdaptiveRanker.profile(List(20){Listen(artist,now-4*86400000L-it*100000L,3000,true)},listOf(like),now,zone)
    verify("repeated skips still win over related provenance",AdaptiveRanker.rank(rejected,listOf(artist,other),Mode.Radio,likedRelated=setOf(artist.id)).first()==other)
    for(mode in listOf(Mode.Offline,Mode.Mood,Mode.Custom)) {
        val candidates=if(mode==Mode.Offline) listOf(local,other.copy(id="local:8")) else listOf(artist,style,other)
        verify("original ranking $mode",AdaptiveRanker.rank(p,candidates,mode,likedRelated=setOf(artist.id))==AdaptiveRanker.rank(p.copy(likedPriority=LikedPriority.EMPTY),candidates,mode))
    }
    verify("local likes never activate",!LikedPriority.build(listOf(local)).active)
    verify("liked seeds remain available",index.preferredSeeds()==listOf(like))
    val unseen = artist.copy(id="unheard", title="A new song")
    val heardAgain = other.copy(id="alternate-upload")
    val shelf = AdaptiveRanker.discover(p, listOf(like, other, heardAgain, unseen, unseen.copy(id="dup"),
        unseen.copy(id="video", title="Official clip", isVideo=true)), listOf(like), true)
    verify("discovery excludes known recordings, likes, duplicates and videos", shelf == listOf(unseen))
    verify("no repeated recording across personal shelves", AdaptiveRanker.discover(p, listOf(unseen), listOf(unseen.copy(id="different")), true).isEmpty())
    verify("no fabricated cold-start shelf", AdaptiveRanker.discover(AdaptiveRanker.profile(emptyList(),emptyList(),now,zone), listOf(unseen), emptyList(), true).isEmpty())
    val historyOnly = AdaptiveRanker.profile(history, emptyList(), now, zone)
    val heardArtist = other.copy(id="newtrack", title="Fresh recording")
    verify("history alone finds unheard favourite artist songs", AdaptiveRanker.discover(historyOnly, listOf(unseen,heardArtist), emptyList(), true)==listOf(heardArtist))
    val removedPool = List(300) { unseen.copy(id="removed-$it", title="Removed song $it") }
    val removalProfile = p.copy(removed = removedPool.map { it.id }.toSet())
    verify("removed discovery candidates do not exhaust budget", AdaptiveRanker.discover(removalProfile, removedPool + unseen, emptyList(), true) == listOf(unseen))
    println("Like-first checks: $n/$n passed")
}
