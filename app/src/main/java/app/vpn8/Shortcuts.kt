package app.vpn8

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.net.VpnService
import android.os.Bundle

/** The one connect / disconnect action behind the widget button and the app-icon shortcut. */
object VpnToggle {
    fun toggle(ctx: Context) {
        SettingsStore.init(ctx)
        val st = Engine.status.value.phase
        when {
            st == Phase.STOPPING -> Unit
            // Core runs but the VPN interface is paused (Stop button in the app): bring it back.
            st == Phase.CONNECTED && Engine.paused.value -> TunnelService.resume(ctx)
            st != Phase.IDLE -> TunnelService.stop(ctx)
            else -> connect(ctx)
        }
    }

    private fun connect(ctx: Context) {
        // The VPN permission can only be granted from an activity: open the app once, then this works alone.
        if (SettingsStore.current.vpnMode && VpnService.prepare(ctx) != null) openApp(ctx)
        else runCatching { TunnelService.start(ctx) }.onFailure { openApp(ctx) }
    }

    private fun openApp(ctx: Context) {
        ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/**
 * Invisible activity: the widget button and the shortcut start it, it toggles the VPN and closes at once.
 * An activity (not a receiver) so Android lets it start the service and ask for the VPN permission.
 */
class ToggleActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        VpnToggle.toggle(this)
        finish()
    }

    companion object {
        const val ACTION = "app.vpn8.TOGGLE"
    }
}

/** Long-press on the app icon: one shortcut that reads Connect, Disconnect or Resume. */
object VpnShortcuts {
    @Volatile private var lastKey = ""

    fun update(ctx: Context) {
        if (android.os.Build.VERSION.SDK_INT < 25) return // dynamic shortcuts exist from Android 7.1
        val app = ctx.applicationContext
        SettingsStore.init(app)
        val phase = Engine.status.value.phase
        val paused = Engine.paused.value && phase == Phase.CONNECTED
        val (label, icon) = when {
            paused -> R.string.action_resume to R.drawable.ic_shortcut_connect
            phase == Phase.IDLE || phase == Phase.STOPPING -> R.string.action_connect to R.drawable.ic_shortcut_connect
            else -> R.string.disconnect to R.drawable.ic_shortcut_disconnect
        }
        val key = "$label/${SettingsStore.current.language}"
        if (key == lastKey) return // the system limits how often shortcuts may change
        val text = LocaleHelper.wrap(app).getString(label)
        val intent = Intent(app, ToggleActivity::class.java).setAction(ToggleActivity.ACTION)
        val info = ShortcutInfo.Builder(app, "toggle")
            .setShortLabel(text)
            .setLongLabel(text)
            .setIcon(Icon.createWithResource(app, icon))
            .setIntent(intent)
            .build()
        val done = runCatching { Compat.svc(app, ShortcutManager::class.java)?.setDynamicShortcuts(listOf(info)) }
        if (done.isSuccess) lastKey = key
    }
}
