package com.nimaa.hidara.ui.player

import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil

/**
 * A moving cover: a short clip, silent and looping, laid over the still cover.
 * The still stays underneath until the clip's first frame is on screen, then
 * the clip fades in over it, so nothing ever flashes empty. It plays while
 * [playing] and the app is in front, and holds its frame otherwise. Cropped to
 * fill. [maxPixels] caps the stream picked, for a clip shown small.
 */
@OptIn(UnstableApi::class)
@Composable
fun MotionVideo(url: String, playing: Boolean, modifier: Modifier = Modifier, maxPixels: Int = 1080) {
    if (com.nimaa.hidara.ui.theme.Lite.on) return
    val context = LocalContext.current
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    var shown by remember(url) { mutableStateOf(false) }
    var aspect by remember(url) { mutableStateOf(1f) }
    // The phone's own video decoder first; if it chokes on the clip (some do, mid-stream), once more
    // on the software one, which a clip this small never strains. After that the still cover stays.
    var soft by remember(url) { mutableStateOf(false) }
    val player = remember(url, soft) {
        val renderers = DefaultRenderersFactory(context).setEnableDecoderFallback(true)
        if (soft) renderers.setMediaCodecSelector(SoftwareFirst)
        ExoPlayer.Builder(context, renderers).build().apply {
            // Apple lists the clip up to 4K; never more than the cover needs
            trackSelectionParameters = trackSelectionParameters.buildUpon().setMaxVideoSize(maxPixels, maxPixels).build()
            volume = 0f
            repeatMode = Player.REPEAT_MODE_ONE
            videoScalingMode = C.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING
            setMediaItem(MediaItem.fromUri(url))
            addListener(object : Player.Listener {
                override fun onRenderedFirstFrame() {
                    shown = true
                }

                override fun onPlayerError(error: PlaybackException) {
                    if (!soft && error.errorCode in DECODER_ERRORS) soft = true
                }

                override fun onVideoSizeChanged(videoSize: VideoSize) {
                    if (videoSize.width > 0 && videoSize.height > 0) aspect = videoSize.width.toFloat() / videoSize.height
                }
            })
            prepare()
        }
    }
    val inFront = lifecycle.isAtLeast(Lifecycle.State.RESUMED)
    LaunchedEffect(player, playing, inFront) { player.playWhenReady = playing && inFront }
    DisposableEffect(player) { onDispose { player.release() } }
    val alpha by animateFloatAsState(if (shown) 1f else 0f, tween(700), label = "motion")
    AndroidView(
        factory = { ctx -> TextureView(ctx) },
        update = { view -> player.setVideoTextureView(view) },
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                this.alpha = alpha
                // Crop to fill: the view is the cover's shape, the clip may not be
                val box = size.width / size.height.coerceAtLeast(1f)
                if (aspect > box) scaleX = aspect / box else scaleY = box / aspect
            },
    )
}

/** Decoders in the usual order, but the software ones ahead of the hardware ones. */
@OptIn(UnstableApi::class)
private val SoftwareFirst = MediaCodecSelector { mime, secure, tunneling ->
    MediaCodecUtil.getDecoderInfos(mime, secure, tunneling).sortedBy { !it.softwareOnly }
}

private val DECODER_ERRORS = setOf(
    PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
    PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
    PlaybackException.ERROR_CODE_DECODING_FAILED,
    PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
    PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
)
