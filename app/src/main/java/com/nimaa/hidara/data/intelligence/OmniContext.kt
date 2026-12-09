package com.nimaa.hidara.data.intelligence

import com.nimaa.hidara.data.model.Song
import java.time.Instant
import java.time.ZoneId
import kotlin.math.*

/** One compact context snapshot for taste drift, current intent, weekly preferences,
 * recording fatigue/rediscovery and bounded second-order transitions. */
internal class OmniContext private constructor(
    private val short:Map<String,Double>,private val long:Map<String,Double>,
    private val session:Map<String,Double>,private val weekday:Map<String,Double>,
    private val albums:Map<String,Double>,private val fatigue:Map<String,Double>,
    private val lastPlayed:Map<String,Long>,private val positive:Map<String,Double>,
    private val trigrams:Map<Triple<String,String,String>,Double>,
    private val graph:Map<String,Map<String,Double>>,val drift:Double,
) {
    private fun key(song:Song,rec:String?)=rec?:"id:${song.id}"
    fun score(song:Song,rec:String?,artists:Set<String>,lang:String?,moods:Set<String>,now:Long,mode:Mode):Double {
        val k=key(song,rec); var intent=0.0; var taste=0.0; var weekly=0.0
        fun match(t:String) {
            taste=max(taste,tanh(((short[t]?:0.0)*(.6+drift*.4)+(long[t]?:0.0)*(.4-drift*.3))/3))
            intent=max(intent,tanh((session[t]?:0.0)/2.5)); weekly=max(weekly,tanh((weekday[t]?:0.0)/3))
        }
        artists.forEach{match("a:$it")};lang?.let{match("l:$it")};moods.forEach{match("m:$it")}
        val album=song.album?.id?.let{tanh((albums[it]?:0.0)/3)}?:0.0
        val age=(now-(lastPlayed[k]?:now))/DAY
        val rest=if(age in 10.0..90.0 && (positive[k]?:0.0)>1.4) .22*tanh(age/28) else 0.0
        val tired=(fatigue[k]?:0.0).let { .32*tanh((it-1.0).coerceAtLeast(0.0)/2) }
        val sessionWeight=if(mode==Mode.Radio || mode==Mode.Offline) .24 else .08
        return .23*taste+sessionWeight*intent+.10*weekly+.12*album+rest-tired
    }
    fun sequence(before:Set<String>,last:Set<String>,next:Set<String>):Double {
        var best=0.0;var link=0.0
        for(a in last) for(b in next){
            link=max(link,graph[a]?.get(b)?:0.0)
            for(p in before)best=max(best,trigrams[Triple(p,a,b)]?:0.0)
        }
        return .26*tanh(best/2)+.10*tanh(link/3)
    }
    companion object {
        private const val DAY=86400000.0
        val EMPTY=OmniContext(emptyMap(),emptyMap(),emptyMap(),emptyMap(),emptyMap(),emptyMap(),emptyMap(),emptyMap(),emptyMap(),emptyMap(),0.0)
        fun build(events:List<Listen>,now:Long,zone:ZoneId):OmniContext {
            val s=HashMap<String,Double>();val l=HashMap<String,Double>();val session=HashMap<String,Double>();val week=HashMap<String,Double>();val albums=HashMap<String,Double>();val fatigue=HashMap<String,Double>();val positive=HashMap<String,Double>();val played=HashMap<String,Long>();val tri=HashMap<Triple<String,String,String>,Double>();val graph=HashMap<String,MutableMap<String,Double>>()
            fun add(m:MutableMap<String,Double>,k:String,v:Double){m[k]=(m[k]?:0.0)+v}
            val today=Instant.ofEpochMilli(now).atZone(zone).dayOfWeek
            val ordered=events.filter{!it.imported && it.at<=now && now-it.at<=120*DAY}.sortedByDescending{it.at}.take(2400)
            var boundary=now;var active=true
            for(e in ordered) {
                val age=(now-e.at)/DAY;if(age !in 0.0..120.0)continue
                val m=AdaptiveRanker.meta(e.song);val k=m.record?:"id:${e.song.id}"
                val completion=(e.ms.toDouble()/(e.song.durationMs?.takeIf{it>0}?:180000L)).coerceIn(0.0,1.0)
                val r=if(e.skipped) -(1-completion) else .25+.75*completion
                if(boundary-e.at>2_700_000L)active=false;boundary=e.at
                val sameDay=Instant.ofEpochMilli(e.at).atZone(zone).dayOfWeek==today
                fun feature(f:String){add(s,f,r*exp(-age/7));add(l,f,r*exp(-age/55));if(active)add(session,f,r*exp(-age*24));if(sameDay)add(week,f,r*exp(-age/40))}
                m.artists.take(3).forEach{feature("a:$it")};m.lang?.let{feature("l:$it")};m.moods.forEach{feature("m:$it")}
                e.song.album?.id?.takeIf{it.isNotBlank()}?.let{add(albums,it,r*exp(-age/35))}
                add(fatigue,k,exp(-age/2.0));if(r>0)add(positive,k,r*exp(-age/60));played[k]=max(played[k]?:0,e.at)
            }
            val chronological=ordered.asReversed();var prev:Listen?=null;var before:Listen?=null
            for(e in chronological) {
                val p=prev;val b=before
                if(p!=null && !p.skipped && !e.skipped && e.at-p.at in 1L..2_700_000L){
                    val a=AdaptiveRanker.meta(p.song).artists.firstOrNull();val z=AdaptiveRanker.meta(e.song).artists.firstOrNull();val w=exp(-(now-e.at)/DAY/25)
                    if(a!=null && z!=null){add(graph.getOrPut(a){HashMap()},z,w);if(b!=null && !b.skipped && p.at-b.at in 1L..2_700_000L)AdaptiveRanker.meta(b.song).artists.firstOrNull()?.let{h->val key=Triple(h,a,z);tri[key]=(tri[key]?:0.0)+w}}
                }
                before=prev;prev=e
            }
            val a=s.filterValues{it>0};val b=l.filterValues{it>0};val sa=a.values.sum();val sb=b.values.sum()
            val drift=if(sa<3 || sb<3)0.0 else ((a.keys+b.keys).sumOf{abs((a[it]?:0.0)/sa-(b[it]?:0.0)/sb)}/2).coerceIn(0.0,1.0)
            return OmniContext(s,l,session,week,albums,fatigue,played,positive,tri,graph,drift)
        }
    }
}
