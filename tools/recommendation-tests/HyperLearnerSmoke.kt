package com.nimaa.hidara.data.intelligence
import com.nimaa.hidara.data.model.*
import java.time.ZoneId
import java.time.Instant

fun main() {
    val now=Instant.parse("2026-12-04T14:00:00Z").toEpochMilli(); val z=ZoneId.of("Asia/Colombo")
    fun song(id:String, artist:String)=Song(id,id,listOf(ArtistRef(artist)),durationMs=180000)
    val good=song("good","Artist A"); val bad=song("bad","Artist B")
    val newGood=song("new good","Artist A"); val newBad=song("new bad","Artist B")
    var n=0
    fun test(name:String, ok:Boolean){check(ok){name}; n++; println("PASS $name")}
    val events=(1..80).flatMap { i -> listOf(Listen(good,now-i*400000L,175000,false,recommended=true),Listen(bad,now-i*400000L+180000,5000,true,recommended=true)) }
    val cold=HyperLearner.Model.fit(emptyList(),now,z)
    val m=HyperLearner.Model.fit(events,now,z)
    test("cold start neutral",cold.bonus(good,null,now,Mode.Radio)==0.0 && cold.probability(good,null,now)==.5)
    test("logistic feedback learns completion",m.probability(good,null,now)>m.probability(bad,null,now))
    test("generalizes to unheard tracks by artist",m.probability(newGood,null,now)>m.probability(newBad,null,now))
    test("bandit gets actual autoplay observations",m.radioExamples==160)
    test("radio rank bonus prefers positive feedback",m.bonus(good,null,now,Mode.Radio)>m.bonus(bad,null,now,Mode.Radio))
    val manual=HyperLearner.Model.fit(events.map{it.copy(recommended=false)},now,z)
    test("manual listening not counted as bandit feedback",manual.radioExamples==0 && manual.examples==160)
    test("imported history excluded from training",HyperLearner.Model.fit(events.map{it.copy(imported=true)},now,z).examples==0)
    test("future and expired records excluded",HyperLearner.Model.fit(listOf(Listen(good,now+1,175000,false),Listen(good,now-121*86400000L,175000,false)),now,z).examples==0)
    test("bounded radio bonus",listOf(good,bad,newGood,newBad).all{m.bonus(it,null,now,Mode.Radio) in -.8.. .8})
    test("deterministic training",m.probability(good,null,now)==HyperLearner.Model.fit(events.reversed(),now,z).probability(good,null,now))
    val profile=AdaptiveRanker.profile(events,emptyList(),now,z)
    test("learned model attached to real ranking profile",profile.learner?.radioExamples==160)
    test("actual rank integrates learned taste",AdaptiveRanker.rank(profile,listOf(newBad,newGood),Mode.Radio,limit=1)==listOf(newGood))
    val pool=(1..300).map{song("track $it","Artist ${it%30}")}
    val history=(1..2400).map{Listen(pool[it%300],now-it*300000L,if(it%5==0) 5000 else 175000,it%5==0,recommended=it%2==0)}
    val start=System.nanoTime(); val p=AdaptiveRanker.profile(history,emptyList(),now,z); val trainMs=(System.nanoTime()-start)/1e6
    repeat(5){AdaptiveRanker.rank(p,pool,Mode.Radio,limit=20)}
    val begin=System.nanoTime(); repeat(25){AdaptiveRanker.rank(p,pool,Mode.Radio,limit=20)}
    println("PASS $n checks; profile incl training %.2f ms; mean rank 300 songs %.2f ms (JVM, not Android)".format(trainMs,(System.nanoTime()-begin)/25e6))
}
