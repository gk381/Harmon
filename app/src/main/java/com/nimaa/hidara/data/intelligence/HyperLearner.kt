package com.nimaa.hidara.data.intelligence

import com.nimaa.hidara.data.model.Song
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import kotlin.math.*

/** A single sparse feature representation shared by two supervised objectives and a diagonal bandit.
 * Each fit is bounded, chronological and deterministic. No native/AI SDK or network dependency. */
internal object HyperLearner {
    private const val D = 2048
    private const val DAY = 86_400_000L
    private const val EPOCH = 6 * 3_600_000L
    private fun sigmoid(v: Double) = 1.0/(1.0+exp(-v.coerceIn(-20.0,20.0)))
    private fun bucket(s:String,start:Int,n:Int)=start+Math.floorMod(s.hashCode(),n)
    private class Ftrl(val z:DoubleArray=DoubleArray(D),val n:DoubleArray=DoubleArray(D),val w:DoubleArray=DoubleArray(D)) {
        fun copy()=Ftrl(z.copyOf(),n.copyOf(),w.copyOf())
        fun predict(x:IntArray)=sigmoid(x.sumOf { w[it] })
        fun update(x:IntArray,y:Double,weight:Double,p:Double) {
            val g=(p-y)*weight
            for(i in x) {
                val nn=n[i]+g*g
                z[i]+=g-(sqrt(nn)-sqrt(n[i]))/.18*w[i]
                n[i]=nn
                val zi=z[i]
                w[i]=if(abs(zi)<=.025) 0.0 else (sign(zi)*.025-zi)/((1.0+sqrt(nn))/.18+.8)
            }
        }
    }
    private fun features(song:Song,seed:Song?,at:Long,zone:ZoneId):IntArray {
        val m=AdaptiveRanker.meta(song); val prev=seed?.let(AdaptiveRanker::meta)
        val time=Instant.ofEpochMilli(at).atZone(zone); val hour=time.hour/4
        val weekend= time.dayOfWeek.value>=6
        val out=IntArray(32); var n=0
        fun add(i:Int) { for(k in 0 until n) if(out[k]==i)return; if(n<out.size)out[n++]=i }
        add(0); add(1+hour); add(if(song.isLocalFile)7 else 8); add(9+(song.durationMs?:0L).coerceIn(0L,359999L).toInt()/60000); add(if(weekend)15 else 16)
        add(bucket(m.record?:song.id,32,512))
        m.artists.take(3).forEach { a -> add(bucket(a,544,384)); add(bucket("$hour:$a",928,256)); add(bucket("$weekend:$a",1184,128)) }
        m.lang?.let { add(bucket(it,1312,32)); add(bucket("$hour:$it",1344,64)) }
        m.moods.forEach { add(bucket(it,1408,32)) }
        song.album?.id?.takeIf { it.isNotBlank() }?.let { add(bucket(it,1440,128)) }
        prev?.let { old ->
            old.artists.firstOrNull()?.let { a -> m.artists.take(3).forEach { b -> add(bucket("$a>$b",1568,448)) } }
            if(m.lang!=null && old.lang!=null) add(if(m.lang==old.lang)2016 else 2017)
            if(m.artists.any { it in old.artists }) add(2018)
            if(m.moods.any { it in old.moods }) add(2019)
        }
        return out.copyOf(n)
    }
    internal class Model private constructor(
        private val completion:Ftrl, private val acceptance:Ftrl, private val precision:DoubleArray, private val reward:DoubleArray,
        val examples:Int,val radioExamples:Int,private val zone:ZoneId,private val epoch:Long,
        private val last:Listen?, private val loss:Double, private val baselineLoss:Double, val incrementalEvents:Int,
    ) {
        // Prequential loss compares predictions before training against a neutral baseline; not a clinical probability calibration.
        val quality:Double get()=if(examples<8 || baselineLoss<=0) .5 else (1.0-loss/baselineLoss).coerceIn(-.5,.5)+.5
        fun probability(song:Song,seed:Song?,at:Long):Double = acceptance.predict(features(song,seed,at,zone))
        fun bonus(song:Song,seed:Song?,at:Long,mode:Mode):Double {
            if(examples<8)return 0.0
            val x=features(song,seed,at,zone)
            val confidence=(examples/45.0).coerceIn(0.0,1.0)*(.55+.45*quality)
            val predicted=(.68*(acceptance.predict(x)-.5)+.32*(completion.predict(x)-.5))*1.25*confidence
            if(mode!=Mode.Radio || radioExamples<8)return predicted
            val mu=x.sumOf { reward[it]/precision[it] }/x.size
            val uncertainty=sqrt(x.sumOf { 1.0/precision[it] }/x.size)
            return (predicted+(radioExamples/40.0).coerceIn(0.0,1.0)*(.40*mu.coerceIn(-1.0,1.0)+.12*uncertainty)).coerceIn(-.8,.8)
        }
        fun save(file:File,ordered:List<Listen>) {
            if(ordered.size!=examples)return
            val temp=File(file.parentFile,file.name+".tmp")
            try {
                file.parentFile?.mkdirs()
                DataOutputStream(temp.outputStream().buffered()).use { out ->
                    out.writeInt(0x56495239);out.writeLong(epoch);out.writeUTF(zone.id);out.writeInt(examples);out.writeInt(radioExamples)
                    out.writeUTF(signature(ordered));out.writeDouble(loss);out.writeDouble(baselineLoss)
                    for(a in listOf(completion.z,completion.n,completion.w,acceptance.z,acceptance.n,acceptance.w,precision,reward))for(v in a)out.writeDouble(v)
                }
                try { Files.move(temp.toPath(),file.toPath(),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE) }
                catch(_:java.nio.file.AtomicMoveNotSupportedException){Files.move(temp.toPath(),file.toPath(),StandardCopyOption.REPLACE_EXISTING)}
            } finally { temp.delete() }
        }
        companion object {
            private fun signature(events:List<Listen>):String {
                val md=MessageDigest.getInstance("SHA-256")
                fun put(s:String){val bytes=s.toByteArray(Charsets.UTF_8);md.update(java.nio.ByteBuffer.allocate(4).putInt(bytes.size).array());md.update(bytes)}
                for(e in events){
                    val m=AdaptiveRanker.meta(e.song)
                    put(e.song.id);put(e.song.durationMs.toString());put(m.record.orEmpty());put(m.lang.orEmpty());put(m.artists.joinToString("\u0000"));put(m.moods.sorted().joinToString("\u0000"));put(e.song.album?.id.orEmpty());put(e.at.toString());put(e.ms.toString());put(e.skipped.toString());put(e.recommended.toString())
                }
                return md.digest().joinToString(""){"%02x".format(it.toInt() and 255)}
            }
            fun load(file:File,ordered:List<Listen>,now:Long,zone:ZoneId):Model? { return try {
                if(!file.isFile || file.length() !in 130000L..140000L) null else DataInputStream(file.inputStream().buffered()).use{input->
                    if(input.readInt()!=0x56495239 || input.readLong()!=now/EPOCH || input.readUTF()!=zone.id)return null
                    val count=input.readInt();val radio=input.readInt()
                    if(count!=ordered.size || radio !in 0..count || input.readUTF()!=signature(ordered))return null
                    val loss=input.readDouble();val baseline=input.readDouble()
                    fun read()=DoubleArray(D){input.readDouble().also{require(it.isFinite() && abs(it)<1e12)}}
                    val c=Ftrl(read(),read(),read());val a=Ftrl(read(),read(),read());val p=read();val r=read()
                    if(!loss.isFinite() || !baseline.isFinite() || loss<0 || baseline<0 || p.any{it<2.0} || c.n.any{it<0} || a.n.any{it<0} || input.read()!=-1)return null
                    Model(c,a,p,r,count,radio,zone,now/EPOCH,ordered.lastOrNull(),loss,baseline,0)
                }
            }catch(_:Exception){null} }
            fun ordered(events:List<Listen>,now:Long):List<Listen> = events.asSequence().filter { !it.imported && it.at<=now && now-it.at<=120*DAY && it.ms>=0 }.sortedByDescending { it.at }.take(2400).toList().asReversed()
            fun fit(events:List<Listen>,now:Long,zone:ZoneId):Model=learn(ordered(events,now),now,zone,null)
            /** Increment only when the caller verified the full old chronological prefix. Rebuild after expiry/edit/time epoch change. */
            fun refresh(old:Model?,previous:List<Listen>?,events:List<Listen>,now:Long,zone:ZoneId):Model {
                val ordered=ordered(events,now)
                if(old!=null && previous!=null && old.zone==zone && old.epoch==now/EPOCH && old.examples==previous.size && ordered.size>=previous.size && ordered.subList(0,previous.size)==previous) {
                    if(ordered.size==previous.size)return old
                    return learn(ordered.drop(previous.size),now,zone,old)
                }
                return learn(ordered,now,zone,null)
            }
            private fun learn(events:List<Listen>,now:Long,zone:ZoneId,old:Model?):Model {
                val a=old?.acceptance?.copy()?:Ftrl(); val c=old?.completion?.copy()?:Ftrl()
                val p=old?.precision?.copyOf()?:DoubleArray(D){2.0}; val r=old?.reward?.copyOf()?:DoubleArray(D)
                var prev=old?.last; var count=old?.examples?:0; var radio=old?.radioExamples?:0
                var loss=old?.loss?:0.0; var baseline=old?.baselineLoss?:0.0
                val anchor=now/EPOCH*EPOCH
                for(e in events) {
                    val seed=prev?.takeIf { e.at-it.at in 1L..2_700_000L }?.song
                    val x=features(e.song,seed,e.at,zone)
                    val age=((anchor-e.at).toDouble()/DAY).coerceAtLeast(0.0)
                    val w=.65*exp(-age/18)+.35*exp(-age/70)
                    val completed=(e.ms.toDouble()/(e.song.durationMs?.takeIf { it>0 }?:180000L)).coerceIn(0.0,1.0)
                    val y=if(e.skipped) .05+.55*completed else .45+.55*completed
                    val pa=a.predict(x); val pc=c.predict(x)
                    loss+=w*(pa-y).pow(2); baseline+=w*(.5-y).pow(2)
                    a.update(x,y,w,pa); c.update(x,completed,w,pc)
                    if(e.recommended) { for(i in x){p[i]+=w;r[i]+=w*(2*y-1)};radio++ }
                    count++;prev=e
                }
                return Model(c,a,p,r,count,radio,zone,now/EPOCH,prev,loss,baseline,if(old==null)0 else events.size)
            }
        }
    }
}
