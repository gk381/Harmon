package com.nimaa.hidara.data.intelligence
import com.nimaa.hidara.data.model.*
import java.time.Instant
import java.time.ZoneId
import java.io.File
fun main(){
    val now=Instant.parse("2026-12-04T14:00:00Z").toEpochMilli();val zone=ZoneId.of("Asia/Colombo");val day=86400000L
    fun song(id:String,artist:String=id, title:String=id)=Song(id,title,listOf(ArtistRef(artist)),durationMs=180000)
    val a=song("a","Artist A");val b=song("b","Artist B");val c=song("c","Artist C");val a2=song("a2","Artist A","a (Official Video)")
    var n=0;fun checkIt(name:String,ok:Boolean){check(ok){name};n++;println("PASS $name")}
    val events=(1..100).map{Listen(if(it%2==0)a else b,now-(101-it)*100000L,if(it%2==0)170000 else 3000,it%2!=0,recommended=true)}
    val previous=events.take(90);val old=HyperLearner.Model.fit(previous,now,zone)
    val inc=HyperLearner.Model.refresh(old,HyperLearner.Model.ordered(previous,now),events,now,zone);val full=HyperLearner.Model.fit(events,now,zone)
    checkIt("append-only training touches only ten new events",inc.incrementalEvents==10)
    checkIt("incremental equals full prediction",listOf(a,b,c).all{inc.probability(it,null,now)==full.probability(it,null,now)})
    checkIt("incremental equals full bandit",listOf(a,b,c).all{inc.bonus(it,a,now,Mode.Radio)==full.bonus(it,a,now,Mode.Radio)})
    checkIt("no new events returns cached object",HyperLearner.Model.refresh(inc,HyperLearner.Model.ordered(events,now),events,now,zone)===inc)
    val deleted=events.drop(1);val rebuild=HyperLearner.Model.refresh(inc,HyperLearner.Model.ordered(events,now),deleted,now,zone)
    checkIt("history deletion rebuilds",rebuild.incrementalEvents==0 && rebuild.examples==99)
    checkIt("time epoch change rebuilds",HyperLearner.Model.refresh(inc,HyperLearner.Model.ordered(events,now),events,now+7*3600000L,zone).incrementalEvents==0)
    checkIt("prequential skill is bounded",full.quality in 0.0..1.0)
    val ordered=HyperLearner.Model.ordered(events,now);val file=File.createTempFile("virel-omni",".bin")
    try {
        full.save(file,ordered);val restored=HyperLearner.Model.load(file,ordered,now,zone)
        checkIt("persistent cache roundtrip",restored!=null && restored.probability(a,b,now)==full.probability(a,b,now))
        checkIt("persistent cache rejects changed history",HyperLearner.Model.load(file,ordered.drop(1),now,zone)==null)
        checkIt("persistent cache rejects different time zone",HyperLearner.Model.load(file,ordered,now,ZoneId.of("UTC"))==null)
        file.writeText("corrupt");checkIt("corrupt cache safely ignored",HyperLearner.Model.load(file,ordered,now,zone)==null)
    } finally {file.delete()}
    fun context(es:List<Listen>)=OmniContext.build(es,now,zone)
    fun score(ctx:OmniContext,s:Song):Double {val m=AdaptiveRanker.meta(s);return ctx.score(s,m.record,m.artists,m.lang,m.moods,now,Mode.Radio)}
    val recent=(1..12).map{Listen(a,now-it*180000,170000,false)};val stale=(1..12).map{Listen(b,now-(30*day+it*180000),170000,false)}
    checkIt("taste drift detects recent artist shift",context(recent+stale).drift>0.1)
    checkIt("current session intent prefers current artist",score(context(recent),song("new","Artist A"))>score(context(recent),song("other","Artist B")))
    checkIt("recording fatigue shared across uploads",score(context(recent),a)==score(context(recent),a2))
    checkIt("fatigue demotes repeated recording vs fresh same-artist song",score(context(recent),a)<score(context(recent),song("fresh","Artist A")))
    checkIt("rested favourite gets rediscovery boost",score(context(stale),b)>score(context(stale),song("fresh b","Artist B")))
    val seq=(1..5).flatMap{i->listOf(Listen(a,now-i*1000000L,170000,false),Listen(b,now-i*1000000L+180000,170000,false),Listen(c,now-i*1000000L+360000,170000,false))}
    val graph=context(seq)
    checkIt("second order transition learning",graph.sequence(AdaptiveRanker.artists(a),AdaptiveRanker.artists(b),AdaptiveRanker.artists(c))>graph.sequence(AdaptiveRanker.artists(c),AdaptiveRanker.artists(b),AdaptiveRanker.artists(c)))
    checkIt("fusion boosts agreement across independent lists",CandidateFusion.fuse(listOf(listOf(a,b,c),listOf(c,b,a2))).first()==a)
    checkIt("fusion collapses alternate recordings",CandidateFusion.fuse(listOf(listOf(a,a2,b),listOf(a2,c))).size==3)
    checkIt("fusion respects limit",CandidateFusion.fuse(listOf(listOf(a,b,c)),limit=1)==listOf(a))
    println("PASS $n Omni checks")
}
