package dev.ethan.notecard.home

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.os.Bundle
import android.widget.Toast

/** NoteCard Home was just updated: back up the layout before the new version reads it. */
class UpgradeReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        try {
            val (code, name) = Home.versionOf(c)
            Store(c.applicationContext).backupForVersion(code, name)
        } catch (e: Exception) { /* Home.init will try again on start */ }
    }
}

/**
 * An app asks to put a shortcut on the home screen (a browser's "Add to home screen", a contact,
 * a playlist…). Android shows its own confirmation first; this accepts it and adds the icon.
 * Widget requests come in milestone 1.5.
 */
class PinShortcutActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Home.init(this)
        val ok = Guard.guard("pin request", false) {
            val la = getSystemService(LauncherApps::class.java)
            val req = la.getPinItemRequest(intent)
            if (req == null || !req.isValid || req.requestType != LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT) return@guard false
            val s = req.shortcutInfo ?: return@guard false
            if (!req.accept()) return@guard false
            val user = Home.catalog.serialOf(s.userHandle)
            Home.layout.addShortcut(s.`package`, s.id, user, (s.shortLabel ?: s.longLabel ?: "Shortcut").toString())
            Home.changed()
            true
        }
        Toast.makeText(this, if (ok) "Added to home" else "Couldn't add that to the home screen", Toast.LENGTH_SHORT).show()
        finish()
    }
}
