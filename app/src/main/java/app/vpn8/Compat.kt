package app.vpn8

import android.app.PendingIntent
import android.content.Context
import android.content.res.Configuration
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import androidx.core.content.ContextCompat
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Small wrappers so the app also runs on Android 5.0 (API 21) and up. */
object Compat {
    fun immutable(): Int = if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0

    fun color(ctx: Context, id: Int): Int = ContextCompat.getColor(ctx, id)

    /** ConnectivityManager.activeNetwork exists from API 23; before that pick the connected non-VPN network. */
    @Suppress("DEPRECATION")
    fun activeNetwork(cm: ConnectivityManager): Network? {
        if (Build.VERSION.SDK_INT >= 23) return cm.activeNetwork
        return cm.allNetworks.firstOrNull { n ->
            cm.getNetworkInfo(n)?.isConnected == true &&
                cm.getNetworkCapabilities(n)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) == true
        }
    }

    /** registerDefaultNetworkCallback exists from API 24; before that listen to every real internet network. */
    fun registerDefault(cm: ConnectivityManager, cb: ConnectivityManager.NetworkCallback) {
        if (Build.VERSION.SDK_INT >= 24) {
            cm.registerDefaultNetworkCallback(cb)
        } else {
            val req = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                .build()
            cm.registerNetworkCallback(req, cb)
        }
    }

    /** Configuration.locales exists from API 24; before that use the single locale field. */
    @Suppress("DEPRECATION")
    fun primaryLocale(cfg: Configuration): Locale =
        (if (Build.VERSION.SDK_INT >= 24) cfg.locales[0] else cfg.locale) ?: Locale.getDefault()

    /** Process.isAlive is API 26; before that probe exitValue(), which throws while the process still runs. */
    fun isAlive(p: Process): Boolean {
        if (Build.VERSION.SDK_INT >= 26) return p.isAlive
        return try { p.exitValue(); false } catch (_: IllegalThreadStateException) { true }
    }

    /** Process.waitFor(timeout) is API 26; before that poll exitValue(). Returns true when the process has exited. */
    fun waitFor(p: Process, timeout: Long, unit: TimeUnit): Boolean {
        if (Build.VERSION.SDK_INT >= 26) return p.waitFor(timeout, unit)
        val deadline = System.nanoTime() + unit.toNanos(timeout)
        while (true) {
            if (!isAlive(p)) return true
            if (System.nanoTime() >= deadline) return false
            Thread.sleep(50)
        }
    }

    /** Process.destroyForcibly is API 26; before that destroy() already sends SIGKILL on Android. */
    fun destroyForcibly(p: Process) {
        if (Build.VERSION.SDK_INT >= 26) p.destroyForcibly() else p.destroy()
    }
}
