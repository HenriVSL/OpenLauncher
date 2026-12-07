package org.openlauncher.feed.media

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.openlauncher.notifications.MediaSessionWatcher
import org.openlauncher.notifications.MediaState
import org.openlauncher.notifications.NotificationAccess
import org.openlauncher.notifications.NotificationStore

/**
 * [MediaSource] over the notifications package's [MediaSessionWatcher], the launcher's single
 * media-session implementation (the popup and badges share its notification listener).
 */
class MediaSessionWatcherAdapter(context: Context) : MediaSource {
    private val ctx = context.applicationContext
    private val watcher = MediaSessionWatcher.get(ctx)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override val media: StateFlow<MediaInfo?> =
        watcher.state.map { it?.let(::toInfo) }.stateIn(scope, SharingStarted.Eagerly, watcher.state.value?.let(::toInfo))

    private val _access = MutableStateFlow(NotificationAccess.isAccessGranted(ctx))
    override val accessGranted: StateFlow<Boolean> = _access

    init {
        // The listener connects right after the user grants access (and disconnects on revoke).
        scope.launch { NotificationStore.connected.collect { _access.value = NotificationAccess.isAccessGranted(ctx) } }
    }

    override fun start() = watcher.start()
    override fun stop() = watcher.stop()

    override fun refresh() {
        _access.value = NotificationAccess.isAccessGranted(ctx)
        watcher.refresh()
    }

    override fun play() = watcher.play()
    override fun pause() = watcher.pause()
    override fun next() = watcher.next()
    override fun previous() = watcher.previous()
    override fun seekTo(positionMs: Long) = watcher.seekTo(positionMs)

    companion object {
        /** Null when the session has no title yet (the card has nothing to show). */
        fun toInfo(s: MediaState): MediaInfo? {
            val title = s.title?.takeIf { it.isNotBlank() } ?: return null
            return MediaInfo(
                packageName = s.packageName,
                title = title,
                artist = s.artist,
                artwork = s.artwork,
                isPlaying = s.isPlaying,
                durationMs = s.durationMs,
                positionMs = s.positionMs,
                positionUpdatedAt = s.positionUpdateTime,
                playbackSpeed = s.playbackSpeed.takeIf { it > 0f } ?: 1f,
                canSeek = s.canSeek,
            )
        }
    }
}
