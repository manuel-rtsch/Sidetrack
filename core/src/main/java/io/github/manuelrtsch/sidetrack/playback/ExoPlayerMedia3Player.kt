package io.github.manuelrtsch.sidetrack.playback

import android.content.Context
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory

/**
 * [Media3Player] backed by a real ExoPlayer.
 *
 * Audio focus and the "becoming noisy" receiver stay in [PlaybackController], so both are turned
 * off here; otherwise ExoPlayer and the controller would fight over the same events.
 *
 * ExoPlayer is single-threaded: create and use this from the main thread.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class ExoPlayerMedia3Player(
    context: Context,
    /** Applied to every request, so authenticated streams need no token in the URL. */
    private val userAgent: String = DEFAULT_USER_AGENT
) : Media3Player {
    override var listener: Media3PlayerListener? = null

    /**
     * ExoPlayer builds its data source per load, so the current source's headers are read here
     * instead of rebuilding the player for every track.
     */
    private val headers = HeaderDataSourceFactory(context, userAgent)

    /**
     * One gain stage for the life of the player. Its value is set before each item is prepared, so
     * a normalised track starts at its own level and a gapless hand-off can change it at the seam
     * without rebuilding the sink.
     */
    private val gainProcessor = ReplayGainAudioProcessor()

    private val player: ExoPlayer = ExoPlayer.Builder(context)
        .setRenderersFactory(ReplayGainRenderersFactory(context, gainProcessor))
        .setMediaSourceFactory(DefaultMediaSourceFactory(headers))
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build(),
            /* handleAudioFocus = */
            false
        )
        .setHandleAudioBecomingNoisy(false)
        .build()

    init {
        player.addListener(
            object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    listener?.onStatusChanged(playbackState.toStatus())
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    listener?.onIsPlayingChanged(isPlaying)
                }

                override fun onPositionDiscontinuity(
                    oldPosition: Player.PositionInfo,
                    newPosition: Player.PositionInfo,
                    reason: Int
                ) {
                    listener?.onPositionDiscontinuity(newPosition.positionMs)
                }

                override fun onPlayerError(error: PlaybackException) {
                    listener?.onPlayerError(error)
                }

                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) return
                    val source = mediaItem?.localConfiguration?.tag as? PlaybackSource ?: return
                    applyGain(source)
                    listener?.onItemTransition(source)
                }
            }
        )
    }

    override fun prepare(source: PlaybackSource, startPositionMs: Long, playWhenReady: Boolean) {
        headers.headers = source.headers
        applyGain(source)
        player.setMediaItem(source.toMediaItem(), startPositionMs)
        player.prepare()
        player.playWhenReady = playWhenReady
    }

    /**
     * Appends the next item to the player's own queue. The item keeps its [PlaybackSource] as a tag
     * so the transition listener can set the next gain and tell the owner which track it now holds.
     */
    override fun preload(afterUri: String, source: PlaybackSource) {
        if (currentUri != afterUri) return
        val index = player.currentMediaItemIndex
        if (index == C.INDEX_UNSET) return
        // A queue edit replaces the preview rather than stacking previews behind it.
        while (player.mediaItemCount > index + 1) player.removeMediaItem(index + 1)
        player.addMediaItem(source.toMediaItem())
    }

    override fun clearPreload() {
        val index = player.currentMediaItemIndex
        if (index == C.INDEX_UNSET) return
        while (player.mediaItemCount > index + 1) player.removeMediaItem(index + 1)
    }

    override fun setVolume(multiplier: Float) {
        player.volume = multiplier.coerceIn(0f, 1f)
    }

    private fun applyGain(source: PlaybackSource) {
        gainProcessor.gain = source.replayGainDb?.let { ReplayGain.dbToLinear(it) }
            ?: ReplayGainAudioProcessor.UNITY
    }

    private fun PlaybackSource.toMediaItem(): MediaItem = MediaItem.Builder()
        .setUri(uri)
        .setTag(this)
        .build()

    override fun play() {
        player.play()
    }

    override fun pause() {
        player.pause()
    }

    override fun stop() {
        player.stop()
    }

    override fun seekTo(positionMs: Long) {
        player.seekTo(positionMs)
    }

    override fun release() {
        player.release()
    }

    override val isPlaying: Boolean get() = player.isPlaying

    override val currentPositionMs: Long get() = player.currentPosition

    override val status: Media3PlayerStatus get() = player.playbackState.toStatus()

    override val playWhenReady: Boolean get() = player.playWhenReady

    override val currentUri: String?
        get() = player.currentMediaItem?.localConfiguration?.uri?.toString()

    private fun Int.toStatus(): Media3PlayerStatus = when (this) {
        Player.STATE_BUFFERING -> Media3PlayerStatus.Buffering
        Player.STATE_READY -> Media3PlayerStatus.Ready
        Player.STATE_ENDED -> Media3PlayerStatus.Ended
        else -> Media3PlayerStatus.Idle
    }

    private class HeaderDataSourceFactory(
        private val context: Context,
        private val userAgent: String
    ) : DataSource.Factory {
        @Volatile
        var headers: Map<String, String> = emptyMap()

        override fun createDataSource(): DataSource {
            val http = DefaultHttpDataSource.Factory()
                .setUserAgent(userAgent)
                // The default 8 s read timeout is shorter than a SABR segment fetch or a slow
                // mobile first byte, and ExoPlayer answers that timeout with an error the user
                // reads as a broken track. The engine's stall watchdog still catches a stream
                // that really is dead, so a generous read timeout only covers the slow case.
                .setConnectTimeoutMs(CONNECT_TIMEOUT_MS)
                .setReadTimeoutMs(READ_TIMEOUT_MS)
                // Subsonic servers commonly redirect to a CDN or another host.
                .setAllowCrossProtocolRedirects(true)
                .setDefaultRequestProperties(headers)
            // Streams arrive over HTTP, but a catalog can also hand us a local `content://`
            // MediaStore URI. DefaultHttpDataSource cannot open one, so the scheme dispatch has
            // to stay in front of it.
            return DefaultDataSource.Factory(context, http).createDataSource()
        }
    }

    /**
     * Builds the one audio sink that carries the gain stage, keeping every other renderer choice
     * at Media3's default.
     */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private class ReplayGainRenderersFactory(
        context: Context,
        private val gainProcessor: ReplayGainAudioProcessor
    ) : DefaultRenderersFactory(context) {
        override fun buildAudioSink(
            context: Context,
            enableFloatOutput: Boolean,
            enableAudioOutputPlaybackParams: Boolean
        ): AudioSink = DefaultAudioSink.Builder(context)
            .setEnableFloatOutput(enableFloatOutput)
            .setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParams)
            .setAudioProcessors(arrayOf(gainProcessor))
            .build()
    }

    private companion object {
        const val DEFAULT_USER_AGENT = "Sidetrack"

        /** A redirect chain or a slow CDN handshake must not fail the track. */
        const val CONNECT_TIMEOUT_MS = 15_000

        /**
         * Long enough for a SABR segment fetch or a stalled-but-recovering mobile link. A stream
         * that is truly dead is reported by the engine's stall watchdog, not by this timeout.
         */
        const val READ_TIMEOUT_MS = 30_000
    }
}
