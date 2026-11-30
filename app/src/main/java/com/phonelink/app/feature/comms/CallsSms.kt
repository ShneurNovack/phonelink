package com.phonelink.app.feature.comms

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.CallLog
import android.provider.Telephony
import android.telecom.TelecomManager
import android.telephony.SmsManager
import org.json.JSONArray
import org.json.JSONObject

/** Call log, place/answer/end call, SMS read and send. */
object CallsSms {

    @SuppressLint("MissingPermission")
    fun callLog(ctx: Context, limit: Int): JSONObject {
        val arr = JSONArray()
        val cols = arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.TYPE, CallLog.Calls.DATE,
            CallLog.Calls.DURATION, CallLog.Calls.CACHED_NAME)
        ctx.contentResolver.query(CallLog.Calls.CONTENT_URI, cols, null, null,
            CallLog.Calls.DATE + " DESC").use { c ->
            if (c == null) return JSONObject().put("error", "cannot read call log")
            var n = 0
            while (c.moveToNext() && n < limit.coerceIn(1, 100)) {
                val type = when (c.getInt(1)) {
                    CallLog.Calls.INCOMING_TYPE -> "incoming"
                    CallLog.Calls.OUTGOING_TYPE -> "outgoing"
                    CallLog.Calls.MISSED_TYPE -> "missed"
                    CallLog.Calls.REJECTED_TYPE -> "rejected"
                    CallLog.Calls.VOICEMAIL_TYPE -> "voicemail"
                    else -> "other"
                }
                arr.put(JSONObject()
                    .put("number", c.getString(0) ?: "")
                    .put("name", c.getString(4) ?: "")
                    .put("type", type)
                    .put("date", c.getLong(2))
                    .put("durationSec", c.getLong(3)))
                n++
            }
        }
        return JSONObject().put("calls", arr)
    }

    fun placeCall(ctx: Context, number: String): JSONObject {
        val i = Intent(Intent.ACTION_CALL, Uri.parse("tel:" + Uri.encode(number)))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try { ctx.startActivity(i); JSONObject().put("calling", number) }
        catch (e: Exception) { JSONObject().put("error", e.message) }
    }

    @SuppressLint("MissingPermission")
    fun endCall(ctx: Context): JSONObject {
        val tm = ctx.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
        return try {
            val ok = tm.endCall()
            JSONObject().put("ended", ok)
        } catch (e: Exception) { JSONObject().put("error", e.message) }
    }

    @SuppressLint("MissingPermission")
    fun answerCall(ctx: Context): JSONObject {
        val tm = ctx.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
        return try { tm.acceptRingingCall(); JSONObject().put("answered", true) }
        catch (e: Exception) { JSONObject().put("error", e.message) }
    }

    @SuppressLint("MissingPermission")
    fun callState(ctx: Context): JSONObject {
        val tm = ctx.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
        val inCall = try { tm.isInCall } catch (e: Exception) { false }
        return JSONObject().put("state", if (inCall) "in_call" else "idle").put("inCall", inCall)
    }

    @SuppressLint("MissingPermission")
    fun smsRecent(ctx: Context, limit: Int): JSONObject {
        val arr = JSONArray()
        val cols = arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE, Telephony.Sms.TYPE)
        ctx.contentResolver.query(Telephony.Sms.CONTENT_URI, cols, null, null,
            Telephony.Sms.DATE + " DESC").use { c ->
            if (c == null) return JSONObject().put("error", "cannot read SMS")
            var n = 0
            while (c.moveToNext() && n < limit.coerceIn(1, 100)) {
                arr.put(smsRow(c)); n++
            }
        }
        return JSONObject().put("messages", arr)
    }

    @SuppressLint("MissingPermission")
    fun smsThread(ctx: Context, address: String, limit: Int): JSONObject {
        val arr = JSONArray()
        val cols = arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE, Telephony.Sms.TYPE)
        ctx.contentResolver.query(Telephony.Sms.CONTENT_URI, cols,
            Telephony.Sms.ADDRESS + " LIKE ?", arrayOf("%" + address.takeLast(7)),
            Telephony.Sms.DATE + " DESC").use { c ->
            if (c == null) return JSONObject().put("error", "cannot read SMS")
            var n = 0
            while (c.moveToNext() && n < limit.coerceIn(1, 100)) {
                arr.put(smsRow(c)); n++
            }
        }
        return JSONObject().put("address", address).put("messages", arr)
    }

    private fun smsRow(c: android.database.Cursor): JSONObject {
        val type = when (c.getInt(3)) {
            Telephony.Sms.MESSAGE_TYPE_INBOX -> "received"
            Telephony.Sms.MESSAGE_TYPE_SENT -> "sent"
            Telephony.Sms.MESSAGE_TYPE_OUTBOX -> "outbox"
            Telephony.Sms.MESSAGE_TYPE_DRAFT -> "draft"
            else -> "other"
        }
        return JSONObject()
            .put("address", c.getString(0) ?: "")
            .put("body", c.getString(1) ?: "")
            .put("date", c.getLong(2))
            .put("type", type)
    }

    fun sendSms(ctx: Context, to: String, text: String): JSONObject {
        return try {
            val sm = ctx.getSystemService(SmsManager::class.java)
            val parts = sm.divideMessage(text)
            if (parts.size > 1) sm.sendMultipartTextMessage(to, null, parts, null, null)
            else sm.sendTextMessage(to, null, text, null, null)
            JSONObject().put("sent", true).put("to", to)
        } catch (e: Exception) { JSONObject().put("error", e.message) }
    }
}
