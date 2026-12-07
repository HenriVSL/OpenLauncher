package org.openlauncher.feed.media

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * [MediaSource] on top of MediaSessionManager.getActiveSessions. The platform only lists sessions
 * to an app whose notification listener has been granted access; without it every call throws
 * SecurityException, which leaves [accessGranted] false and [media] null.
 */
class SystemMediaSource(context: Context) : MediaSource {
    private val ctx = context.applicationContext
    private val msm = ctx.getSystemService(MediaSessionManager::class.java)
    private val listener = ComponentName(ctx, MediaSources.LISTENER_CLASS)
    private val handler = Handler(Looper.getMainLooper())

    private val _media = MutableStateFlow<MediaInfo?>(null)
    override val media: StateFlow<MediaInfo?> = _media
    private val _access = MutableStateFlow(false)
    override val accessGranted: StateFlow<Boolean> = _access

    private var users = 0
    private var listening = false
    private var controllers: List<MediaController> = emptyList()
    private var active: MediaController? = null
    /** Last package that was playing; keeps a paused session on the card instead of hopping. */
    private var lastPlayingPackage: String? = null

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list -> setControllers(list.orEmpty()) }

    private val callback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = publish()
        override fun onMetadataChanged(metadata: MediaMetadata?) = publish()
        override fun onSessionDestroyed() {
            handler.post { if (listening) refreshSessions() }
        }
    }

    override fun start() {
        users++
        if (users == 1) listen()
    }

    override fun stop() {
        if (users == 0) return
        users--
        if (users == 0) unlisten()
    }

    override fun refresh() {
        if (users == 0) return
        if (!listening) listen() else refreshSessions()
    }

    private fun listen() {
        if (msm == null) return
        try {
            msm.addOnActiveSessionsChangedListener(sessionsListener, listener, handler)
            listening = true
            _access.value = true
            refreshSessions()
        } catch (e: SecurityException) {
            denied()
        } catch (e: RuntimeException) {
            denied()
        }
    }

    private fun unlisten() {
        if (listening) runCatching { msm?.removeOnActiveSessionsChangedListener(sessionsListener) }
        listening = false
        setControllers(emptyList())
    }

    private fun denied() {
        listening = false
        _access.value = false
        setControllers(emptyList())
    }

    private fun refreshSessions() {
        val list = try {
            msm?.getActiveSessions(listener).orEmpty()
        } catch (e: SecurityException) {
            denied()
            return
        }
        setControllers(list)
    }

    private fun setControllers(list: List<MediaController>) {
        controllers.forEach { runCatching { it.unregisterCallback(callback) } }
        controllers = list
        list.forEach { runCatching { it.registerCallback(callback, handler) } }
        publish()
    }

    private fun publish() {
        val chosen = choose()
        active = chosen
        val info = chosen?.let(::toInfo)
        if (info?.isPlaying == true) lastPlayingPackage = info.packageName
        _media.value = info
    }

    private fun choose(): MediaController? {
        val withMedia = controllers.filter { it.metadata != null && isShowable(it.playbackState) }
        return withMedia.firstOrNull { isPlaying(it.playbackState) }
            ?: withMedia.firstOrNull { it.packageName == lastPlayingPackage }
            ?: withMedia.firstOrNull()
    }

    private fun isPlaying(s: PlaybackState?) = s != null &&
        (s.state == PlaybackState.STATE_PLAYING || s.state == PlaybackState.STATE_BUFFERING)

    private fun isShowable(s: PlaybackState?) = s != null && when (s.state) {
        PlaybackState.STATE_NONE, PlaybackState.STATE_STOPPED, PlaybackState.STATE_ERROR -> false
        else -> true
    }

    private fun toInfo(c: MediaController): MediaInfo? {
        val md = c.metadata ?: return null
        val state = c.playbackState
        val title = md.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: md.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) ?: return null
        val artist = md.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: md.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: md.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
        val art: Bitmap? = md.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        return MediaInfo(
            packageName = c.packageName,
            title = title,
            artist = artist,
            artwork = art,
            isPlaying = isPlaying(state),
            durationMs = md.getLong(MediaMetadata.METADATA_KEY_DURATION),
            positionMs = state?.position ?: 0L,
            positionUpdatedAt = state?.lastPositionUpdateTime ?: SystemClock.elapsedRealtime(),
            playbackSpeed = state?.playbackSpeed?.takeIf { it > 0f } ?: 1f,
            canSeek = state != null && (state.actions and PlaybackState.ACTION_SEEK_TO) != 0L,
        )
    }

    private fun controls() = active?.transportControls

    override fun play() { runCatching { controls()?.play() } }
    override fun pause() { runCatching { controls()?.pause() } }
    override fun next() { runCatching { controls()?.skipToNext() } }
    override fun previous() { runCatching { controls()?.skipToPrevious() } }
    override fun seekTo(positionMs: Long) { runCatching { controls()?.seekTo(positionMs) } }
}
