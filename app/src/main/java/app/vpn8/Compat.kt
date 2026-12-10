package app.vpn8

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Small helpers so the same code runs on Android 5.0 (API 21) up to the newest Android.
 * Everything newer than API 21 that the app used is wrapped here.
 */
object Compat {
    /** PendingIntent.FLAG_IMMUTABLE exists from API 23; older systems have no such flag. */
    val IMMUTABLE: Int get() = if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0

    fun <T : Any> svc(ctx: Context, cls: Class<T>): T? = androidx.core.content.ContextCompat.getSystemService(ctx, cls)

    fun color(ctx: Context, id: Int): Int = androidx.core.content.ContextCompat.getColor(ctx, id)

    /** Notification channels exist from API 26; before that this does nothing. */
    fun ensureChannel(ctx: Context, id: String, name: String, importance: Int) {
        if (Build.VERSION.SDK_INT < 26) return
        svc(ctx, NotificationManager::class.java)?.createNotificationChannel(NotificationChannel(id, name, importance))
    }

    // ------------------------------------------------------------------ processes (Process.isAlive/waitFor(timeout)/destroyForcibly are API 26)

    fun isAlive(p: Process): Boolean = try {
        p.exitValue()
        false
    } catch (_: IllegalThreadStateException) {
        true
    }

    /** true when the process has ended within [timeout]. */
    fun waitFor(p: Process, timeout: Long, unit: TimeUnit): Boolean {
        if (Build.VERSION.SDK_INT >= 26) return p.waitFor(timeout, unit)
        val end = System.nanoTime() + unit.toNanos(timeout)
        while (true) {
            if (!isAlive(p)) return true
            if (System.nanoTime() >= end) return false
            Thread.sleep(50) // InterruptedException goes to the caller, as with Process.waitFor
        }
    }

    fun destroyForcibly(p: Process) {
        if (Build.VERSION.SDK_INT >= 26) {
            p.destroyForcibly()
            return
        }
        // On Android 5-7 destroy() sends SIGKILL; the explicit kill below covers builds where it does not.
        p.destroy()
        runCatching {
            val f = p.javaClass.getDeclaredField("pid")
            f.isAccessible = true
            android.os.Process.killProcess(f.getInt(p))
        }
    }

    // ------------------------------------------------------------------ network (activeNetwork API 23, registerDefaultNetworkCallback API 24, Network.networkHandle API 23)

    fun activeNetwork(cm: ConnectivityManager): Network? {
        if (Build.VERSION.SDK_INT >= 23) return cm.activeNetwork
        @Suppress("DEPRECATION")
        val nets = cm.allNetworks
        return nets.firstOrNull { n ->
            @Suppress("DEPRECATION")
            val connected = cm.getNetworkInfo(n)?.isConnected == true
            connected && cm.getNetworkCapabilities(n)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) != false
        }
    }

    fun networkId(n: Network): Long =
        if (Build.VERSION.SDK_INT >= 23) n.networkHandle else (n.toString().toLongOrNull() ?: 0L)

    private val wrappers: MutableMap<ConnectivityManager.NetworkCallback, ConnectivityManager.NetworkCallback> =
        Collections.synchronizedMap(WeakHashMap())

    /**
     * Watches the default network. API 24+ has registerDefaultNetworkCallback. Before that a request for
     * every internet network is registered and filtered, so only the network the phone really uses
     * (the one of getActiveNetworkInfo) reaches [cb], as on newer systems.
     */
    fun registerDefaultNetworkCallback(cm: ConnectivityManager, cb: ConnectivityManager.NetworkCallback) {
        if (Build.VERSION.SDK_INT >= 24) {
            cm.registerDefaultNetworkCallback(cb)
            return
        }
        val w = DefaultOnly(cm, cb)
        val req = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        cm.registerNetworkCallback(req, w)
        wrappers[cb] = w
    }

    fun unregisterNetworkCallback(cm: ConnectivityManager, cb: ConnectivityManager.NetworkCallback) {
        val w = wrappers.remove(cb) ?: cb
        cm.unregisterNetworkCallback(w)
    }

    private class DefaultOnly(
        private val cm: ConnectivityManager,
        private val d: ConnectivityManager.NetworkCallback,
    ) : ConnectivityManager.NetworkCallback() {
        @Volatile private var current: Network? = null

        @Suppress("DEPRECATION")
        private fun isDefault(n: Network): Boolean {
            val type = cm.getNetworkInfo(n)?.type ?: return false
            return type == cm.activeNetworkInfo?.type
        }

        override fun onAvailable(network: Network) {
            if (!isDefault(network)) return
            current = network
            d.onAvailable(network)
        }

        override fun onLinkPropertiesChanged(network: Network, linkProperties: android.net.LinkProperties) {
            if (network == current || isDefault(network)) {
                current = network
                d.onLinkPropertiesChanged(network, linkProperties)
            }
        }

        override fun onLost(network: Network) {
            if (network != current) return
            current = null
            d.onLost(network)
        }
    }

    // ------------------------------------------------------------------ crypto (PBKDF2WithHmacSHA256 is API 26)

    fun pbkdf2Sha256(password: String, salt: ByteArray, rounds: Int, bits: Int): ByteArray {
        if (Build.VERSION.SDK_INT >= 26) {
            val spec = PBEKeySpec(password.toCharArray(), salt, rounds, bits)
            try {
                return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            } finally {
                spec.clearPassword()
            }
        }
        // Same function, written with HmacSHA256 (available on every Android), so backups open on any version.
        val pw = password.toByteArray(Charsets.UTF_8)
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(if (pw.isEmpty()) ByteArray(1) else pw, "HmacSHA256"))
        val hLen = mac.macLength
        val blocks = (bits / 8 + hLen - 1) / hLen
        val out = ByteArray(blocks * hLen)
        for (i in 1..blocks) {
            mac.update(salt)
            mac.update(byteArrayOf((i ushr 24).toByte(), (i ushr 16).toByte(), (i ushr 8).toByte(), i.toByte()))
            var u = mac.doFinal()
            val t = u.copyOf()
            for (r in 1 until rounds) {
                u = mac.doFinal(u)
                for (k in t.indices) t[k] = (t[k].toInt() xor u[k].toInt()).toByte()
            }
            System.arraycopy(t, 0, out, (i - 1) * hLen, hLen)
        }
        return out.copyOf(bits / 8)
    }
}
