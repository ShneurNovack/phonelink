package com.phonelink.app.feature.notif

import android.content.ComponentName
import android.content.Context
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import org.json.JSONObject

/** Reliable media transport + now-playing via active MediaSessions (needs notification access). */
object MediaSessions {

    private fun controllers(ctx: Context): List<MediaController> {
        val msm = ctx.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
        val comp = ComponentName(ctx, NotifListener::class.java)
        return try { msm.getActiveSessions(comp) } catch (e: Exception) { emptyList() }
    }

    fun nowPlaying(ctx: Context): JSONObject {
        val c = controllers(ctx).firstOrNull() ?: return JSONObject().put("playing", false)
        val md = c.metadata
        val ps = c.playbackState
        return JSONObject()
            .put("playing", ps?.state == PlaybackState.STATE_PLAYING)
            .put("app", c.packageName)
            .put("title", md?.getString(android.media.MediaMetadata.METADATA_KEY_TITLE) ?: "")
            .put("artist", md?.getString(android.media.MediaMetadata.METADATA_KEY_ARTIST) ?: "")
    }

    fun control(ctx: Context, action: String): JSONObject {
        val c = controllers(ctx).firstOrNull()
            ?: return JSONObject().put("error", "no active media session")
        val t = c.transportControls
        when (action.lowercase()) {
            "play" -> t.play()
            "pause" -> t.pause()
            "toggle", "playpause" -> if (c.playbackState?.state == PlaybackState.STATE_PLAYING) t.pause() else t.play()
            "next" -> t.skipToNext()
            "prev", "previous" -> t.skipToPrevious()
            "stop" -> t.stop()
            else -> return JSONObject().put("error", "unknown media action: $action")
        }
        return JSONObject().put("media", action).put("app", c.packageName)
    }
}
