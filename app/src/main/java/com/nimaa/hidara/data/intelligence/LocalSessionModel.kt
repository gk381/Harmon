package com.nimaa.hidara.data.intelligence

import com.nimaa.hidara.data.model.Song
import java.time.Instant
import java.time.ZoneId
import kotlin.math.exp
import kotlin.math.max

/** Sparse, signed item-to-item graph and empirical-Bayes contextual preference.
 * Built from completed listening events only; no network, no independent jobs.
 * Repeated evidence shrinks toward zero for sparse pairs; imported timestamps excluded.
 */
internal class LocalSessionModel private constructor(
    private val edges: Map<String, Map<String, Evidence>>,
    private val overall: Map<String, Evidence>,
    private val time: Map<Pair<String, Int>, Evidence>,
    private val current: List<String>,
    private val last: Map<String, Long>,
    private val now: Long,
    private val bucket: Int,
) {
    internal data class Evidence(val good: Double = 0.0, val bad: Double = 0.0) {
        fun add(outcome: Double, weight: Double) = Evidence(good + max(0.0, outcome)*weight, bad + max(0.0, -outcome)*weight)
        fun posterior(prior: Double = 0.0, strength: Double = 3.0) = (good - bad + prior*strength)/(good + bad + strength)
    }
    fun affinity(song: Song, key: String = key(song)): Double {
        val base = overall[key]?.posterior() ?: 0.0
        val contextual = time[key to bucket]?.posterior(base, 4.0) ?: base
        val age = (now - (last[key] ?: now))/DAY
        val rediscovery = if (age in 7.0..75.0 && base > .25) .16*base else 0.0
        return (.24*base + .40*(contextual-base) + rediscovery).coerceIn(-.5,.5)
    }
    fun transition(from: String?, to: String): Double = if(from == null || from == to) 0.0 else edges[from]?.get(to)?.posterior(strength=2.5) ?: 0.0
    fun session(to: String): Double {
        var total=0.0; var weight=0.0
        current.forEachIndexed { i, from ->
            if(from != to) { val w=1.0/(i+1); total += w*transition(from,to); weight += w }
        }
        return if(weight == 0.0) 0.0 else total/weight
    }
    companion object {
        private const val DAY=86_400_000.0
        private const val GAP=45*60_000L
        val EMPTY=LocalSessionModel(emptyMap(),emptyMap(),emptyMap(),emptyList(),emptyMap(),0L,0)
        fun key(song: Song): String = AdaptiveRanker.recording(song)?.let { "r:$it" } ?: "id:${song.id}"
        private fun bucket(at:Long, zone:ZoneId):Int = Instant.ofEpochMilli(at).atZone(zone).hour/4
        fun build(listens: List<Listen>, now: Long, zone: ZoneId): LocalSessionModel {
            val ordered=listens.asSequence().filter { it.at in 0L..now && now-it.at<=120*DAY && !it.imported && it.ms>=0 }.sortedBy { it.at }.toList().takeLast(2400)
            val edges=HashMap<String,MutableMap<String,Evidence>>()
            val overall=HashMap<String,Evidence>(); val time=HashMap<Pair<String,Int>,Evidence>(); val last=HashMap<String,Long>()
            val recent=ArrayDeque<Pair<String,Long>>()
            var prevAt:Long?=null
            for(e in ordered) {
                val k=key(e.song); val dur=e.song.durationMs?.takeIf { it>0 } ?: 180_000L
                val completion=(e.ms.toDouble()/dur).coerceIn(0.0,1.0)
                val outcome=when { e.skipped -> -.35-.65*(1-completion); completion>=.65 -> .5+.5*completion; e.ms>=30_000L -> .25; else -> 0.0 }
                val decay=.72*exp(-(now-e.at)/DAY/15)+.28*exp(-(now-e.at)/DAY/70)
                overall[k]=(overall[k] ?: Evidence()).add(outcome,decay)
                val b=k to bucket(e.at,zone); time[b]=(time[b] ?: Evidence()).add(outcome,decay)
                last[k]=e.at
                if(prevAt?.let { e.at-it !in 1L..GAP } != false) recent.clear()
                // Bounded context window; only accepted predecessors, penalize rejected successors.
                for((i, p) in recent.withIndex()) {
                    if(p.first==k || e.at-p.second !in 1L..GAP || outcome==0.0) continue
                    val row=edges.getOrPut(p.first){HashMap()}
                    row[k]=(row[k] ?: Evidence()).add(outcome,decay/(i+1))
                }
                if(outcome > 0.0) {
                    recent.removeAll { it.first==k }; recent.add(0,k to e.at)
                    while(recent.size>4)recent.removeLast()
                } else if(e.skipped) recent.clear()
                prevAt=e.at
            }
            val active=recent.filter { now-it.second in 0L..GAP }.map { it.first }
            return LocalSessionModel(edges,overall,time,active,last,now,bucket(now,zone))
        }
    }
}
