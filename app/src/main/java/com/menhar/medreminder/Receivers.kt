package com.menhar.medreminder

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val id = i.getStringExtra("medId") ?: return
        val snooze = i.getBooleanExtra("snooze", false)
        val med = Store.med(c, id) ?: return
        if (!snooze) {
            Scheduler.scheduleDaily(c, med) // re-arm tomorrow first, so it never stops repeating
            if (!med.optBoolean("enabled", true) || !Store.settings(c).optBoolean("remind", true)) return
        }
        AlarmService.start(c, id, false, i.getIntExtra("rep", 0))
    }
}

object Actions {
    const val CLOSE = "com.menhar.medreminder.CLOSE"
    fun handle(c: Context, medId: String, type: String, test: Boolean) {
        Store.addEvent(c, medId, type, test)
        c.stopService(Intent(c, AlarmService::class.java))
        (c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(AlarmService.NOTIF_ID)
        if (type == "snooze" && !test) Scheduler.snooze(c, medId, Store.settings(c).optInt("snooze", 10))
        c.sendBroadcast(Intent(CLOSE).setPackage(c.packageName))
    }
}

class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val id = i.getStringExtra("medId") ?: return
        val type = when (i.action) {
            "STOP" -> "stopped"; "TAKEN" -> "taken"; "SNOOZE" -> "snooze"; else -> return
        }
        Actions.handle(c, id, type, i.getBooleanExtra("test", false))
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) { Scheduler.scheduleAll(c) }
}
