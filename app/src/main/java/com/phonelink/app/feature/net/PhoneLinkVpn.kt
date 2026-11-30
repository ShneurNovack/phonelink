package com.phonelink.app.feature.net

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.ParcelFileDescriptor
import com.phonelink.app.R
import org.json.JSONArray
import org.json.JSONObject
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.DatagramChannel

/**
 * A SAFE, DNS-only monitor. Only DNS queries are routed through the tunnel (we advertise a
 * local DNS server and route just that address), so every other connection uses the normal
 * network untouched - the phone's internet never breaks. We log every domain and can sinkhole
 * blocked ones. Not a full packet capture; that would need a userspace TCP stack.
 */
class PhoneLinkVpn : VpnService() {
    @Volatile private var running = false
    private var iface: ParcelFileDescriptor? = null
    private var worker: Thread? = null

    companion object {
        private const val VPN_DNS = "10.98.0.2"
        private const val VPN_ADDR = "10.98.0.1"
        private const val CHANNEL = "phonelink_vpn"
        @Volatile var active = false

        fun start(ctx: Context) {
            ctx.startService(Intent(ctx, PhoneLinkVpn::class.java).setAction("start"))
        }
        fun stop(ctx: Context) {
            ctx.startService(Intent(ctx, PhoneLinkVpn::class.java).setAction("stop"))
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "stop") {
            com.phonelink.app.util.Prefs.setVpnEnabled(this, false)
            teardown(); stopSelf(); return START_NOT_STICKY
        }
        if (running) return START_STICKY
        startForegroundNote()
        try {
            val b = Builder()
                .setSession("Phone Link monitor")
                .addAddress(VPN_ADDR, 32)
                .addDnsServer(VPN_DNS)
                .addRoute(VPN_DNS, 32)            // only DNS goes through the tunnel
                .setBlocking(true)
            iface = b.establish()
            running = true; active = true
            com.phonelink.app.util.Prefs.setVpnEnabled(this, true)
            worker = Thread { loop() }.also { it.start() }
        } catch (e: Exception) {
            DnsLog.note("vpn error: ${e.message}")
            teardown(); stopSelf()
        }
        return START_STICKY
    }

    private fun loop() {
        val fd = iface ?: return
        val input = FileInputStream(fd.fileDescriptor)
        val output = FileOutputStream(fd.fileDescriptor)
        val upstream = InetAddress.getByName(upstreamDns())
        val packet = ByteArray(32767)
        while (running) {
            val len = try { input.read(packet) } catch (e: Exception) { break }
            if (len <= 0) continue
            try { handlePacket(packet, len, output, upstream) } catch (e: Exception) {}
        }
    }

    /** Parse the IPv4+UDP DNS query, log the domain, forward upstream, write the reply back. */
    private fun handlePacket(pkt: ByteArray, len: Int, out: FileOutputStream, upstream: InetAddress) {
        if (len < 28) return
        val ihl = (pkt[0].toInt() and 0x0F) * 4
        if ((pkt[9].toInt() and 0xFF) != 17) return  // UDP only
        val udpStart = ihl
        val dnsStart = udpStart + 8
        if (dnsStart >= len) return
        val domain = parseDnsName(pkt, dnsStart + 12)
        if (domain.isNotEmpty()) {
            if (DnsLog.isBlocked(this, domain)) {
                DnsLog.record(this, domain, true)
                writeNxDomain(pkt, len, ihl, out)
                return
            }
            DnsLog.record(this, domain, false)
        }
        // forward DNS payload upstream
        val dnsLen = len - dnsStart
        val query = ByteBuffer.wrap(pkt, dnsStart, dnsLen)
        val ch = DatagramChannel.open()
        protect(ch.socket())
        ch.connect(InetSocketAddress(upstream, 53))
        ch.write(query)
        val respBuf = ByteBuffer.allocate(4096)
        ch.socket().soTimeout = 3000
        val read = try { ch.read(respBuf) } catch (e: Exception) { -1 }
        ch.close()
        if (read <= 0) return
        respBuf.flip()
        writeUdpReply(pkt, ihl, respBuf, read, out)
    }

    /** Builds an IPv4+UDP reply packet (swap src/dst, swap ports) carrying the DNS response. */
    private fun writeUdpReply(req: ByteArray, ihl: Int, resp: ByteBuffer, respLen: Int, out: FileOutputStream) {
        val totalLen = ihl + 8 + respLen
        val o = ByteArray(totalLen)
        System.arraycopy(req, 0, o, 0, ihl)                 // copy IP header
        // swap src/dst IP
        for (i in 0 until 4) { o[12 + i] = req[16 + i]; o[16 + i] = req[12 + i] }
        setShort(o, 2, totalLen)                            // total length
        o[8] = 64                                           // TTL
        // UDP header: swap ports
        o[ihl] = req[ihl + 2]; o[ihl + 1] = req[ihl + 3]    // src port = req dst
        o[ihl + 2] = req[ihl]; o[ihl + 3] = req[ihl + 1]    // dst port = req src
        setShort(o, ihl + 4, 8 + respLen)                   // udp length
        setShort(o, ihl + 6, 0)                             // udp checksum 0 (optional)
        resp.get(o, ihl + 8, respLen)
        ipChecksum(o, ihl)
        out.write(o, 0, totalLen); out.flush()
    }

    private fun writeNxDomain(req: ByteArray, len: Int, ihl: Int, out: FileOutputStream) {
        // reflect the query as a response with NXDOMAIN (rcode 3)
        val o = req.copyOf(len)
        for (i in 0 until 4) { o[12 + i] = req[16 + i]; o[16 + i] = req[12 + i] }
        o[ihl] = req[ihl + 2]; o[ihl + 1] = req[ihl + 3]
        o[ihl + 2] = req[ihl]; o[ihl + 3] = req[ihl + 1]
        val dns = ihl + 8
        o[dns + 2] = 0x81.toByte(); o[dns + 3] = 0x83.toByte()  // QR=1, rcode=3
        setShort(o, ihl + 6, 0)
        ipChecksum(o, ihl)
        out.write(o, 0, len); out.flush()
    }

    private fun parseDnsName(pkt: ByteArray, start: Int): String {
        val sb = StringBuilder()
        var i = start
        while (i < pkt.size) {
            val l = pkt[i].toInt() and 0xFF
            if (l == 0) break
            if (l and 0xC0 != 0) break  // compression pointer - skip
            i++
            if (i + l > pkt.size) break
            if (sb.isNotEmpty()) sb.append('.')
            sb.append(String(pkt, i, l))
            i += l
        }
        return sb.toString()
    }

    private fun setShort(b: ByteArray, off: Int, v: Int) {
        b[off] = ((v shr 8) and 0xFF).toByte(); b[off + 1] = (v and 0xFF).toByte()
    }

    private fun ipChecksum(b: ByteArray, ihl: Int) {
        b[10] = 0; b[11] = 0
        var sum = 0
        var i = 0
        while (i < ihl) { sum += ((b[i].toInt() and 0xFF) shl 8) or (b[i + 1].toInt() and 0xFF); i += 2 }
        while (sum shr 16 != 0) sum = (sum and 0xFFFF) + (sum shr 16)
        val cs = sum.inv() and 0xFFFF
        setShort(b, 10, cs)
    }

    private fun upstreamDns(): String {
        // use a real public resolver via a protected socket (system DNS may be the VPN itself)
        return "8.8.8.8"
    }

    private fun teardown() {
        running = false; active = false
        runCatching { iface?.close() }; iface = null
        worker = null
    }

    override fun onDestroy() { teardown(); super.onDestroy() }
    override fun onRevoke() {
        com.phonelink.app.util.Prefs.setVpnEnabled(this, false)
        teardown(); stopSelf()
    }

    private fun startForegroundNote() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Network monitor", NotificationManager.IMPORTANCE_MIN))
        val n: Notification = Notification.Builder(this, CHANNEL)
            .setContentTitle("Phone Link network monitor")
            .setContentText("Logging domains locally")
            .setSmallIcon(R.drawable.ic_link).setOngoing(true).build()
        startForeground(7, n)
    }
}

/** Domain log + blocklist for the DNS monitor. */
object DnsLog {
    private const val FILE = "phonelink_dns"
    private const val LOG = "domains"
    private const val BLOCK = "blocked"
    private const val MAX = 400

    private fun sp(ctx: Context) = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun record(ctx: Context, domain: String, blocked: Boolean) {
        val arr = JSONArray(sp(ctx).getString(LOG, "[]"))
        // dedupe: bump most recent if same domain within last few entries
        for (i in 0 until minOf(arr.length(), 6)) {
            val o = arr.getJSONObject(i)
            if (o.getString("d") == domain) {
                o.put("n", o.optInt("n", 1) + 1).put("t", System.currentTimeMillis())
                sp(ctx).edit().putString(LOG, arr.toString()).apply(); return
            }
        }
        val o = JSONObject().put("d", domain).put("t", System.currentTimeMillis()).put("n", 1).put("b", blocked)
        val out = JSONArray().put(o)
        for (i in 0 until minOf(arr.length(), MAX - 1)) out.put(arr.get(i))
        sp(ctx).edit().putString(LOG, out.toString()).apply()
    }

    fun note(msg: String) {}

    fun recent(ctx: Context, limit: Int): JSONObject {
        val arr = JSONArray(sp(ctx).getString(LOG, "[]"))
        val out = JSONArray()
        for (i in 0 until minOf(arr.length(), limit)) out.put(arr.get(i))
        return JSONObject().put("domains", out)
    }

    fun isBlocked(ctx: Context, domain: String): Boolean {
        val arr = JSONArray(sp(ctx).getString(BLOCK, "[]"))
        for (i in 0 until arr.length()) {
            val b = arr.getString(i)
            if (domain == b || domain.endsWith(".$b")) return true
        }
        return false
    }

    fun block(ctx: Context, domain: String): JSONObject {
        val arr = JSONArray(sp(ctx).getString(BLOCK, "[]"))
        var has = false
        for (i in 0 until arr.length()) if (arr.getString(i) == domain) has = true
        if (!has) arr.put(domain)
        sp(ctx).edit().putString(BLOCK, arr.toString()).apply()
        return JSONObject().put("blocked", domain)
    }

    fun unblock(ctx: Context, domain: String): JSONObject {
        val arr = JSONArray(sp(ctx).getString(BLOCK, "[]"))
        val out = JSONArray()
        for (i in 0 until arr.length()) if (arr.getString(i) != domain) out.put(arr.getString(i))
        sp(ctx).edit().putString(BLOCK, out.toString()).apply()
        return JSONObject().put("unblocked", domain)
    }

    fun listBlocked(ctx: Context): JSONObject =
        JSONObject().put("blocked", JSONArray(sp(ctx).getString(BLOCK, "[]")))
}
