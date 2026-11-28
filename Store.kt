package com.menhar.medreminder

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.UUID

object Store {
    fun p(c: Context) = c.getSharedPreferences("mdr", Context.MODE_PRIVATE)

    fun meds(c: Context): JSONArray =
        try { JSONArray(p(c).getString("meds", "[]")) } catch (e: Exception) { JSONArray() }

    fun settings(c: Context): JSONObject =
        try { JSONObject(p(c).getString("settings", "{}")) } catch (e: Exception) { JSONObject() }

    fun med(c: Context, id: String): JSONObject? {
        val a = meds(c)
        for (i in 0 until a.length()) {
            val m = a.getJSONObject(i)
            if (m.optString("id") == id) return m
        }
        return null
    }

    @Synchronized
    fun addEvent(c: Context, medId: String, type: String, test: Boolean) {
        if (test) return
        val a = try { JSONArray(p(c).getString("events", "[]")) } catch (e: Exception) { JSONArray() }
        a.put(JSONObject().put("id", UUID.randomUUID().toString()).put("medId", medId)
            .put("type", type).put("ts", System.currentTimeMillis()))
        p(c).edit().putString("events", a.toString()).commit()
    }

    @Synchronized
    fun drain(c: Context): String {
        val s = p(c).getString("events", "[]") ?: "[]"
        p(c).edit().putString("events", "[]").commit()
        return s
    }
}

object Scheduler {
    private fun flags() = PendingIntent.FLAG_UPDATE_CURRENT or
        (if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0)

    private fun pi(c: Context, medId: String, snooze: Boolean, rep: Int = 0): PendingIntent {
        val i = Intent(c, AlarmReceiver::class.java)
            .setData(Uri.parse("mdr://alarm/${if (snooze) "s" else "d"}/$medId"))
            .putExtra("medId", medId).putExtra("snooze", snooze).putExtra("rep", rep)
        return PendingIntent.getBroadcast(c, (medId + snooze).hashCode(), i, flags())
    }

    fun nextTrigger(h: Int, m: Int): Long {
        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, h); cal.set(Calendar.MINUTE, m)
        cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
        if (cal.timeInMillis <= System.currentTimeMillis()) cal.add(Calendar.DAY_OF_YEAR, 1)
        return cal.timeInMillis
    }

    private fun setExact(c: Context, t: Long, p: PendingIntent) {
        val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val show = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), flags())
        am.setAlarmClock(AlarmManager.AlarmClockInfo(t, show), p) // exact, works in Doze
    }

    fun scheduleDaily(c: Context, med: JSONObject) {
        val id = med.optString("id")
        setExact(c, nextTrigger(med.optInt("hour"), med.optInt("minute")), pi(c, id, false))
    }

    fun snooze(c: Context, medId: String, minutes: Int, rep: Int = 0) {
        setExact(c, System.currentTimeMillis() + minutes * 60_000L, pi(c, medId, true, rep))
    }

    fun scheduleAll(c: Context) {
        val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val prefs = Store.p(c)
        val old = HashSet(prefs.getStringSet("sched_ids", emptySet()) ?: emptySet())
        old.forEach { am.cancel(pi(c, it, false)) }
        val ids = HashSet<String>()
        if (Store.settings(c).optBoolean("remind", true)) {
            val a = Store.meds(c)
            for (i in 0 until a.length()) {
                val m = a.getJSONObject(i)
                if (m.optBoolean("enabled", true)) { scheduleDaily(c, m); ids.add(m.optString("id")) }
            }
        }
        prefs.edit().putStringSet("sched_ids", ids).commit()
    }
}
