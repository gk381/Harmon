package com.nimaa.hidara.data.intelligence

import com.nimaa.hidara.data.model.Song

/** Weighted reciprocal-rank fusion, without another network call. One recording contributes once per source. */
internal object CandidateFusion {
    fun fuse(sources:List<List<Song>>, weights:List<Double> = List(sources.size){1.0}, limit:Int=300):List<Song> {
        if(limit<=0)return emptyList()
        data class Entry(val song:Song,var score:Double)
        val entries=LinkedHashMap<String,Entry>()
        for((i,source) in sources.withIndex()) {
            val weight=weights.getOrElse(i){1.0}.coerceIn(0.0,4.0);if(weight==0.0)continue
            val seen=HashSet<String>()
            for((rank,song) in source.take(300).withIndex()) {
                val key=AdaptiveRanker.recording(song)?:"id:${song.id}"
                if(!seen.add(key))continue
                val points=weight/(24.0+rank)
                val old=entries[key]
                if(old==null)entries[key]=Entry(song,points) else old.score+=points
            }
        }
        return entries.values.sortedByDescending{it.score}.take(limit).map{it.song}
    }
}
