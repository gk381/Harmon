package com.nimaa.hidara.data.intelligence
import com.nimaa.hidara.data.model.*
fun main() {
    fun s(id:String, artist:String, title:String)=Song(id,title,listOf(ArtistRef(artist)),durationMs=180000,audioTrack=true)
    val seed=s("seed","Taylor Swift","English love song")
    val liked=(1..6).map { s("l$it","Taylor Swift","English love $it") }
    val fresh=(1..8).map { s("n$it",if(it%2==0) "Taylor Swift" else "Other artist", "English love new $it") }
    val wrong=s("wrong","Sanuka","Sinhala love song")
    val unknown=s("unknown","Unknown singer","Song")
    val blocked=fresh[0]; val skipped=fresh[1]
    val p=AdaptiveRanker.profile(emptyList(),liked).copy(removed=setOf(blocked.id),skippedRadio=setOf(skipped.id))
    val all=liked+fresh+wrong+unknown
    val radio=all.map { it.id }.toSet()
    var n=0
    fun verify(name:String, value:Boolean) { check(value) { name }; n++; println("PASS $name") }
    val ranked=AdaptiveRanker.rank(p,all,Mode.Radio,seed=seed,limit=6,sessionRadio=radio)
    verify("queue nonempty",ranked.size==6)
    verify("exact remove",blocked !in ranked)
    verify("skip excluded from radio",skipped !in ranked)
    verify("removed artist other songs remain",ranked.any { it.artistLine==blocked.artistLine })
    verify("no known language mismatch",wrong !in ranked)
    verify("no unclassified candidate for known seed",unknown !in ranked)
    verify("discovery quota",ranked.count { it.id !in p.liked }>=4)
    verify("liked artist remains",ranked.any { it.artistLine=="Taylor Swift" })
    verify("home remove",blocked !in AdaptiveRanker.rank(p,listOf(blocked,skipped),Mode.Home))
    verify("home skip not hard blocked",skipped in AdaptiveRanker.rank(p,listOf(skipped),Mode.Home))
    verify("unknown seed permits provider radio",SessionRecommendationPolicy.eligible(unknown,s("u","Other","Song"),setOf(unknown.id)))
    verify("unknown seed rejects known cross-language",!SessionRecommendationPolicy.eligible(wrong,unknown,setOf(wrong.id)))
    verify("Hindi script match",SessionRecommendationPolicy.eligible(s("h","A","हिंदी"),s("h2","B","गीत"),emptySet()))
    verify("Tamil script mismatch",!SessionRecommendationPolicy.eligible(s("t","A","தமிழ்"),s("h2","B","गीत"),emptySet()))
    verify("Korean script match",SessionRecommendationPolicy.eligible(s("k","A","한국어"),s("k2","B","노래"),emptySet()))
    verify("completed",SessionRecommendationPolicy.isCompletion(179000,180000))
    verify("crossfade completion allowance",SessionRecommendationPolicy.isCompletion(170000,180000))
    verify("late skip not completed",!SessionRecommendationPolicy.isCompletion(150000,180000))
    verify("unknown duration not completed",!SessionRecommendationPolicy.isCompletion(200000,0))
    val excluded = (1..80).map { s("blocked$it","Taylor Swift","English love blocked $it") }
    val limited = p.copy(removed = p.removed + excluded.map { it.id })
    verify("excluded candidates do not exhaust budget", AdaptiveRanker.rank(limited,excluded+fresh,Mode.Radio,seed=seed,limit=3,candidateBudget=60,sessionRadio=radio).size==3)
    verify("queued language mismatch", !SessionRecommendationPolicy.compatibleQueued(wrong, seed))
    verify("queued mood mismatch", !SessionRecommendationPolicy.compatibleQueued(s("energy","Taylor Swift","English workout remix"),seed))
    verify("queued mood match", SessionRecommendationPolicy.compatibleQueued(fresh[2], seed))
    verify("removed likes cannot seed radio", p.likedPriority.radioSeed(seed, emptyList(),p.now,false,liked.map { it.id }.toSet())==null)
    println("Session recommendation checks: $n passed")
}
