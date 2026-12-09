package com.nimaa.hidara.data.intelligence

import com.nimaa.hidara.data.model.Song
import java.text.Normalizer
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.math.*

/** Bounded on-device implicit-feedback ranker. Metadata proxies, not audio analysis. */
internal data class Listen(val song: Song, val at: Long, val ms: Long, val skipped: Boolean, val imported: Boolean = false, val recommended: Boolean = false)
internal enum class Mode { Radio, Home, Daily, Mood, Custom, Offline }
internal object AdaptiveRanker {
    private const val DAY = 86_400_000.0
    private val space = Regex("[^\\p{L}\\p{M}\\p{N}]+")
    private val topic = Regex("\\s*[-–]\\s*topic$", RegexOption.IGNORE_CASE)
    private val suffix = Regex("\\s*[\\[(](?:official (?:music )?video|official audio|lyrics?|lyric video|audio|music video|hd|4k)[\\])]\\s*$", RegexOption.IGNORE_CASE)
    private val moodWords = mapOf(
        "calm" to listOf("calm", "chill", "sleep", "relax", "lofi", "acoustic", "soft", "සන්සුන්"),
        "energy" to listOf("dance", "party", "workout", "remix", "upbeat", "energetic", "baila", "බයිලා"),
        "romance" to listOf("love", "romantic", "romance", "adare", "aadare", "ආදර", "ආදරේ"),
        "focus" to listOf("study", "focus", "instrumental", "piano", "ambient"),
        "sad" to listOf("sad", "heartbreak", "දුක", "දුක්"))
    private val sinhalaArtists = setOf("sanuka wickramasinghe", "sanuka", "dinesh gamage", "charitha attalage", "bathiya and santhush", "bathiya santhush", "yohani", "kasun kalhara", "amaradeva", "w d amaradeva", "sunil edirisinghe", "victor rathnayake", "nanda malini", "tm jayarathna", "t m jayarathna", "centigradz", "umaria sinhawansa", "ravi jay", "supun perera", "nadeemal perera", "ridma weerawardena", "sashika nisansala", "chamika sirimanna", "milinda sandaruwan")
    fun norm(text: String): String = space.replace(Normalizer.normalize(text, Normalizer.Form.NFKC).lowercase(Locale.ROOT), " ").trim()
    private fun rawArtists(song: Song): Set<String> = song.artists.map { norm(topic.replace(it.name, "")) }.filter { it.isNotBlank() && it != "unknown" && it != "various artists" }.toSet()
    private fun rawRecording(song: Song, artistNames: Set<String>): String? {
        val title = norm(suffix.replace(song.title, ""))
        val artist = artistNames.firstOrNull() ?: return null
        return if (title.isBlank()) null else "$artist|$title"
    }
    private fun rawLanguage(song: Song, artistNames: Set<String>): String? {
        val text = song.title + " " + song.artistLine + " " + song.album?.title.orEmpty()
        if (text.any { it in '\u0D80'..'\u0DFF' }) return "si"
        if (text.any { it in '\u0B80'..'\u0BFF' }) return "ta"
        if (text.any { it in '\u0900'..'\u097F' }) return "hi-script"
        if (text.any { it in '\uAC00'..'\uD7AF' }) return "ko"
        if (text.any { it in '\u3040'..'\u30FF' }) return "ja"
        val words = norm(text).split(' ')
        return when {
            words.any { it == "sinhala" || it == "sinhalese" } || artistNames.any { it in sinhalaArtists } -> "si"
            "tamil" in words -> "ta"
            "hindi" in words -> "hi-script"
            "english" in words -> "en"
            "korean" in words || "kpop" in words -> "ko"
            artistNames.any { it in setOf("taylor swift", "ed sheeran", "adele", "billie eilish", "bruno mars", "ariana grande", "the weeknd", "justin bieber", "coldplay", "dua lipa", "olivia rodrigo", "sabrina carpenter", "imagine dragons", "maroon 5") } -> "en"
            "bollywood" in words -> "hi-script"
            else -> null // Latin text alone does not mean English.
        }
    }
    private fun rawMoods(song: Song): Set<String> {
        val tokens = norm(song.title + " " + song.album?.title.orEmpty()).split(' ').toSet()
        return moodWords.filterValues { words -> words.any { it in tokens } }.keys
    }
    internal data class Meta(val artists:Set<String>,val record:String?,val lang:String?,val moods:Set<String>)
    // Per-worker bounded LRU: no shared lock and no repeated Unicode normalization across training and ranking.
    private val metadata=object:ThreadLocal<LinkedHashMap<Song,Meta>>() {
        override fun initialValue()=object:LinkedHashMap<Song,Meta>(256,.75f,true) {
            override fun removeEldestEntry(eldest:MutableMap.MutableEntry<Song,Meta>?)=size>768
        }
    }
    internal fun meta(song:Song):Meta=metadata.get()!!.getOrPut(song) {
        val a=rawArtists(song).sorted().toSet()
        Meta(a,rawRecording(song,a),rawLanguage(song,a),rawMoods(song))
    }
    fun artists(song:Song)=meta(song).artists
    fun recording(song:Song)=meta(song).record
    internal fun language(song:Song)=meta(song).lang
    internal fun moods(song:Song)=meta(song).moods
    private fun hour(at: Long, zone: ZoneId) = Instant.ofEpochMilli(at).atZone(zone).hour
    private fun hourFit(a: Int, b: Int): Double { val d = abs(a-b); return exp(-min(d,24-d)/3.0) }
    private fun squash(v: Double) = tanh(v/3.0)
    // Smoothed feedback: a handful of events should not create extreme confidence.
    internal data class Feedback(val positive: Double = 0.0, val negative: Double = 0.0) {
        val total: Double get() = positive + negative
        val preference: Double get() = (positive - negative) / (total + 2.0)
        val rejection: Double get() = negative / (total + 2.0)
        fun add(reward: Double, weight: Double) = Feedback(
            positive + reward.coerceAtLeast(0.0)*weight,
            negative + (-reward).coerceAtLeast(0.0)*weight)
    }
    internal data class Profile(
        val now: Long, val zone: ZoneId, val tracks: Map<String, Double>, val artist: Map<String, Double>,
        val language: Map<String, Double>, val mood: Map<String, Double>, val time: Map<String, Double>,
        val recent: Map<String, Long>, val skips: Map<String, Double>, val liked: Set<String>, val seen: Set<String>,
        val transitions: Map<Pair<String,String>, Double>, val confidence: Double, val favouriteSongs: List<Song>, val recentRecordings: Map<String, Long>,
        val feedback: Map<String, Feedback>, val discoveryRate: Double,
        val learner: HyperLearner.Model? = null,
        val context: OmniContext = OmniContext.EMPTY,
        val sessionModel: LocalSessionModel = LocalSessionModel.EMPTY,
        val likedPriority: LikedPriority = LikedPriority.EMPTY,
        val removed: Set<String> = emptySet(),
        val skippedRadio: Set<String> = emptySet(),
        val extraArtists: Set<String> = emptySet(),
        val completed: Set<String> = emptySet(),
    ) {
        fun affinity(song: Song) = (tracks[song.id] ?: 0.0) + artists(song).maxOfOrNull { artist[it] ?: 0.0 }.orZero() * .65 + if (song.id in liked) 2.0 else 0.0
        private fun Double?.orZero() = this ?: 0.0
    }
    private fun feedbackKey(song: Song) = recording(song)?.let { "record:$it" } ?: "id:${song.id}"
    fun profile(listens: List<Listen>, liked: List<Song>, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault(), learnerOverride: HyperLearner.Model? = null): Profile {
        val track = mutableMapOf<String, Double>(); val artistScores = mutableMapOf<String, Double>(); val langs = mutableMapOf<String, Double>(); val moodScores = mutableMapOf<String, Double>(); val times = mutableMapOf<String, Double>(); val skips = mutableMapOf<String, Double>(); val recent = mutableMapOf<String, Long>(); val recordings = mutableMapOf<String, Long>()
        val known = linkedMapOf<String, Song>(); val seen = mutableSetOf<String>(); val localHour = hour(now, zone)
        fun add(map: MutableMap<String,Double>, key: String, value: Double) { map[key] = (map[key] ?: 0.0) + value }
        var evidence = 0.0
        val feedback = mutableMapOf<String, Feedback>()
        val latest = listens.filter { it.at <= now && now-it.at <= 120*DAY }.sortedByDescending { it.at }.take(2400)
        // First observed phone play within this bounded window is only a proxy for discovery.
        val firstPlays = mutableSetOf<String>()
        var discoveries = 0.0; var accepted = 0.0
        for(e in latest.asReversed()) {
            val key = feedbackKey(e.song)
            if (!firstPlays.add(key) || e.imported) continue
            val w = exp(-((now-e.at)/DAY)/35.0)
            discoveries += w
            if (!e.skipped && e.ms >= min(30_000L, (e.song.durationMs?.takeIf { it>0 } ?: 180_000L)/2)) accepted += w
        }
        val discoveryRate = ((accepted+2.0)/(discoveries+5.0)*.40+.08).coerceIn(.12,.45)
        for (e in latest) {
            val age = ((now-e.at)/DAY).coerceAtLeast(0.0); if (age > 120) continue
            val s=e.song; val id=s.id; known.putIfAbsent(id,s); seen += id
            recent[id] = max(recent[id] ?: 0L,e.at); recording(s)?.let { recordings[it] = max(recordings[it] ?: 0L,e.at) }
            val decay = .60*exp(-age/12) + .40*exp(-age/65)
            val completion = (e.ms.toDouble()/(s.durationMs?.takeIf { it > 0 } ?: 180_000L)).coerceIn(0.0,1.0)
            val reward = if(e.skipped) -(.6 + 1.2*(1-completion)) else if(e.imported) .55 else .30 + 1.55*completion
            val key = feedbackKey(s)
            val outcome = if(e.skipped) -(.5 + .5*(1-completion)) else if(e.imported) .35 else .25+.75*completion
            feedback[key] = (feedback[key] ?: Feedback()).add(outcome, decay)
            val w = reward*decay
            evidence += decay * if(e.imported) .4 else 1.0
            add(track,id,w); if(e.skipped) add(skips,id,decay)
            for(a in artists(s)) { add(artistScores,a,w*.48); if(!e.imported) add(times,a,w*.45*hourFit(localHour,hour(e.at,zone))) }
            language(s)?.let { add(langs,it,w*.35) }; for(m in moods(s)) add(moodScores,m,w*.40)
        }
        for(s in liked.take(1000)) {
            known.putIfAbsent(s.id,s); seen += s.id; add(track,s.id,1.8)
            for(a in artists(s)) add(artistScores,a,.8); language(s)?.let { add(langs,it,.5) }; for(m in moods(s)) add(moodScores,m,.5)
            val key = feedbackKey(s)
            feedback[key] = (feedback[key] ?: Feedback()).add(1.0, 1.5)
            evidence += .8
        }
        // Learn artist-to-artist transitions from actual phone listening sessions only.
        val transitions = mutableMapOf<Pair<String,String>, Double>()
        val ordered = latest.filter { !it.imported }.asReversed()
        for ((a,b) in ordered.zipWithNext()) {
            val gap=b.at-a.at
            if(a.skipped || b.skipped || gap !in 1L..2_700_000L || a.song.id==b.song.id) continue
            val age=((now-b.at)/DAY).coerceAtLeast(0.0)
            if(age>120) continue
            for(x in artists(a.song)) for(y in artists(b.song)) {
                val key=x to y
                transitions[key]=(transitions[key] ?: 0.0)+exp(-age/25)
            }
        }
        val likedIds=liked.map { it.id }.toSet()
        val favourites=known.values.filter { (track[it.id] ?: 0.0)>0 }.sortedByDescending { (track[it.id] ?: 0.0) + if(it.id in likedIds) 2.0 else 0.0 }.take(200)
        return Profile(now,zone,track,artistScores,langs,moodScores,times,recent,skips,likedIds,seen,transitions,(evidence/12).coerceIn(0.0,1.0),favourites,recordings,feedback,discoveryRate,learnerOverride ?: HyperLearner.Model.fit(latest,now,zone), OmniContext.build(latest,now,zone), LocalSessionModel.build(latest,now,zone), LikedPriority.build(liked))
    }
    private data class Candidate(val song: Song,val base: Double,val artists: Set<String>,val record: String?,val novel: Boolean,val lang: String?,val moods: Set<String>,val rejection: Double,val key: String,val likedTier: Int)
    /** Unheard tracks with an actual taste signal, separate from the liked-radio shelf. */
    fun discover(profile: Profile, candidates: List<Song>, excluded: List<Song>, strict: Boolean): List<Song> {
        val blockedIds = excluded.mapTo(HashSet()) { it.id }
        val blockedRecordings = excluded.mapNotNullTo(HashSet(), ::recording)
        val pool = candidates.asSequence().filter { song ->
            val key = recording(song)
            !song.isLocalFile && com.nimaa.hidara.data.model.MusicOnly.allows(song, strict) &&
                song.id !in blockedIds && song.id !in profile.removed && song.id !in profile.seen && song.id !in profile.liked &&
                key !in blockedRecordings && key !in profile.recentRecordings &&
                (profile.likedPriority.tier(song, Mode.Home, 0.0, Double.MAX_VALUE, false, false) > 0 ||
                    artists(song).any { (profile.artist[it] ?: 0.0) > 0.0 })
        }.distinctBy { it.id }.take(300).toList()
        return rank(profile, pool, Mode.Home, limit = 16)
    }

    fun rank(profile: Profile, candidates: List<Song>, mode: Mode, seed: Song? = null, queued: List<Song> = emptyList(), previous: Set<String> = emptySet(), limit: Int = 30, familiar: List<Song> = emptyList(), candidateBudget: Int = 300, likedRelated: Set<String> = emptySet(), sessionRadio: Set<String>? = null): List<Song> {
        if(limit <= 0) return emptyList()
        val blocked=queued.map { it.id }.toHashSet(); seed?.let { blocked += it.id }
        val records=queued.mapNotNull(::recording).toHashSet(); seed?.let { recording(it)?.let(records::add) }
        val seedArtists=seed?.let(::artists).orEmpty(); val seedLang=seed?.let(::language); val seedMood=seed?.let(::moods).orEmpty()
        val personal = when(mode) { Mode.Custom -> .12; Mode.Mood -> .45; else -> 1.0 } * profile.confidence
        val budget = candidateBudget.coerceIn(60,300)
        val personalized = mode == Mode.Home || mode == Mode.Radio
        fun recentlyPlayed(song: Song): Boolean {
            val byId = profile.recent[song.id]
            val byRecording = recording(song)?.let(profile.recentRecordings::get)
            val lastPlay = maxOf(byId ?: Long.MIN_VALUE, byRecording ?: Long.MIN_VALUE)
            return lastPlay != Long.MIN_VALUE && profile.now - lastPlay in 0L until 86_400_000L
        }
        fun eligible(s: Song): Boolean = s.id !in blocked && s.id !in profile.removed &&
            (mode == Mode.Offline || !s.isLocalFile) &&
            (mode != Mode.Radio || (!recentlyPlayed(s) && s.id !in profile.skippedRadio &&
                (sessionRadio == null || SessionRecommendationPolicy.eligible(s, seed, sessionRadio) ||
                    (s.id in likedRelated && seed != null && SessionRecommendationPolicy.compatibleQueued(s, seed)))))
        val provider = if(mode==Mode.Offline) {
            val playable = candidates.filter(::eligible).distinctBy { it.id }
            val preferred=playable.asSequence().filter { it.id in profile.seen }.map { it to profile.affinity(it) }.sortedByDescending { it.second }.take(budget/2).map { it.first }.toList()
            // Cover the whole library, not merely the first MediaStore page.
            val sample = if(playable.size <= budget) playable else {
                val offset = ((profile.now / DAY.toLong()) % playable.size).toInt().coerceAtLeast(0)
                (0 until budget).map { i -> playable[((offset.toLong()+i.toLong()*playable.size/budget)%playable.size).toInt()] }
            }
            (preferred+sample).distinctBy { it.id }.take(budget+budget/2)
        } else candidates.asSequence().filter(::eligible).distinctBy { it.id }.take(budget).toList(); val knownIds=familiar.map { it.id }.toSet()
        val input=(provider+familiar.take(30)).distinctBy { it.id }.filter(::eligible)
        val ranks=provider.mapIndexed { i,s -> s.id to i }.toMap()
        val pool=input.map { s ->
            val a=artists(s); val l=language(s); val m=moods(s); val rec=recording(s)
            val upstream=ranks[s.id]?.let { 1.0/(1.0+it/14.0) } ?: .25
            val direct=squash(profile.tracks[s.id] ?: 0.0); val artist=a.maxOfOrNull { squash(profile.artist[it] ?: 0.0) } ?: 0.0
            val context=a.maxOfOrNull { squash(profile.time[it] ?: 0.0) } ?: 0.0
            val lang=l?.let { squash(profile.language[it] ?: 0.0) } ?: 0.0
            val mood=m.maxOfOrNull { squash(profile.mood[it] ?: 0.0) } ?: 0.0
            val age=(profile.now-max(profile.recent[s.id] ?: 0L,rec?.let { profile.recentRecordings[it] } ?: 0L))/DAY
            val repeat=if(age<0.08) .9 else if(age<1) .35 else if(age<3) .15 else 0.0
            val feedback = profile.feedback[feedbackKey(s)] ?: Feedback()
            val skipPenalty = max(min(1.6,(profile.skips[s.id] ?: 0.0)*.55)*.55, feedback.rejection*2.4)
            val learnedTransition=seedArtists.maxOfOrNull { x -> a.maxOfOrNull { y -> squash(profile.transitions[x to y] ?: 0.0) } ?: 0.0 } ?: 0.0
            val continuity= learnedTransition*.50 + (if(a.any { it in seedArtists }) .24 else 0.0) + (if(l!=null && l==seedLang) .36 else if(l!=null && seedLang!=null) -.25 else 0.0) + (if(m.any { it in seedMood }) .16 else 0.0)
            val contextScore = profile.context.score(s, rec, a, l, m, profile.now, mode)
            val score=upstream*1.15 + personal*(direct*.55+feedback.preference*.65+artist*.65+context*.30+lang*.42+mood*.24+if(s.id in profile.liked) .35 else 0.0) + continuity*.45 + contextScore*personal - repeat*(if(mode==Mode.Custom) .25 else 1.0) - skipPenalty*(if(mode==Mode.Custom) .35 else 1.0) - if(s.id in previous) 1.1 else 0.0
            val ml = if(mode==Mode.Custom) 0.0 else (profile.learner?.bonus(s,seed,profile.now,mode) ?: 0.0) * (if(mode==Mode.Mood) .35 else 1.0)
            val key = LocalSessionModel.key(s)
            val local = if(mode==Mode.Custom) 0.0 else personal*(profile.sessionModel.affinity(s,key) +
                (if(mode==Mode.Radio || mode==Mode.Offline) .45 else .12)*profile.sessionModel.session(key))
            val likedBonus = profile.likedPriority.bonus(s,mode,feedback.rejection,age)
            Candidate(s,score+ml+local+likedBonus + (if (mode in setOf(Mode.Radio, Mode.Home) && a.any { it in profile.extraArtists }) 1.4 else 0.0) + (if (mode in setOf(Mode.Radio, Mode.Home) && s.id in profile.completed) .7 else 0.0),a,rec,s.id !in profile.seen && (rec==null || rec !in profile.recentRecordings) && feedback.total==0.0,l,m,feedback.rejection,key,profile.likedPriority.tier(s,mode,feedback.rejection,age,s.id in likedRelated,s.id in previous))
        }.toMutableList()
        val out=mutableListOf<Song>(); val counts=mutableMapOf<String,Int>()
        for (s in queued.takeLast(4)) for(a in artists(s)) counts[a]=(counts[a] ?: 0)+1
        var lastSong = queued.lastOrNull() ?: seed
        var lastKey = lastSong?.let { LocalSessionModel.key(it) }
        var beforeLast = queued.dropLast(1).lastOrNull()?.let(::artists).orEmpty()
        var lastArtists = lastSong?.let(::artists).orEmpty()
        var lastLang = lastSong?.let(::language)
        var lastMoods = lastSong?.let(::moods).orEmpty()
        var novelCount = 0
        var nonLikedCount = 0
        val targetNovel = if(mode==Mode.Custom || profile.confidence<.25) 0.0 else profile.discoveryRate
        while(out.size<limit.coerceAtMost(60) && pool.isNotEmpty()) {
            pool.removeAll { it.record!=null && it.record in records }; if(pool.isEmpty()) break
            val wantDiscovery = mode == Mode.Radio && nonLikedCount < (out.size + 1) * 2 / 3
            val wantNovel = targetNovel>0 && novelCount < floor((out.size+1)*targetNovel).toInt()
            val wantFamiliar = mode==Mode.Daily && out.size%5==0 && pool.any { it.song.id in knownIds }
            // Strong rejection takes precedence over artist diversity, except for explicit Custom intent.
            var best:Candidate?=null; var bestScore=Double.NEGATIVE_INFINITY; var bestTier=-1
            fun score(c: Candidate): Double {
                val transition = if(mode==Mode.Radio || mode==Mode.Offline) lastArtists.maxOfOrNull { x ->
                    c.artists.maxOfOrNull { y -> squash(profile.transitions[x to y] ?: 0.0) } ?: 0.0
                } ?: 0.0 else 0.0
                val continuity = if(mode==Mode.Radio || mode==Mode.Offline) transition*.65 +
                    (if(lastLang!=null && c.lang==lastLang) .20 else if(lastLang!=null && c.lang!=null) -.15 else 0.0) +
                    (if(c.moods.any { it in lastMoods }) .18 else 0.0) else 0.0
                val sequenceFit = if(mode==Mode.Radio || mode==Mode.Offline) profile.context.sequence(beforeLast,lastArtists,c.artists) else 0.0
                val albumFit = if((mode==Mode.Radio || mode==Mode.Offline) && lastSong?.album?.id?.isNotBlank()==true && c.song.album?.id==lastSong?.album?.id) .10 else 0.0
                val itemFit = if(mode==Mode.Radio || mode==Mode.Offline) .85*profile.sessionModel.transition(lastKey,c.key) else 0.0
                return c.base + continuity + sequenceFit + albumFit + itemFit - (c.artists.maxOfOrNull { (counts[it] ?: 0)*.27 } ?: 0.0) -
                    (if(c.artists.any { it in lastArtists }) .55 else 0.0) +
                    (if(wantNovel && c.novel) .45 else 0.0) + (if(wantFamiliar && c.song.id in knownIds) 2.2 else 0.0)
            }
            // Compare eligible choices by freshness and artist rotation before taste score.
            // A scarce catalogue may still return the best available artist.
            for(c in pool) {
                val accepted=mode==Mode.Custom || c.rejection<.55
                if(mode==Mode.Radio && !accepted && out.isNotEmpty())continue
                val diverse=c.artists.none { (counts[it]?:0)>=3 }
                // Explicit liked-artist/related tiers outrank diversity, but rejection still wins.
                // With no explicit preference, the original diversity ordering is unchanged.
                val sessionBonus = if (mode == Mode.Radio && sessionRadio != null && c.song.id in sessionRadio) 2 else 0
                val artistTier = if (mode in setOf(Mode.Radio, Mode.Home) && c.artists.any { it in profile.extraArtists }) 1 else 0
                val tier = if (personalized) {
                    val fresh = mode == Mode.Radio || !recentlyPlayed(c.song)
                    val rotated = c.artists.isNotEmpty() && c.artists.none { it in lastArtists }
                    val relevant = c.likedTier > 0 || sessionBonus > 0 || c.song.id in likedRelated ||
                        c.artists.any { (profile.artist[it] ?: 0.0) > 0.0 } ||
                        (seedLang != null && c.lang == seedLang) || c.moods.any { it in lastMoods }
                    // The first suggestion should respect an explicit like-derived match
                    // over unrelated listening history. Later picks retain artist rotation.
                    // Rejection and freshness still outrank every explicit-like tier.
                    val explicit = if (out.isEmpty()) c.likedTier * 16 else 0
                    val discovery = if (wantDiscovery && c.song.id !in profile.liked) 16 else 0
                    (if (accepted) 256 else 0) + (if (fresh) 128 else 0) + explicit + discovery +
                        (if (relevant || lastArtists.isEmpty()) 4 else 0) +
                        (if (rotated) 8 else 0) + (if (diverse) 1 else 0)
                } else (if (accepted) 32 else 0) + c.likedTier * 2 + if (diverse) 1 else 0
                if(tier<bestTier)continue
                val value = score(c) + if (personalized) {
                    val learned = profile.sessionModel.transition(lastKey, c.key)
                    2.0 * learned + .35 * c.likedTier + .25 * sessionBonus + .25 * artistTier
                } else 0.0
                if(tier>bestTier || value>bestScore){best=c;bestTier=tier;bestScore=value}
            }
            val pick=best ?: break
            pool.remove(pick); out += pick.song; pick.record?.let(records::add)
            if(pick.novel) novelCount++
            if(pick.song.id !in profile.liked) nonLikedCount++
            for(a in pick.artists) counts[a]=(counts[a] ?: 0)+1
            beforeLast=lastArtists; lastSong=pick.song; lastKey=pick.key; lastArtists=pick.artists; lastLang=pick.lang; lastMoods=pick.moods
        }
        return out
    }
}
