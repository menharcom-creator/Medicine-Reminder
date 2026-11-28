package com.menhar.medreminder

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.OpenableColumns
import android.provider.Settings
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import org.json.JSONObject
import java.io.File

class MainActivity : Activity() {
    private lateinit var web: WebView
    private var player: MediaPlayer? = null
    private var replaceId = ""
    private var backupText = ""

    companion object { @Volatile var visible = false }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        web = WebView(this)
        setContentView(web)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.webChromeClient = WebChromeClient()
        web.addJavascriptInterface(Bridge(), "Native")
        web.loadUrl("file:///android_asset/index.html")
    }

    private fun js(code: String) = runOnUiThread { web.evaluateJavascript(code, null) }

    override fun onResume() {
        super.onResume(); visible = true
        js("window.onNativeResume&&onNativeResume()")
    }
    override fun onPause() { visible = false; stopPreview(); super.onPause() }
    @Deprecated("") override fun onBackPressed() { moveTaskToBack(true) }

    private fun stopPreview() {
        try { player?.stop() } catch (e: Exception) {}
        try { player?.release() } catch (e: Exception) {}
        player = null
    }

    @Deprecated("")
    override fun onActivityResult(rc: Int, res: Int, d: Intent?) {
        super.onActivityResult(rc, res, d)
        val uri = d?.data
        if (res != RESULT_OK || uri == null) return
        Thread {
            try {
                when (rc) {
                    1 -> importSound(uri)
                    2 -> { contentResolver.openOutputStream(uri)?.use { it.write(backupText.toByteArray()) }
                           js("window.toast&&toast('Backup saved')") }
                    3 -> { val t = contentResolver.openInputStream(uri)?.bufferedReader()?.readText() ?: ""
                           js("window.onRestore&&onRestore(${JSONObject.quote(t)})") }
                }
            } catch (e: Exception) { js("window.toast&&toast('File error')") }
        }.start()
    }

    private fun importSound(uri: Uri) {
        var name = "sound"
        contentResolver.query(uri, null, null, null, null)?.use {
            if (it.moveToFirst()) { val i = it.getColumnIndex(OpenableColumns.DISPLAY_NAME); if (i >= 0) name = it.getString(i) }
        }
        val ext = if (name.contains('.')) name.substringAfterLast('.').lowercase() else "mp3"
        val dir = File(filesDir, "sounds"); dir.mkdirs()
        val f = File(dir, "${System.currentTimeMillis()}.$ext")
        contentResolver.openInputStream(uri)!!.use { i -> f.outputStream().use { o -> i.copyTo(o) } }
        var dur = 0L
        try {
            val r = MediaMetadataRetriever(); r.setDataSource(f.absolutePath)
            dur = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong() ?: 0L; r.release()
        } catch (e: Exception) {}
        val o = JSONObject().put("replaceId", replaceId).put("name", name.substringBeforeLast('.'))
            .put("format", ext.uppercase()).put("duration", dur).put("path", f.absolutePath)
        js("window.onSoundImported(${JSONObject.quote(o.toString())})")
    }

    inner class Bridge {
        private val ctx get() = this@MainActivity

        @JavascriptInterface fun loadState(): String = Store.p(ctx).getString("state", "") ?: ""

        @JavascriptInterface fun saveState(full: String, nat: String) {
            val o = JSONObject(nat)
            Store.p(ctx).edit().putString("state", full)
                .putString("meds", o.getJSONArray("meds").toString())
                .putString("settings", o.getJSONObject("settings").toString()).commit()
            Scheduler.scheduleAll(ctx)
        }

        @JavascriptInterface fun drainEvents(): String = Store.drain(ctx)

        @JavascriptInterface fun pickSound(rid: String) {
            replaceId = rid
            runOnUiThread {
                val i = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("audio/*")
                startActivityForResult(i, 1)
            }
        }

        @JavascriptInterface fun playSound(path: String) = runOnUiThread {
            stopPreview()
            try {
                val p = MediaPlayer(); p.setDataSource(path)
                p.setOnCompletionListener { stopPreview(); js("window.onPreviewDone&&onPreviewDone()") }
                p.prepare(); p.start(); player = p
            } catch (e: Exception) { js("window.onPreviewDone&&onPreviewDone();window.toast&&toast('Cannot play file')") }
        }
        @JavascriptInterface fun pauseSound() = runOnUiThread { try { if (player?.isPlaying == true) player?.pause() } catch (e: Exception) {} }
        @JavascriptInterface fun resumeSound() = runOnUiThread { try { player?.start() } catch (e: Exception) {} }
        @JavascriptInterface fun stopSound() = runOnUiThread { stopPreview() }
        @JavascriptInterface fun deleteFile(path: String) { try { File(path).delete() } catch (e: Exception) {} }

        @JavascriptInterface fun testAlarm(medId: String) { AlarmService.start(ctx, medId, true, 0) }

        @JavascriptInterface fun perms(): String {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val notif = if (Build.VERSION.SDK_INT >= 33) checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
                        else if (Build.VERSION.SDK_INT >= 24) nm.areNotificationsEnabled() else true
            val fs = if (Build.VERSION.SDK_INT >= 34) nm.canUseFullScreenIntent() else true
            val bat = if (Build.VERSION.SDK_INT >= 23) (getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(packageName) else true
            return JSONObject().put("notif", notif).put("fs", fs).put("bat", bat).toString()
        }
        @JavascriptInterface fun requestPerms() = runOnUiThread {
            if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 9)
            else openNotifSettings()
        }
        @JavascriptInterface fun openNotifSettings() = runOnUiThread {
            val i = if (Build.VERSION.SDK_INT >= 26) Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                    else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
            startActivity(i)
        }
        @JavascriptInterface fun openFullScreenSettings() = runOnUiThread {
            if (Build.VERSION.SDK_INT >= 34) startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:$packageName")))
        }
        @JavascriptInterface fun openBatterySettings() = runOnUiThread {
            try {
                if (Build.VERSION.SDK_INT >= 23) startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
            } catch (e: Exception) { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }
        }

        @JavascriptInterface fun saveBackup(text: String) = runOnUiThread {
            backupText = text
            val i = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/json").putExtra(Intent.EXTRA_TITLE, "medicine-reminder-backup.json")
            startActivityForResult(i, 2)
        }
        @JavascriptInterface fun openBackup() = runOnUiThread {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 3)
        }
    }
}
