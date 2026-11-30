package com.phonelink.app.feature.comms

import android.content.Context
import android.telecom.Call
import android.telecom.CallScreeningService
import org.json.JSONArray
import org.json.JSONObject

/** Screens incoming calls: logs them and blocks/silences numbers on the block list. */
class ScreenCallService : CallScreeningService() {
    override fun onScreenCall(callDetails: Call.Details) {
        val number = callDetails.handle?.schemeSpecificPart ?: ""
        val incoming = callDetails.callDirection == Call.Details.DIRECTION_INCOMING
        val resp = CallResponse.Builder()
        if (incoming && CallBlock.isBlocked(this, number)) {
            resp.setDisallowCall(true).setRejectCall(true).setSkipCallLog(false).setSkipNotification(true)
            CallBlock.log(this, number, "blocked")
        } else {
            CallBlock.log(this, number, if (incoming) "incoming" else "outgoing")
        }
        respondToCall(callDetails, resp.build())
    }
}

/** Block list + a small log of screened calls. */
object CallBlock {
    private const val FILE = "phonelink_calls"
    private const val BLOCK = "blocked"
    private const val LOG = "screened"
    private const val MAX = 100

    private fun sp(ctx: Context) = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    private fun norm(n: String) = n.filter { it.isDigit() }.takeLast(10)

    fun isBlocked(ctx: Context, number: String): Boolean {
        val arr = JSONArray(sp(ctx).getString(BLOCK, "[]"))
        val t = norm(number)
        for (i in 0 until arr.length()) if (norm(arr.getString(i)) == t) return true
        return false
    }

    fun block(ctx: Context, number: String): JSONObject {
        val arr = JSONArray(sp(ctx).getString(BLOCK, "[]"))
        if (!isBlocked(ctx, number)) arr.put(number)
        sp(ctx).edit().putString(BLOCK, arr.toString()).apply()
        return JSONObject().put("blocked", number)
    }

    fun unblock(ctx: Context, number: String): JSONObject {
        val arr = JSONArray(sp(ctx).getString(BLOCK, "[]"))
        val out = JSONArray()
        val t = norm(number)
        for (i in 0 until arr.length()) if (norm(arr.getString(i)) != t) out.put(arr.getString(i))
        sp(ctx).edit().putString(BLOCK, out.toString()).apply()
        return JSONObject().put("unblocked", number)
    }

    fun listBlocked(ctx: Context): JSONObject {
        return JSONObject().put("blocked", JSONArray(sp(ctx).getString(BLOCK, "[]")))
    }

    fun log(ctx: Context, number: String, kind: String) {
        val arr = JSONArray(sp(ctx).getString(LOG, "[]"))
        val o = JSONObject().put("number", number).put("kind", kind).put("time", System.currentTimeMillis())
        val out = JSONArray().put(o)
        for (i in 0 until minOf(arr.length(), MAX - 1)) out.put(arr.get(i))
        sp(ctx).edit().putString(LOG, out.toString()).apply()
    }

    fun recent(ctx: Context): JSONObject {
        return JSONObject().put("screened", JSONArray(sp(ctx).getString(LOG, "[]")))
    }
}
