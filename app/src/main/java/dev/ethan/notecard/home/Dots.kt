package dev.ethan.notecard.home

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Notification dots: a dot on an app's icon (in the theme's accent) while it has notifications
 * that ask for a badge. Optional: it needs notification access, which you turn on in Home
 * settings. Only which apps have notifications is kept, in memory; never what they say.
 */
object Dots {
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var withDots: Set<String> = emptySet()
    /** Called on the main thread when the set of apps with dots changes. */
    var onChange: (() -> Unit)? = null

    /** "pkg/userSerial" for the app. */
    fun has(pkg: String, user: Long): Boolean = "$pkg/$user" in withDots

    internal fun set(keys: Set<String>) {
        if (keys == withDots) return
        withDots = keys
        main.post { onChange?.invoke() }
    }

    fun component(c: Context) = ComponentName(c, DotsService::class.java)

    /** Whether you've given NoteCard Home notification access. */
    fun allowed(c: Context): Boolean = try {
        Settings.Secure.getString(c.contentResolver, "enabled_notification_listeners")?.contains(component(c).flattenToString()) == true
    } catch (e: Exception) { false }

    /** Opens the notification access page for NoteCard Home. */
    fun openAccess(c: Context) {
        val i = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
            .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component(c).flattenToString())
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try { c.startActivity(i) } catch (e: Exception) {
            try { c.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) { }
        }
    }
}

class DotsService : NotificationListenerService() {
    override fun onListenerConnected() = update()
    override fun onListenerDisconnected() = Dots.set(emptySet())
    override fun onNotificationPosted(sbn: StatusBarNotification?) = update()
    override fun onNotificationRemoved(sbn: StatusBarNotification?) = update()
    override fun onNotificationRankingUpdate(rankingMap: RankingMap?) = update()

    private fun update() {
        val list = try { activeNotifications } catch (e: Exception) { null } ?: return
        val ranking = try { currentRanking } catch (e: Exception) { null }
        val r = Ranking()
        val me = Process.myUserHandle()
        val um = getSystemService(android.os.UserManager::class.java)
        val keys = HashSet<String>()
        for (n in list) {
            if ((n.notification.flags and android.app.Notification.FLAG_GROUP_SUMMARY) != 0) continue
            if (ranking != null && ranking.getRanking(n.key, r) && !r.canShowBadge()) continue
            val user = if (n.user == me) 0L else try { um.getSerialNumberForUser(n.user) } catch (e: Exception) { 0L }
            keys.add("${n.packageName}/$user")
        }
        Dots.set(keys)
    }
}
