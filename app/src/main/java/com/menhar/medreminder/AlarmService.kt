package com.menhar.medreminder

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.*
import org.json.JSONObject
import java.io.File

class AlarmService : Service() {
    companion object {
        const val NOTIF_ID = 1001
        const val CHANNEL = "med_alarm"
        fun start(c: Context, medId: String, test: Boolean, rep: Int) {
            val i = Intent(c, AlarmService::class.java).putExtra("medId", medId)
                .putExtra("test", test).putExtra("rep", rep)
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i) else c.startService(i)
        }
        fun fmt(h: Int, m: Int) = String.format("%d:%02d %s", (h + 11) % 12 + 1, m, if (h < 12) "AM" else "PM")
    }

    private var mp: MediaPlayer? = null
    private var wl: PowerManager.WakeLock? = null
    private val handler = Handler(Looper.getMainLooper())
    private var medId = ""; private var test = false; private var rep = 0

    override fun onBind(i: Intent?): IBinder? = null

    private fun flags() = PendingIntent.FLAG_UPDATE_CURRENT or
        (if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0)

    private fun action(act: String, code: Int): PendingIntent {
        val i = Intent(this, ActionReceiver::class.java).setAction(act)
            .putExtra("medId", medId).putExtra("test", test)
        return PendingIntent.getBroadcast(this, code, i, flags())
    }

    override fun onStartCommand(i: Intent?, f: Int, s: Int): Int {
        medId = i?.getStringExtra("medId") ?: run { stopSelf(); return START_NOT_STICKY }
        test = i.getBooleanExtra("test", false); rep = i.getIntExtra("rep", 0)
        val med = Store.med(this, medId)
        val name = med?.optString("name", "MEDICINE") ?: "MEDICINE"
        val dosage = med?.optString("dosage", "") ?: ""
        val time = if (med != null) fmt(med.optInt("hour"), med.optInt("minute")) else ""

        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            val ch = NotificationChannel(CHANNEL, "Medicine alarms", NotificationManager.IMPORTANCE_HIGH)
            ch.setSound(null, null); ch.enableVibration(true)
            ch.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            nm.createNotificationChannel(ch)
        }
        val ai = Intent(this, AlarmActivity::class.java).putExtra("medId", medId).putExtra("test", test)
            .putExtra("name", name).putExtra("dosage", dosage).putExtra("time", time)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val full = PendingIntent.getActivity(this, 20, ai, flags())

        val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else Notification.Builder(this)
        b.setSmallIcon(R.drawable.ic_pill)
            .setContentTitle("⏰ $time – TIME TO TAKE YOUR MEDICINE!")
            .setContentText("💊 $name" + if (dosage.isNotEmpty()) " — $dosage" else "")
            .setStyle(Notification.BigTextStyle().bigText("💊 $name\n${if (dosage.isNotEmpty()) "Dosage: $dosage\n" else ""}It is time for your scheduled medicine."))
            .setCategory(Notification.CATEGORY_ALARM).setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true).setAutoCancel(false)
            .setContentIntent(full).setFullScreenIntent(full, true)
            .setDeleteIntent(action("STOP", 11))
            .addAction(0, "STOP ALARM", action("STOP", 11))
            .addAction(0, "MARK AS TAKEN", action("TAKEN", 12))
            .addAction(0, "SNOOZE", action("SNOOZE", 13))
        if (Build.VERSION.SDK_INT < 26) b.setPriority(Notification.PRIORITY_MAX)
        val n = b.build()
        if (Build.VERSION.SDK_INT >= 29)
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        else startForeground(NOTIF_ID, n)

        wl = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "mdr:alarm").also { it.acquire(4 * 60_000L) }
        play(med)
        if (MainActivity.visible) startActivity(ai) // app in foreground -> show alarm screen right away

        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({
            // Nobody responded: stop sound, optionally repeat (max 3 times)
            val repeat = Store.settings(this).optInt("repeat", 0)
            if (!test && repeat > 0 && rep < 3) Scheduler.snooze(this, medId, repeat, rep + 1)
            stopSelf()
        }, 3 * 60_000L)
        return START_NOT_STICKY
    }

    private fun play(med: JSONObject?) {
        stopPlayer()
        val st = Store.settings(this)
        val vol = st.optInt("volume", 100).coerceIn(0, 100) / 100f
        if (st.optBoolean("soundOn", true)) {
            var path = med?.optString("sound", "") ?: ""
            if (path.isEmpty() || !File(path).exists()) path = st.optString("defaultSound", "")
            if (path.isNotEmpty() && File(path).exists() && tryPlay(path, null, vol)) { /* custom sound */ }
            else {
                val def = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                    ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                tryPlay(null, def, vol)
            }
        }
        val v = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
        @Suppress("DEPRECATION") v.vibrate(longArrayOf(0, 700, 500), 0)
    }

    private fun tryPlay(path: String?, uri: Uri?, vol: Float): Boolean {
        val p = MediaPlayer()
        return try {
            p.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            if (path != null) p.setDataSource(path) else p.setDataSource(this, uri!!)
            p.isLooping = true; p.setVolume(vol, vol); p.prepare(); p.start(); mp = p; true
        } catch (e: Exception) { try { p.release() } catch (_: Exception) {}; false }
    }

    private fun stopPlayer() {
        try { mp?.stop() } catch (e: Exception) {}
        try { mp?.release() } catch (e: Exception) {}
        mp = null
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        stopPlayer()
        (getSystemService(Context.VIBRATOR_SERVICE) as Vibrator).cancel()
        try { if (wl?.isHeld == true) wl?.release() } catch (e: Exception) {}
        super.onDestroy()
    }
}
