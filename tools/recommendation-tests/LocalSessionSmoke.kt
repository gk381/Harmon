package com.nimaa.hidara.data.intelligence
import com.nimaa.hidara.data.model.*
import java.time.Instant
import java.time.ZoneId
fun main() {
    val now=Instant.parse("2026-12-04T08:00:00Z").toEpochMilli(); val zone=ZoneId.of("UTC"); val day=86_400_000L
    fun song(id:String, artist:String=id, title:String=id)=Song(id,title,listOf(ArtistRef(artist)),durationMs=180_000)
    val a=song("a"); val b=song("b"); val c=song("c"); val alt=song("b2","b","b (Official Audio)")
    fun event(s:Song,at:Long,skip:Boolean=false)=Listen(s,at,if(skip) 3000 else 170000,skip)
    fun build(es:List<Listen>,t:Long=now)=LocalSessionModel.build(es,t,zone)
    fun link(m:LocalSessionModel,x:Song,y:Song)=m.transition(LocalSessionModel.key(x),LocalSessionModel.key(y))
    val positive=(1..8).flatMap { i -> listOf(event(a,now-i*day),event(b,now-i*day+180_000)) }
    val negative=(1..8).flatMap { i -> listOf(event(a,now-i*day-4_000_000),event(c,now-i*day-3_820_000,true)) }
    val m=build(positive+negative); var count=0
    fun test(name:String,value:Boolean){check(value){name};count++;println("PASS $name")}
    test("positive item association",link(m,a,b)>.3)
    test("negative item association",link(m,a,c)<-.3)
    test("directional graph",link(m,b,a)==0.0)
    test("alternate upload shares learning",link(m,a,alt)==link(m,a,b))
    test("unknown pair neutral",link(m,c,b)==0.0)
    test("same recording neutral",link(m,b,alt)==0.0)
    test("single observation shrunk",link(build(positive.take(2)),a,b) < link(m,a,b))
    test("old session gap ignored",link(build(listOf(event(a,now-2*day),event(b,now-day))),a,b)==0.0)
    test("imported events excluded",link(build(positive.map{it.copy(imported=true)}),a,b)==0.0)
    test("future events excluded",link(build(listOf(event(a,now+1000),event(b,now+2000))),a,b)==0.0)
    test("expired events excluded",link(build(positive.map{it.copy(at=it.at-121*day)}),a,b)==0.0)
    test("skipped predecessor excluded",link(build(listOf(event(a,now-360000,true),event(b,now-180000))),a,b)==0.0)
    test("equal timestamps not ordered",link(build(listOf(event(a,now-180000),event(b,now-180000))),a,b)==0.0)
    val active=build(positive+event(a,now-180000))
    test("active session reinforces associated track",active.session(LocalSessionModel.key(b))>.2)
    test("expired session not used",build(positive).session(LocalSessionModel.key(b))==0.0)
    test("negative preference",m.affinity(c)<0.0)
    val timeEvents=(1..12).flatMap { i -> listOf(event(b,now-i*day),event(b,now-i*day+12*3600000,true)) }
    test("time bucket preference",build(timeEvents).affinity(b)>build(timeEvents,now+12*3600000).affinity(b))
    test("unknown track neutral",m.affinity(song("unseen"))==0.0)
    val p=AdaptiveRanker.profile(emptyList(),emptyList(),now,zone).copy(sessionModel=m,confidence=1.0)
    test("new model changes radio ranking",AdaptiveRanker.rank(p,listOf(c,b),Mode.Radio,seed=a,limit=1)==listOf(b))
    test("custom intent not reranked by new model",AdaptiveRanker.rank(p,listOf(c,b),Mode.Custom,seed=a,limit=2)==AdaptiveRanker.rank(p.copy(sessionModel=LocalSessionModel.EMPTY),listOf(c,b),Mode.Custom,seed=a,limit=2))
    test("deduplication stays intact",AdaptiveRanker.rank(p,listOf(b,alt,c),Mode.Radio,seed=a).count{LocalSessionModel.key(it)==LocalSessionModel.key(b)}==1)
    test("queued items excluded",AdaptiveRanker.rank(p,listOf(b,c),Mode.Radio,queued=listOf(b))==listOf(c))
    test("bounded scores",listOf(a,b,c).all{m.affinity(it) in -.5.. .5 && link(m,a,it) in -1.0..1.0})
    println("PASS $count LocalSession checks")
}
