package com.phonelink.app.feature.net

import android.app.Activity
import android.content.Intent
import android.net.VpnService
import android.os.Bundle

/** Handles the one-time VpnService consent, then starts the monitor. */
class VpnPrepareActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prep = VpnService.prepare(this)
        if (prep != null) startActivityForResult(prep, 1) else { PhoneLinkVpn.start(this); finish() }
    }
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (resultCode == RESULT_OK) PhoneLinkVpn.start(this)
        finish()
    }
}
