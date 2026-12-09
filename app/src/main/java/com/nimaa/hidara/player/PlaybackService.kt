package com.nimaa.hidara.player

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.os.Build
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import android.os.Bundle
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.nimaa.hidara.MainActivity
import com.nimaa.hidara.R
import com.nimaa.hidara.data.Prefs
import com.nimaa.hidara.data.model.Song
import com.nimaa.hidara.data.model.MusicOnly
import kotlinx.coroutines.flow.first
import com.nimaa.hidara.data.stream.BotCheckException
import com.nimaa.hidara.data.stream.StreamUnavailableException
import com.nimaa.hidara.graph
import androidx.media3.exoplayer.source.ShuffleOrder
import com.nimaa.hidara.data.Transition
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Plays music in the background: one ExoPlayer, one media session (which gives
 * the notification, the lock screen, headphone buttons and Bluetooth for
 * free), and the things hidara adds on top: fades between
 * songs, autoplay, the sleep timer, beat haptics, history and YouTube Music
 * reporting.
 */
@UnstableApi
class PlaybackService : MediaSessionService() {
    companion object {
        private const val SLEEP_FADE_MS = 60_000L
        private val MUSIC: AudioAttributes =
            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build()
        private val LIKE = SessionCommand("com.gaganatha.harmon.LIKE", Bundle.EMPTY)
        private val SHUFFLE = SessionCommand("com.gaganatha.harmon.SHUFFLE", Bundle.EMPTY)

        /** Whether music is playing right now; an update never installs over it. */
        @Volatile
        var playing = false

        /** The running player, for the home-screen widget's buttons. */
        val live: PlaybackService? get() = current?.get()
        private var current: java.lang.ref.WeakReference<PlaybackService>? = null
            private set
    }

    private val graph by lazy { application.graph }
    private val scope = MainScope()
    /**
     * One player with its own effects chain and beat tap. Usually there's one; during a
     * crossfade the song on its way out keeps playing on the old one (the tail) while the
     * session moves to a new one, and once the tail is done it waits as the spare.
     */
    private class Lane(val player: ExoPlayer, val fx: FxProcessor, val tap: BeatTap, val hiRes: Boolean)

    private lateinit var lane: Lane
    private val player: ExoPlayer get() = lane.player
    private var tail: Lane? = null
    private var spare: Lane? = null
    private lateinit var session: MediaSession
    private val preloader by lazy { Preloader(this, scope, { player }, graph.streams, graph.dataSources) }
    private var fxSettings = FxSettings.FLAT
    private var effects: AudioEffects? = null

    /** Every lane plays under one audio session, so the system effects follow the music across a crossfade. */
    private val audioSession by lazy {
        getSystemService(android.media.AudioManager::class.java)?.generateAudioSessionId() ?: C.AUDIO_SESSION_ID_UNSET
    }

    /** The crossfade under way: its length, when it began, and what was left of the old song then. */
    private var mixMs = 0L
    private var mixStartedAt = 0L
    private var tailLeftAtStart = 0L
    private var tailLevel = 1f
    /** The song playing now came in by a crossfade, so it rises on the equal-power curve. */
    private var mixedIn = false
    /** The song a crossfade is moving to, to tell its own transition from someone choosing a song. */
    private var mixingTo: String? = null

    /** The song being listened to and how much of it has been heard. */
    private var listening: Song? = null
    private var heardMs = 0L
    private var retriedFor: String? = null
    private var autoplayJob: Job? = null
    private val radioSession = com.nimaa.hidara.data.intelligence.RadioSession()
    private var listeningWasAuto = false
    private var lastAutoplayAttemptAt = 0L
    private var lastAutoplaySeed: String? = null

    private var fadeGain = 1f
    /** The sleep timer's wind-down over its last minute. */
    private var sleepGain = 1f


    private val prefs: Prefs get() = graph.settings.prefs.value
    private fun pure(p: Prefs) = p.fidelityMode == com.nimaa.hidara.data.FidelityMode.Pure
    private fun floatPath(p: Prefs) = when (p.fidelityMode) {
        com.nimaa.hidara.data.FidelityMode.Pure, com.nimaa.hidara.data.FidelityMode.HiFi -> true
        com.nimaa.hidara.data.FidelityMode.Spatial -> false
        else -> p.hiResOutput && !p.fxOn && !p.skipSilence
    }

    /**
     * The player. [hiRes] turns on float output: decoders hand over full-resolution samples and
     * 24-bit files reach the speaker (or a USB DAC) intact; Media3 then skips its own speed,
     * pitch and silence stages, which only run on 16-bit audio.
     */
    private fun buildLane(hiRes: Boolean): Lane {
        val fx = FxProcessor().also { it.settings = fxSettings }
        val tap = BeatTap()
        val renderers = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink =
                BeatAudioSink(DefaultAudioSink.Builder(context)
                    .setAudioProcessors(arrayOf(HiResInput(), fx))
                    .setEnableFloatOutput(hiRes)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .build(), tap)
        }
        // Audio is small: keep more of it ahead (up to 90 s), so a link that stalls or drops for a while is ridden out
        val loadControl = androidx.media3.exoplayer.DefaultLoadControl.Builder()
            .setBufferDurationsMs(30_000, 90_000, 1_500, 4_000)
            .build()
        val player = ExoPlayer.Builder(this, renderers)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(DefaultMediaSourceFactory(graph.dataSources))
            .setAudioAttributes(MUSIC, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
            .also { p ->
                if (audioSession != C.AUDIO_SESSION_ID_UNSET) p.setAudioSessionId(audioSession)
                // Audio only: a fallback stream can be a music video file, and its picture is never shown
                p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)
                    .build()
            }
        return Lane(player, fx, tap, hiRes)
    }

    /** Make [next] the lane the session, the listeners and every control work on. */
    private fun adopt(next: Lane) {
        if (::lane.isInitialized) {
            lane.player.removeListener(listener)
            lane.player.removeAnalyticsListener(formats)
        }
        inputFormat = null
        outputRate = null
        outputEncoding = null
        decoderName = null
        PlayerHub.signalPath.value = "Waiting for audio format"
        lane = next
        next.player.addListener(listener)
        next.player.addAnalyticsListener(formats)
    }

    /** Hi-res output switched in Settings: a new player picks up the queue where the old one was. */
    private fun rebuildPlayer(hiRes: Boolean) {
        endTail()
        spare?.player?.release()
        spare = null
        val old = player
        val items = (0 until old.mediaItemCount).map(old::getMediaItemAt)
        val index = old.currentMediaItemIndex
        val position = old.currentPosition
        val playWhenReady = old.playWhenReady
        val repeat = old.repeatMode
        val shuffle = old.shuffleModeEnabled
        adopt(buildLane(hiRes))
        old.release()
        session.player = player
        player.repeatMode = repeat
        player.shuffleModeEnabled = shuffle
        player.pauseAtEndOfMediaItems = PlayerHub.sleepAtSongEnd.value
        applyEffects(prefs)
        applyVolume()
        if (items.isNotEmpty()) {
            player.setMediaItems(items, index.coerceIn(0, items.size - 1), position)
            player.prepare()
            player.playWhenReady = playWhenReady
        }
        refreshButtons()
    }

    override fun onCreate() {
        super.onCreate()
        adopt(buildLane(floatPath(prefs)))
        if (audioSession != C.AUDIO_SESSION_ID_UNSET) effects = AudioEffects(this, audioSession).also { it.apply(prefs) }
        // Headphones in or out, Bluetooth on or off: the system effects start again on the new route
        getSystemService(android.media.AudioManager::class.java)?.registerAudioDeviceCallback(routes, null)
        current = java.lang.ref.WeakReference(this)

        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).putExtra(MainActivity.OPEN_PLAYER, true),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaSession.Builder(this, player)
            .setCallback(callback)
            .setSessionActivity(open)
            .build()
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this).build().apply { setSmallIcon(R.drawable.ic_stat_hidara) },
        )

        scope.launch { restoreQueue() }
        scope.launch { graph.library.likedIds.collectLatest { liked = it; refreshButtons() } }
        scope.launch { graph.settings.prefs.collectLatest(::applyEffects) }
        scope.launch {
            graph.settings.prefs.map { it.musicOnly }.distinctUntilChanged().collect { enabled ->
                autoplayJob?.cancel()
                if (enabled) {
                    // Keep the currently playing item uninterrupted; remove disallowed past and future entries.
                    for (i in player.mediaItemCount - 1 downTo 0) {
                        if (i != player.currentMediaItemIndex && !MusicOnly.allows(MediaItems.toSong(player.getMediaItemAt(i)), true)) player.removeMediaItem(i)
                    }
                }
                lastAutoplaySeed = null
                topUpAutoplay()
            }
        }
        scope.launch {
            graph.settings.prefs.map { floatPath(it) }.distinctUntilChanged().collect { if (lane.hiRes != it) rebuildPlayer(it) }
        }
        scope.launch { PlayerHub.sleepAtSongEnd.collectLatest { player.pauseAtEndOfMediaItems = it } }
        // hidara gone from the screen while paused: the notification can be swiped away at once
        scope.launch { com.nimaa.hidara.HidaraApp.visible.drop(1).collect { if (!it) triggerNotificationUpdate() } }
        scope.launch { tick() }
        scope.launch { fadeLoop() }
        scope.launch { beats() }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!player.playWhenReady || player.mediaItemCount == 0) pauseAllPlayersAndStopSelf()
    }

    /**
     * Media3 keeps a paused song's notification pinned for ten minutes, so it can't be swiped away.
     * That holds only while hidara is on screen; with the app closed a paused player lets go at once,
     * and the notification (and the player in the quick settings) can be swiped off.
     */
    override fun onUpdateNotificationAsync(session: MediaSession, startInForegroundRequired: Boolean): ListenableFuture<Void> =
        super.onUpdateNotificationAsync(session, startInForegroundRequired && (player.playWhenReady || com.nimaa.hidara.HidaraApp.visible.value))

    override fun onDestroy() {
        usbFidelity.clear()
        PlayerHub.signalPath.value = "No active playback"
        current = null
        playing = false
        finishListen()
        saveQueue()
        preloader.stop()
        PlayerWidget.update(this, player.currentMediaItem?.let(MediaItems::toSong), false)
        session.release()
        player.release()
        tail?.player?.release()
        spare?.player?.release()
        getSystemService(android.media.AudioManager::class.java)?.unregisterAudioDeviceCallback(routes)
        effects?.release()
        scope.cancel()
        super.onDestroy()
    }

    private val callback = object : MediaSession.Callback {
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> = Futures.immediateFuture(mediaItems.filter { MusicOnly.allows(MediaItems.toSong(it), prefs.musicOnly) }.map(MediaItems::restoreUri).toMutableList())

        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult =
            MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(
                    MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon().add(LIKE).add(SHUFFLE).build(),
                )
                .build()

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            when (customCommand.customAction) {
                LIKE.customAction -> player.currentMediaItem?.let(MediaItems::toSong)?.takeIf { !it.isLocalFile }?.let { song ->
                    val like = song.id !in liked
                    liked = if (like) liked + song.id else liked - song.id
                    refreshButtons()
                    scope.launch {
                        graph.library.setLiked(song, like)
                        runCatching { graph.ytm.rate(song, like) }
                    }
                }
                SHUFFLE.customAction -> player.shuffleModeEnabled = !player.shuffleModeEnabled
                else -> return Futures.immediateFuture(SessionResult(SessionResult.RESULT_ERROR_NOT_SUPPORTED))
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val saved = graph.savedQueueBlocking()
                ?: return Futures.immediateFailedFuture(UnsupportedOperationException("Nothing played yet"))
            val (allowed, index) = MusicOnly.selection(saved.songs, saved.index) { MusicOnly.allows(it.first, prefs.musicOnly) }
            if (allowed.isEmpty()) return Futures.immediateFailedFuture(UnsupportedOperationException("No allowed tracks"))
            return Futures.immediateFuture(
                MediaSession.MediaItemsWithStartPosition(
                    allowed.map { (song, auto) -> MediaItems.of(song, auto) },
                    index,
                    if (allowed[index].first.id == saved.songs.getOrNull(saved.index)?.first?.id) saved.positionMs else 0L,
                ),
            )
        }
    }

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val mixed = mixingTo != null && mediaItem?.mediaId == mixingTo
            mixingTo = null
            if (!mixed) {
                // Someone picked a song (or the queue moved on by itself): the crossfade, if any, is over
                mixedIn = false
                endTail()
            }
            autoplayJob?.cancel()
            autoplayJob = null
            finishListen(userTransition = !mixed && reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK)
            listening = mediaItem?.let(MediaItems::toSong)
            listeningWasAuto = mediaItem?.let(MediaItems::isAutoplay) == true
            if (mediaItem != null) graph.mixes.whilePlaying(goodConnection(), false)
            heardMs = 0
            PlayerHub.pulse.value = 0L
            PlayerHub.problem.value = null
            PlayerHub.problemNeedsAccount.value = false
            PlayerHub.problemCanRetry.value = false
            if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) retriedFor = null
            if (PlayerHub.sleepAtSongEnd.value && reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                PlayerHub.sleepAtSongEnd.value = false
            }
            topUpAutoplay()
            saveQueue()
            preloader.refresh()
            refreshButtons()
            PlayerWidget.update(this@PlaybackService, listening, player.playWhenReady)
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) = refreshButtons()

        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
            PlayerHub.pulse.value = 0L
            // A seek in the song that's coming in: the mix is cut short there
            if (reason == Player.DISCONTINUITY_REASON_SEEK && oldPosition.mediaItemIndex == newPosition.mediaItemIndex) {
                mixedIn = false
                endTail()
            }
        }

        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
            if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) {
                saveQueue()
                preloader.refresh()
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            playing = isPlaying
            if (radioSession.playbackChanged(isPlaying, SystemClock.elapsedRealtime())) graph.recommendationFeedback.beginSession()
            if (!isPlaying) saveQueue() else preloader.refresh()
            PlayerWidget.update(this@PlaybackService, player.currentMediaItem?.let(MediaItems::toSong), player.playWhenReady)
        }

        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            if (audioSessionId == audioSession && effects != null) return
            effects?.release()
            effects = AudioEffects(this@PlaybackService, audioSessionId).also {
                it.apply(prefs)
                applyVolume()
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val id = player.currentMediaItem?.mediaId
            val cause = generateSequence(error as Throwable) { it.cause }
            val expired = cause.any { it is HttpDataSource.InvalidResponseCodeException && it.responseCode in listOf(403, 410) }
            // A stream URL YouTube stopped honouring: get a fresh one, once, and carry on where it was
            if (id != null && expired && retriedFor != id) {
                retriedFor = id
                graph.streams.forget(id)
                val position = player.currentPosition
                player.prepare()
                player.seekTo(position)
                player.play()
                return
            }
            // YouTube's bot check: every route was tried; skipping on would fail the same way
            cause.firstOrNull { it is BotCheckException }?.let { bot ->
                bot as BotCheckException
                PlayerHub.problem.value = bot.message
                PlayerHub.problemNeedsAccount.value = !bot.signedIn && !bot.onVpn
                PlayerHub.problemCanRetry.value = true
                player.pause()
                return
            }
            PlayerHub.problemNeedsAccount.value = false
            PlayerHub.problemCanRetry.value = false
            PlayerHub.problem.value = when {
                cause.any { it is StreamUnavailableException } -> cause.first { it is StreamUnavailableException }.message
                cause.any { it is HttpDataSource.HttpDataSourceException } -> "No connection. Downloaded songs still play."
                else -> "This song couldn't play (${error.errorCodeName})."
            }
            // Move on rather than stall the queue
            if (player.hasNextMediaItem()) {
                player.seekToNextMediaItem()
                player.prepare()
                player.play()
            }
        }
    }

    @Volatile private var liked: Set<String> = emptySet()

    private val usbFidelity by lazy { UsbFidelity(this) }
    private var decoderName: String? = null
    private var inputFormat: androidx.media3.common.Format? = null
    private var outputEncoding: Int? = null
    private var outputRate: Int? = null

    /** The decoder's input and the speaker's output, for the quality badge. */
    private val formats = object : androidx.media3.exoplayer.analytics.AnalyticsListener {
        override fun onAudioDecoderInitialized(eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
            decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
            this@PlaybackService.decoderName = decoderName
            publishQuality()
        }
        override fun onAudioInputFormatChanged(
            eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
            format: androidx.media3.common.Format,
            decoderReuseEvaluation: androidx.media3.exoplayer.DecoderReuseEvaluation?,
        ) {
            inputFormat = format
            publishQuality()
        }

        override fun onAudioTrackInitialized(
            eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
            audioTrackConfig: AudioSink.AudioTrackConfig,
        ) {
            outputEncoding = audioTrackConfig.encoding
            outputRate = audioTrackConfig.sampleRate
            publishQuality()
        }
    }

    private fun publishQuality() {
        val input = inputFormat ?: return
        val usb = if (pure(prefs) && input.sampleRate > 0 && input.channelCount > 0)
            usbFidelity.request(input.sampleRate, input.channelCount, AudioQuality.bitsOf(input.pcmEncoding))
        else { usbFidelity.clear(); "Pure mode required" }
        PlayerHub.signalPath.value = buildString {
            append("Source: ${input.sampleMimeType ?: "Unknown"} · ${input.sampleRate.takeIf { it > 0 } ?: "Unknown"} Hz")
            append("\nDecoder: ${decoderName ?: "Not reported"}")
            append("\nAudioTrack: ${outputRate ?: "Unknown"} Hz · encoding ${outputEncoding ?: "Unknown"}")
            append("\nRate conversion: " + if (outputRate == null || input.sampleRate <= 0) "Unknown" else if (outputRate == input.sampleRate) "None observed before AudioTrack" else "Detected before AudioTrack")
            append("\nUSB: $usb\nPhysical DAC output: unverified")
        }
        val id = player.currentMediaItem?.mediaId
        PlayerHub.quality.value = AudioQuality.of(
            input, outputEncoding, outputRate,
            knownKbps = id?.let { graph.streams.known(it)?.bitrate }?.takeIf { it > 0 },
            spatial = spatialized(input),
        )
    }

    /** Android 13+ spatial audio, when the phone and the headphones really are spatializing this. */
    private fun spatialized(format: androidx.media3.common.Format): Boolean {
        if (Build.VERSION.SDK_INT < 33) return false
        val spatializer = getSystemService(android.media.AudioManager::class.java)?.spatializer ?: return false
        if (!spatializer.isAvailable || !spatializer.isEnabled) return false
        val channels = format.channelCount.takeIf { it > 0 } ?: 2
        val mask = when (channels) {
            1 -> android.media.AudioFormat.CHANNEL_OUT_MONO
            2 -> android.media.AudioFormat.CHANNEL_OUT_STEREO
            6 -> android.media.AudioFormat.CHANNEL_OUT_5POINT1
            8 -> android.media.AudioFormat.CHANNEL_OUT_7POINT1_SURROUND
            else -> return false
        }
        val attrs = android.media.AudioAttributes.Builder()
            .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        val af = android.media.AudioFormat.Builder().setEncoding(android.media.AudioFormat.ENCODING_PCM_16BIT).setChannelMask(mask).build()
        return runCatching { spatializer.canBeSpatialized(attrs, af) }.getOrDefault(false)
    }

    /** A button on the home-screen widget. */
    fun fromWidget(action: String) {
        when (action) {
            PlayerWidget.PAUSE -> player.pause()
            PlayerWidget.NEXT -> if (player.hasNextMediaItem()) player.seekToNextMediaItem()
            PlayerWidget.PREVIOUS -> player.seekToPrevious()
        }
    }

    /** Like and shuffle on the notification, the lock screen and the car, showing where each stands. */
    private fun refreshButtons() {
        if (!::session.isInitialized) return
        val song = player.currentMediaItem?.let(MediaItems::toSong)
        val buttons = buildList {
            if (song != null && !song.isLocalFile) {
                val on = song.id in liked
                add(
                    CommandButton.Builder(if (on) CommandButton.ICON_HEART_FILLED else CommandButton.ICON_HEART_UNFILLED)
                        .setDisplayName(getString(if (on) R.string.notif_unlike else R.string.notif_like))
                        .setCustomIconResId(if (on) R.drawable.ph_heart_fill else R.drawable.ph_heart)
                        .setSessionCommand(LIKE)
                        .setSlots(CommandButton.SLOT_BACK_SECONDARY, CommandButton.SLOT_OVERFLOW)
                        .build(),
                )
            }
            val shuffled = player.shuffleModeEnabled
            add(
                CommandButton.Builder(if (shuffled) CommandButton.ICON_SHUFFLE_ON else CommandButton.ICON_SHUFFLE_OFF)
                    .setDisplayName(getString(if (shuffled) R.string.notif_shuffle_off else R.string.notif_shuffle_on))
                    .setCustomIconResId(if (shuffled) R.drawable.ph_shuffle_fill else R.drawable.ph_shuffle)
                    .setSessionCommand(SHUFFLE)
                    .setSlots(CommandButton.SLOT_FORWARD_SECONDARY, CommandButton.SLOT_OVERFLOW)
                    .build(),
            )
        }
        session.setMediaButtonPreferences(buttons)
    }

    /** Every quarter second while playing: listening time, the sleep timer. */
    private suspend fun tick() {
        var lastSave = 0L
        while (scope.isActive) {
            delay(250)
            if (player.isPlaying) {
                heardMs += 250
                val now = System.currentTimeMillis()
                if (now - lastSave > 10_000) {
                    lastSave = now
                    saveQueue()
                    topUpAutoplay()
                }
                PlayerHub.sleepAt.value?.let { at ->
                    if (now >= at) {
                        PlayerHub.sleepAt.value = null
                        player.pause()
                        sleepGain = 1f
                        applyVolume()
                    } else {
                        // The last minute winds down instead of stopping dead
                        val left = at - now
                        val gain = if (left < SLEEP_FADE_MS) (left.toFloat() / SLEEP_FADE_MS).coerceIn(0f, 1f) else 1f
                        if (gain != sleepGain) {
                            sleepGain = gain
                            applyVolume()
                        }
                    }
                } ?: run {
                    if (sleepGain != 1f) {
                        sleepGain = 1f
                        applyVolume()
                    }
                }
            }
        }
    }

    /**
     * The fade between songs: a song comes up from silence over the fade length and goes
     * back down over its last stretch, so one never starts or ends with a bump. It runs
     * on its own quick beat (the main one is too slow to make a smooth ramp) and the
     * curve is the one the ear follows: volume is heard in steps of ratio, not of amount,
     * so a straight ramp sounds like nothing happening and then everything at once.
     */
    private suspend fun fadeLoop() {
        while (scope.isActive) {
            delay(if (prefs.fadeSeconds > 0 || tail != null) 50 else 400)
            if (tail != null) fadeTail()
            if (!pure(prefs) && tail == null && prefs.fadeSeconds > 0 && prefs.transition != Transition.Fade) maybeMix()
            if (player.isPlaying || fadeGain != 1f) fade()
        }
    }

    private fun fade() {
        val fadeMs = if (pure(prefs)) 0L else prefs.fadeSeconds * 1000L
        val duration = player.duration
        fadeGain = if (mixedIn) {
            // Coming in under the last song: the equal-power rise, over the mix's own length
            Mix.fadeIn(if (mixMs > 0) player.currentPosition.toFloat() / mixMs else 1f)
        } else if (fadeMs <= 0 || duration == C.TIME_UNSET || duration <= 0 || prefs.transition != Transition.Fade) {
            // Crossfade and AutoMix don't dip: the next song takes over instead
            1f
        } else {
            // Never more than a third of the song each way, so a short one still has a middle
            val window = minOf(fadeMs, duration / 3).coerceAtLeast(1)
            val position = player.currentPosition
            val up = (position.toFloat() / window).coerceIn(0f, 1f)
            // Something follows: the next in the queue, or autoplay's own pick; a song on repeat doesn't fade out
            val continues = player.repeatMode != Player.REPEAT_MODE_ONE && (player.hasNextMediaItem() || prefs.autoplay)
            val down = if (continues) ((duration - position).toFloat() / window).coerceIn(0f, 1f) else 1f
            perceived(minOf(up, down))
        }
        if (player.volume != (fadeGain * sleepGain).coerceIn(0f, 1f)) applyVolume()
    }

    /** Near the end of a song, with Crossfade or AutoMix on: is it time to bring the next one in? */
    private fun maybeMix() {
        val p = player
        if (!p.isPlaying || PlayerHub.sleepAtSongEnd.value || p.repeatMode == Player.REPEAT_MODE_ONE) return
        val nextIndex = p.nextMediaItemIndex
        if (nextIndex == C.INDEX_UNSET) return
        val duration = p.duration
        val window = prefs.fadeSeconds * 1000L
        // A short song keeps its middle
        if (duration == C.TIME_UNSET || duration < window * 3) return
        val remaining = duration - p.currentPosition
        if (remaining > window + Mix.LOOK_AHEAD_MS) return
        val autoMix = prefs.transition == Transition.AutoMix
        if (autoMix) {
            val now = p.currentMediaItem?.let(MediaItems::toSong) ?: return
            if (Mix.sameAlbum(now, MediaItems.toSong(p.getMediaItemAt(nextIndex)))) return
        }
        val clock = SystemClock.elapsedRealtime()
        val tap = lane.tap
        val quietMs = tap.quietSince.takeIf { it > 0 }?.let { clock - it }?.coerceAtLeast(0) ?: 0
        val sinceBeat = tap.lastHitAt.takeIf { it > 0 }?.let { clock - it }?.takeIf { it < 2_000 }
        if (Mix.shouldStart(autoMix, remaining, window, quietMs, sinceBeat)) startMix(nextIndex, minOf(window, remaining), remaining)
    }

    /**
     * The crossfade: a fresh player takes the queue from the next song on and becomes the one
     * the session and the controls follow, while the old player plays out this song's end,
     * fading, as the tail.
     */
    private fun startMix(nextIndex: Int, length: Long, remaining: Long) {
        val old = lane
        val from = old.player
        val items = (0 until from.mediaItemCount).map(from::getMediaItemAt)
        val order = if (from.shuffleModeEnabled) Mix.shuffledOrder(from.currentTimeline) else null
        val repeat = from.repeatMode
        val pauseAtEnd = from.pauseAtEndOfMediaItems
        val shuffle = from.shuffleModeEnabled
        val fresh = spare?.takeIf { it.hiRes == old.hiRes } ?: buildLane(old.hiRes)
        spare = null
        // Two players both holding audio focus would pause each other: the tail lets go
        from.setAudioAttributes(MUSIC, false)
        // The tail only plays out this song: nothing before or after it, so it can't run on into the next
        val at = from.currentMediaItemIndex
        from.repeatMode = Player.REPEAT_MODE_OFF
        from.pauseAtEndOfMediaItems = true
        if (at + 1 < from.mediaItemCount) from.removeMediaItems(at + 1, from.mediaItemCount)
        if (at > 0) from.removeMediaItems(0, at)
        tail = old
        tailLevel = from.volume
        tailLeftAtStart = remaining
        mixMs = length.coerceAtLeast(1)
        mixStartedAt = SystemClock.elapsedRealtime()
        mixedIn = true
        fadeGain = 0f
        adopt(fresh)
        val to = fresh.player
        to.setAudioAttributes(MUSIC, true)
        to.repeatMode = repeat
        to.pauseAtEndOfMediaItems = pauseAtEnd
        to.playbackParameters = from.playbackParameters
        to.skipSilenceEnabled = from.skipSilenceEnabled
        to.volume = 0f
        mixingTo = items[nextIndex].mediaId
        to.setMediaItems(items, nextIndex, 0)
        if (order != null) to.setShuffleOrder(ShuffleOrder.DefaultShuffleOrder(order, System.nanoTime()))
        to.shuffleModeEnabled = shuffle
        to.prepare()
        to.play()
        session.player = to
        refreshButtons()
    }

    /** The old song's way out, in step with the new one's way in. */
    private fun fadeTail() {
        val t = tail ?: return
        val progress = Mix.progress(
            nextPositionMs = if (player.isPlaying) player.currentPosition else 0,
            mixMs = mixMs,
            elapsedMs = SystemClock.elapsedRealtime() - mixStartedAt,
            leftAtStartMs = tailLeftAtStart,
        )
        // Paused mid-mix, or done: the tail stops rather than play on by itself
        if (progress >= 1f || !player.playWhenReady || t.player.playbackState == Player.STATE_ENDED) {
            endTail()
        } else {
            t.player.volume = tailLevel * Mix.fadeOut(progress)
        }
    }

    private fun endTail() {
        val t = tail ?: return
        tail = null
        t.player.stop()
        t.player.clearMediaItems()
        t.player.volume = 1f
        t.player.pauseAtEndOfMediaItems = false
        if (spare == null) spare = t else t.player.release()
    }

    /** 0..1 along the fade to the amount of volume that sounds that far along. */
    private fun perceived(x: Float): Float = if (x >= 1f) 1f else x * x

    /** The sound effects: hidara's own chain, Sonic's speed and pitch, Android's widening. */
    private fun applyEffects(p: Prefs) {
        val settings = when {
            pure(p) || p.fidelityMode == com.nimaa.hidara.data.FidelityMode.HiFi -> FxSettings.FLAT
            p.fidelityMode == com.nimaa.hidara.data.FidelityMode.Spatial -> (if (p.fxOn) FxSettings.decode(p.fx) else FxSettings.FLAT).let { if (it.orbit > 0f) it else it.copy(orbit = 0.75f) }
            p.fxOn -> FxSettings.decode(p.fx)
            else -> FxSettings.FLAT
        }
        if (pure(p)) { endTail(); mixedIn = false; fadeGain = 1f; applyVolume() }
        fxSettings = settings
        listOfNotNull(lane, tail, spare).forEach { it.fx.settings = settings }
        player.playbackParameters = PlaybackParameters(settings.playbackSpeed, settings.playbackPitch)
        val skip = p.skipSilence && !pure(p) && !floatPath(p)
        if (player.skipSilenceEnabled != skip) player.skipSilenceEnabled = skip
        effects?.apply(p)
        if (!pure(p)) usbFidelity.clear()
        publishQuality()
    }


    private val routes = object : android.media.AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out android.media.AudioDeviceInfo>) {
            effects?.rerouted()
            usbFidelity.clear()
            publishQuality()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out android.media.AudioDeviceInfo>) {
            effects?.rerouted()
            usbFidelity.clear()
            publishQuality()
        }
    }

    private fun applyVolume() {
        player.volume = (fadeGain * sleepGain).coerceIn(0f, 1f)
    }


    /** Count what was heard of the song that just ended, as a play or a skip. */
    private fun finishListen(userTransition: Boolean = false) {
        val song = listening ?: return
        val heard = heardMs
        val wasAuto = listeningWasAuto
        listening = null
        heardMs = 0
        val needed = minOf(30_000L, (song.durationMs ?: 60_000L) / 2)
        val userSkipped = userTransition && heard < needed && song.id != player.currentMediaItem?.mediaId
        if (userSkipped) graph.recommendationFeedback.holdForSession(song.id)
        if (heard < 3_000 && !userSkipped) return
        val skipped = heard < needed
        if (com.nimaa.hidara.data.intelligence.SessionRecommendationPolicy.isCompletion(heard, song.durationMs ?: 0L))
            graph.recommendationFeedback.complete(song.id)
        scope.launch {
            val likedSkip = userSkipped && song.id in liked
            if (userSkipped) graph.recommendationFeedback.resolveSkip(song.id, likedSkip)
            val source = if (likedSkip) com.nimaa.hidara.data.intelligence.LIKED_SKIP_SOURCE else if (wasAuto) "phone_radio" else "phone"
            graph.library.recordPlay(song, heard, skipped, source = source, at = System.currentTimeMillis() - heard)
            graph.intelligence.listeningChanged()
            if (!skipped) graph.ytm.reportPlay(song)
        }
    }

    /** A connection that really reaches the internet, for background work like remaking mixes. */
    private fun goodConnection(): Boolean = runCatching {
        val cm = getSystemService(android.net.ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork)
        caps != null && caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }.getOrDefault(false)

    /** Keep a few songs ahead of the end of the queue, in the spirit of what's playing. */
    private fun topUpAutoplay() {
        if (!prefs.autoplay || autoplayJob?.isActive == true) return
        val current = player.currentMediaItem ?: return
        val song = MediaItems.toSong(current)
        if (song.isLocalFile || player.repeatMode != Player.REPEAT_MODE_OFF) return
        if (player.mediaItemCount - player.currentMediaItemIndex > 3) return
        val now = SystemClock.elapsedRealtime()
        if (lastAutoplaySeed == song.id && now - lastAutoplayAttemptAt < 30_000L) return
        lastAutoplaySeed = song.id
        lastAutoplayAttemptAt = now
        autoplayJob = scope.launch {
            val queued = (0 until player.mediaItemCount).map { MediaItems.toSong(player.getMediaItemAt(it)) }
            val ranked = try { graph.recommendations.radio(song, queued, 8) }
                catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (_: Exception) { emptyList() }
            // A radio response must never append to a newly selected queue.
            if (player.currentMediaItem?.mediaId != current.mediaId || !prefs.autoplay || player.repeatMode != Player.REPEAT_MODE_OFF) return@launch
            val liveIds = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId }.toSet()
            val fresh = ranked.filter { MusicOnly.allows(it, prefs.musicOnly) && it.id !in liveIds && !graph.recommendations.blocked(it.id) }
            if (fresh.isNotEmpty()) player.addMediaItems(fresh.map { MediaItems.of(it, autoplay = true) })
        }
    }

    /** Fire the bass hits once the listener actually hears them: beat haptics and the cover's pulse. */
    private suspend fun beats() {
        val vibrator = if (Build.VERSION.SDK_INT >= 31) {
            getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        var lastTap: BeatTap? = null
        var seen = 0L
        while (scope.isActive) {
            delay(16)
            val p = prefs
            val tap = lane.tap
            if (tap !== lastTap) {
                lastTap = tap
                seen = 0L
                PlayerHub.pulse.value = 0L
            }
            val hit = tap.lastHitAt
            if (!player.isPlaying || (!p.haptics && !p.bassPulse)) {
                seen = hit
                continue
            }
            if (hit == 0L || hit == seen) continue
            seen = hit
            val now = SystemClock.elapsedRealtime()
            if (now - hit > 250) continue
            if (p.bassPulse) PlayerHub.pulse.value = hit
            if (p.haptics) runCatching { vibrator?.vibrate(VibrationEffect.createOneShot(22, 200)) }
        }
    }

    private fun saveQueue() {
        if (player.mediaItemCount == 0) return
        val songs = (0 until player.mediaItemCount).map { i ->
            val item = player.getMediaItemAt(i)
            MediaItems.toSong(item) to MediaItems.isAutoplay(item)
        }
        val queue = SavedQueue(songs, player.currentMediaItemIndex, player.currentPosition, PlayerHub.source.value)
        scope.launch { graph.saveQueue(queue) }
    }

    private suspend fun restoreQueue() {
        graph.settings.ready.first { it }
        if (player.mediaItemCount > 0) return
        val saved = graph.savedQueue() ?: return
        if (saved.songs.isEmpty() || player.mediaItemCount > 0) return
        val (allowed, index) = MusicOnly.selection(saved.songs, saved.index) { MusicOnly.allows(it.first, prefs.musicOnly) }
        if (allowed.isEmpty()) return
        PlayerHub.source.value = saved.source
        player.setMediaItems(
            allowed.map { (song, auto) -> MediaItems.of(song, auto) },
            index,
            if (allowed[index].first.id == saved.songs.getOrNull(saved.index)?.first?.id) saved.positionMs else 0L,
        )
        // Not prepared: the session prepares when play is pressed, so launching costs no data
    }
}
