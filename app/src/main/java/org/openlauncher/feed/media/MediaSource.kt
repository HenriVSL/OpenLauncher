package org.openlauncher.feed.media

import android.content.Context
import android.graphics.Bitmap
import kotlinx.coroutines.flow.StateFlow

/** Now-playing state for the Media controls card. */
data class MediaInfo(
    val packageName: String,
    val title: String,
    val artist: String?,
    val artwork: Bitmap?,
    val isPlaying: Boolean,
    /** 0 or less when unknown (live streams). */
    val durationMs: Long,
    val positionMs: Long,
    /** elapsedRealtime of [positionMs]. */
    val positionUpdatedAt: Long,
    val playbackSpeed: Float,
    val canSeek: Boolean,
) {
    /** Position extrapolated to [nowElapsed] while playing. */
    fun positionAt(nowElapsed: Long): Long {
        if (!isPlaying || positionUpdatedAt <= 0) return positionMs.coerceAtLeast(0)
        val p = positionMs + ((nowElapsed - positionUpdatedAt) * playbackSpeed).toLong()
        return if (durationMs > 0) p.coerceIn(0, durationMs) else p.coerceAtLeast(0)
    }
}

/**
 * Media sessions seen through the notification listener. The card talks only to this interface so
 * it doesn't depend on the notifications package directly ([MediaSessionWatcherAdapter], see [MediaSources]).
 */
interface MediaSource {
    /** The session to show: a playing one first, else the most recent paused one. Null when none. */
    val media: StateFlow<MediaInfo?>
    /** False while notification-listener access is missing (the card is then hidden). */
    val accessGranted: StateFlow<Boolean>

    /** Reference-counted: start listening while any card is attached. */
    fun start()
    fun stop()
    /** Re-checks access (after the user returns from the notification access screen). */
    fun refresh()

    fun play()
    fun pause()
    fun next()
    fun previous()
    fun seekTo(positionMs: Long)
}

/**
 * The process-wide [MediaSource]: an adapter over notifications.MediaSessionWatcher. [factory] is
 * a test seam; set it before the first [get].
 */
object MediaSources {

    @Volatile var factory: (Context) -> MediaSource = { MediaSessionWatcherAdapter(it) }

    @Volatile private var instance: MediaSource? = null

    fun get(context: Context): MediaSource =
        instance ?: synchronized(this) { instance ?: factory(context.applicationContext).also { instance = it } }
}
