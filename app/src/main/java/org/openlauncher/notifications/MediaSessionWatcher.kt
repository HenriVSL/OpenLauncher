package org.openlauncher.notifications

import android.app.PendingIntent
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * What the media card shows: the chosen media session's now-playing info.
 *
 * Positions are a snapshot at [positionUpdateTime] (SystemClock.elapsedRealtime); for a live seek
 * bar call [currentPositionMs] on a UI tick rather than waiting for new states.
 */
data class MediaState(
    /** Package of the app owning the session (for per-app exclusions and the app icon). */
    val packageName: String,
    val title: String?,
    val artist: String?,
    val album: String?,
    /** Album art / display icon from the session metadata, or null. */
    val artwork: Bitmap?,
    val isPlaying: Boolean,
    /** Track length in ms, or 0 when unknown (hide or disable the seek bar). */
    val durationMs: Long,
    val positionMs: Long,
    val positionUpdateTime: Long,
    val playbackSpeed: Float,
    val canPlayPause: Boolean,
    val canSkipNext: Boolean,
    val canSkipPrevious: Boolean,
    val canSeek: Boolean,
    /** The player's own UI (MediaSession.setSessionActivity); see [MediaSessionWatcher.openPlayer]. */
    val sessionActivity: PendingIntent?,
) {
    /** Playback position extrapolated to [now] (elapsedRealtime) while playing. */
    fun currentPositionMs(now: Long = SystemClock.elapsedRealtime()): Long =
        PlaybackMath.position(positionMs, positionUpdateTime, playbackSpeed, isPlaying, durationMs, now)
}

/** Pure media helpers (unit-tested). */
object PlaybackMath {

    /** States in which a player counts as playing for "show when media plays". */
    fun isPlayingState(state: Int): Boolean = when (state) {
        PlaybackState.STATE_PLAYING, PlaybackState.STATE_BUFFERING, PlaybackState.STATE_CONNECTING,
        PlaybackState.STATE_FAST_FORWARDING, PlaybackState.STATE_REWINDING,
        PlaybackState.STATE_SKIPPING_TO_NEXT, PlaybackState.STATE_SKIPPING_TO_PREVIOUS,
        PlaybackState.STATE_SKIPPING_TO_QUEUE_ITEM -> true
        else -> false
    }

    fun position(positionMs: Long, updateTime: Long, speed: Float, playing: Boolean, durationMs: Long, now: Long): Long {
        if (positionMs < 0) return 0
        val p = if (playing && updateTime > 0) positionMs + ((now - updateTime) * speed).toLong() else positionMs
        return if (durationMs > 0) p.coerceIn(0, durationMs) else p.coerceAtLeast(0)
    }

    /** Stopped, errored and empty sessions linger after playback ends; don't show them. */
    fun isShowableState(state: Int): Boolean = when (state) {
        PlaybackState.STATE_NONE, PlaybackState.STATE_STOPPED, PlaybackState.STATE_ERROR -> false
        else -> true
    }

    data class Candidate(val packageName: String, val isPlaying: Boolean, val hasMetadata: Boolean, val showable: Boolean = true)

    /**
     * Index of the session to show: the first playing one, else the paused session of
     * [lastPlaying] (so the card doesn't hop to another app on pause), else the first remaining
     * one (sessions come in the system's priority order). Excluded packages, sessions without
     * metadata and stopped sessions are skipped. -1 for none.
     */
    fun choose(candidates: List<Candidate>, excluded: Set<String>, lastPlaying: String? = null): Int {
        val ok = candidates.withIndex().filter { it.value.packageName !in excluded && it.value.hasMetadata && it.value.showable }
        return (ok.firstOrNull { it.value.isPlaying }
            ?: ok.firstOrNull { it.value.packageName == lastPlaying }
            ?: ok.firstOrNull())?.index ?: -1
    }

    /** BitmapFactory inSampleSize (a power of two) that brings [w]×[h] down to at most about [maxPx] per side. */
    fun sampleSize(w: Int, h: Int, maxPx: Int): Int {
        var s = 1
        while (w / (s * 2) >= maxPx || h / (s * 2) >= maxPx) s *= 2
        return s
    }

    /** Artwork URIs we may open without network access. */
    fun isLocalArtUri(uri: String): Boolean {
        val scheme = uri.substringBefore(':', "").lowercase()
        return scheme == "content" || scheme == "android.resource" || scheme == "file"
    }
}

/**
 * Watches active media sessions (requires notification-listener access, see [NotificationAccess])
 * and exposes the one to show as [state]. Usage from the media card:
 *
 * ```
 * val media = MediaSessionWatcher.get(context)
 * media.start()                         // when the card's host becomes visible
 * media.state.collect { s -> render(s) } // null = nothing to show
 * media.playPause() / next() / previous() / seekTo(ms) / openPlayer()
 * media.stop()                          // when hidden; start/stop are reference counted
 * ```
 * Everything runs on the main thread.
 */
class MediaSessionWatcher private constructor(context: Context) {

    private val ctx = context.applicationContext
    private val manager = ctx.getSystemService(MediaSessionManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val _state = MutableStateFlow<MediaState?>(null)
    /** The session to show, or null when none is active, all are excluded, or access is missing. */
    val state: StateFlow<MediaState?> = _state.asStateFlow()

    /** Packages never shown (Media controls card → Disabled apps). */
    var excludedPackages: Set<String> = emptySet()
        set(value) { field = value; recompute() }

    private var refs = 0
    private var registered = false
    private var connectionJob: Job? = null
    private var controllers: List<MediaController> = emptyList()
    private var current: MediaController? = null
    private var lastPlayingPackage: String? = null

    /** Artwork loaded from METADATA_KEY_*_URI, by URI; a null value marks a failed load. */
    private val artCache = object : android.util.LruCache<String, ArtEntry>(6) {}
    private val artLoading = HashSet<String>()
    private class ArtEntry(val bitmap: Bitmap?)

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list -> setControllers(list.orEmpty()) }

    private val callback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = recompute()
        override fun onMetadataChanged(metadata: MediaMetadata?) = recompute()
        override fun onSessionDestroyed() = recompute()
    }

    /** Begins watching (reference counted with [stop]). */
    fun start() {
        if (refs++ > 0) return
        // getActiveSessions needs an enabled listener; retry whenever the listener (re)connects,
        // e.g. right after the user grants access.
        connectionJob = scope.launch { NotificationStore.connected.collect { register() } }
    }

    fun stop() {
        if (refs == 0 || --refs > 0) return
        connectionJob?.cancel(); connectionJob = null
        unregister()
    }

    private fun register() {
        unregister()
        if (!NotificationAccess.isAccessGranted(ctx)) return
        val component = NotificationAccess.component(ctx)
        val ok = runCatching {
            manager.addOnActiveSessionsChangedListener(sessionsListener, component, main)
            setControllers(manager.getActiveSessions(component))
        }.isSuccess
        registered = ok
    }

    private fun unregister() {
        if (registered) runCatching { manager.removeOnActiveSessionsChangedListener(sessionsListener) }
        registered = false
        setControllers(emptyList())
    }

    private fun setControllers(list: List<MediaController>) {
        controllers.forEach { runCatching { it.unregisterCallback(callback) } }
        controllers = list
        list.forEach { runCatching { it.registerCallback(callback, main) } }
        recompute()
    }

    private fun recompute() {
        val candidates = controllers.map { c ->
            val st = c.playbackState?.state ?: PlaybackState.STATE_NONE
            PlaybackMath.Candidate(
                c.packageName,
                PlaybackMath.isPlayingState(st),
                c.metadata?.let { it.getString(MediaMetadata.METADATA_KEY_TITLE) ?: it.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) } != null,
                // A session without a playback state yet (just created) still counts.
                c.playbackState == null || PlaybackMath.isShowableState(st),
            )
        }
        val i = PlaybackMath.choose(candidates, excludedPackages, lastPlayingPackage)
        val c = controllers.getOrNull(i)
        current = c
        if (c != null && candidates[i].isPlaying) lastPlayingPackage = c.packageName
        _state.value = c?.let(::stateOf)
    }

    /**
     * Artwork published only as a URI (METADATA_KEY_ART_URI / ALBUM_ART_URI / DISPLAY_ICON_URI):
     * returns the cached bitmap, or starts loading it off the main thread and recomputes when done.
     * Only local schemes are opened (no network).
     */
    private fun artFromUri(uri: String?): Bitmap? {
        if (uri == null || !PlaybackMath.isLocalArtUri(uri)) return null
        artCache.get(uri)?.let { return it.bitmap }
        if (!artLoading.add(uri)) return null
        scope.launch {
            val bmp = kotlinx.coroutines.withContext(Dispatchers.IO) { runCatching { decodeArt(uri) }.getOrNull() }
            artLoading.remove(uri)
            artCache.put(uri, ArtEntry(bmp))
            if (bmp != null) recompute()
        }
        return null
    }

    private fun decodeArt(uri: String): Bitmap? {
        val u = android.net.Uri.parse(uri)
        val cr = ctx.contentResolver
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        cr.openInputStream(u)?.use { android.graphics.BitmapFactory.decodeStream(it, null, bounds) } ?: return null
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = PlaybackMath.sampleSize(bounds.outWidth, bounds.outHeight, ART_MAX_PX) }
        return cr.openInputStream(u)?.use { android.graphics.BitmapFactory.decodeStream(it, null, opts) }
    }

    private fun stateOf(c: MediaController): MediaState {
        val m = c.metadata
        val ps = c.playbackState
        val actions = ps?.actions ?: 0L
        fun has(a: Long) = (actions and a) != 0L
        fun text(vararg keys: String) = keys.firstNotNullOfOrNull { k -> m?.getText(k)?.toString()?.takeIf { it.isNotBlank() } }
        fun bitmap(vararg keys: String) = keys.firstNotNullOfOrNull { k -> runCatching { m?.getBitmap(k) }.getOrNull() }
        return MediaState(
            packageName = c.packageName,
            title = text(MediaMetadata.METADATA_KEY_TITLE, MediaMetadata.METADATA_KEY_DISPLAY_TITLE),
            artist = text(MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_ALBUM_ARTIST, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE),
            album = text(MediaMetadata.METADATA_KEY_ALBUM),
            artwork = bitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, MediaMetadata.METADATA_KEY_ART, MediaMetadata.METADATA_KEY_DISPLAY_ICON)
                ?: artFromUri(text(MediaMetadata.METADATA_KEY_ALBUM_ART_URI, MediaMetadata.METADATA_KEY_ART_URI, MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI)),
            isPlaying = PlaybackMath.isPlayingState(ps?.state ?: PlaybackState.STATE_NONE),
            durationMs = m?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.coerceAtLeast(0) ?: 0,
            positionMs = ps?.position ?: 0,
            positionUpdateTime = ps?.lastPositionUpdateTime ?: 0,
            playbackSpeed = ps?.playbackSpeed ?: 1f,
            canPlayPause = ps == null || has(PlaybackState.ACTION_PLAY_PAUSE) || has(PlaybackState.ACTION_PLAY) || has(PlaybackState.ACTION_PAUSE),
            canSkipNext = has(PlaybackState.ACTION_SKIP_TO_NEXT),
            canSkipPrevious = has(PlaybackState.ACTION_SKIP_TO_PREVIOUS),
            canSeek = has(PlaybackState.ACTION_SEEK_TO),
            sessionActivity = c.sessionActivity,
        )
    }

    // ---- Transport controls (act on the session in [state]) ----

    fun play() { current?.transportControls?.play() }
    fun pause() { current?.transportControls?.pause() }
    fun playPause() { if (_state.value?.isPlaying == true) pause() else play() }
    fun next() { current?.transportControls?.skipToNext() }
    fun previous() { current?.transportControls?.skipToPrevious() }
    fun seekTo(positionMs: Long) { current?.transportControls?.seekTo(positionMs.coerceAtLeast(0)) }

    /** Opens the player's own UI; returns false when the session has none. */
    fun openPlayer(): Boolean {
        val pi = current?.sessionActivity ?: return false
        return sendPendingIntent(ctx, pi)
    }

    /** Re-checks access and re-registers (after the user returns from the access screen). */
    fun refresh() {
        if (refs > 0) register()
    }

    companion object {
        private const val ART_MAX_PX = 512
        @Volatile private var instance: MediaSessionWatcher? = null

        fun get(context: Context): MediaSessionWatcher =
            instance ?: synchronized(this) { instance ?: MediaSessionWatcher(context).also { instance = it } }
    }
}
