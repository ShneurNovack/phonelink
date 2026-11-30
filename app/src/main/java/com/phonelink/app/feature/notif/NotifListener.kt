package com.phonelink.app.feature.notif

import android.app.Notification
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import org.json.JSONArray
import org.json.JSONObject

/** Reads notifications and acts on them (reply, tap action, dismiss). */
class NotifListener : NotificationListenerService() {

    override fun onListenerConnected() { instance = this }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        try {
            val n = sbn.notification ?: return
            if ((n.flags and Notification.FLAG_ONGOING_EVENT) != 0) return
            if ((n.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
            com.phonelink.app.PhoneLinkService.pushEvent(
                JSONObject().put("type", "notif").put("n", describe(sbn)))
        } catch (_: Exception) {}
    }
    override fun onListenerDisconnected() { if (instance === this) instance = null }
    override fun onCreate() { super.onCreate(); instance = this }
    override fun onDestroy() { if (instance === this) instance = null; super.onDestroy() }

    companion object {
        @Volatile var instance: NotifListener? = null

        fun isConnected(): Boolean = instance != null

        fun list(includeOngoing: Boolean): JSONObject {
            val svc = instance ?: return JSONObject().put("error", "notification access not granted")
            val arr = JSONArray()
            val actives = try { svc.activeNotifications } catch (e: Exception) { null }
                ?: return JSONObject().put("error", "could not read notifications")
            for (sbn in actives) {
                val n = sbn.notification ?: continue
                val ongoing = (n.flags and Notification.FLAG_ONGOING_EVENT) != 0
                if (ongoing && !includeOngoing) continue
                arr.put(describe(sbn))
            }
            return JSONObject().put("notifications", arr)
        }

        fun describe(sbn: StatusBarNotification): JSONObject {
            val ex: Bundle = sbn.notification.extras
            val o = JSONObject()
                .put("key", sbn.key)
                .put("package", sbn.packageName)
                .put("postedAt", sbn.postTime)
                .put("clearable", sbn.isClearable)
                .put("title", ex.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: "")
                .put("text", (ex.getCharSequence(Notification.EXTRA_BIG_TEXT)
                    ?: ex.getCharSequence(Notification.EXTRA_TEXT))?.toString() ?: "")
            val actions = JSONArray()
            sbn.notification.actions?.forEachIndexed { idx, a ->
                val hasReply = a.remoteInputs?.any { it.allowFreeFormInput } == true
                actions.put(JSONObject()
                    .put("index", idx)
                    .put("title", a.title?.toString() ?: "")
                    .put("canReply", hasReply))
            }
            o.put("actions", actions)
            return o
        }

        fun reply(ctx: Context, key: String, text: String): JSONObject {
            val svc = instance ?: return JSONObject().put("error", "notification access not granted")
            val sbn = svc.activeNotifications?.firstOrNull { it.key == key }
                ?: return JSONObject().put("error", "notification not found")
            val action = sbn.notification.actions?.firstOrNull { a ->
                a.remoteInputs?.any { it.allowFreeFormInput } == true
            } ?: return JSONObject().put("error", "this notification has no reply field")

            val remoteInputs = action.remoteInputs ?: return JSONObject().put("error", "no remote input")
            val intent = Intent()
            val bundle = Bundle()
            for (ri in remoteInputs) bundle.putCharSequence(ri.resultKey, text)
            RemoteInput.addResultsToIntent(remoteInputs, intent, bundle)
            return try {
                action.actionIntent.send(ctx, 0, intent)
                JSONObject().put("replied", true).put("text", text)
            } catch (e: Exception) {
                JSONObject().put("error", "send failed: ${e.message}")
            }
        }

        fun tapAction(ctx: Context, key: String, index: Int): JSONObject {
            val svc = instance ?: return JSONObject().put("error", "notification access not granted")
            val sbn = svc.activeNotifications?.firstOrNull { it.key == key }
                ?: return JSONObject().put("error", "notification not found")
            val action = sbn.notification.actions?.getOrNull(index)
                ?: return JSONObject().put("error", "no action at index $index")
            return try {
                action.actionIntent.send()
                JSONObject().put("tapped", action.title?.toString() ?: "")
            } catch (e: Exception) {
                JSONObject().put("error", "send failed: ${e.message}")
            }
        }

        fun dismiss(key: String): JSONObject {
            val svc = instance ?: return JSONObject().put("error", "notification access not granted")
            svc.cancelNotification(key)
            return JSONObject().put("dismissed", key)
        }
    }
}
