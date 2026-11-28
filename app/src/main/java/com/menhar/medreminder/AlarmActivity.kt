package com.menhar.medreminder

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.*

class AlarmActivity : Activity() {
    private val closer = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { finish() }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        @Suppress("DEPRECATION")
        window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
            WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
            WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD)
        val f = IntentFilter(Actions.CLOSE)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(closer, f, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(closer, f)
        build()
    }

    override fun onNewIntent(i: Intent) { super.onNewIntent(i); setIntent(i); build() }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun tv(t: String, size: Float, bold: Boolean = false) = TextView(this).apply {
        text = t; textSize = size; setTextColor(Color.WHITE); gravity = Gravity.CENTER
        if (bold) setTypeface(null, Typeface.BOLD)
    }

    private fun btn(t: String, color: Int, onClick: () -> Unit) = Button(this).apply {
        text = t; textSize = 18f; setTextColor(Color.WHITE); setBackgroundColor(color)
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(-1, dp(60)).apply { topMargin = dp(12) }
    }

    private fun build() {
        val id = intent.getStringExtra("medId") ?: run { finish(); return }
        val test = intent.getBooleanExtra("test", false)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#0B5D6B")); setPadding(dp(24), dp(24), dp(24), dp(24))
        }
        root.addView(tv("⏰ " + intent.getStringExtra("time"), 40f, true))
        root.addView(tv("TIME TO TAKE YOUR MEDICINE!", 22f, true))
        root.addView(tv("💊 " + intent.getStringExtra("name"), 34f, true).apply { setPadding(0, dp(24), 0, dp(4)) })
        val dos = intent.getStringExtra("dosage") ?: ""
        if (dos.isNotEmpty()) root.addView(tv(dos, 20f))
        if (test) root.addView(tv("(TEST ALARM)", 16f))

        root.addView(tv("SWIPE TO STOP ALARM →", 16f).apply { setPadding(0, dp(32), 0, dp(4)) })
        root.addView(SeekBar(this).apply {
            max = 100; progress = 0; thumbOffset = 0
            layoutParams = LinearLayout.LayoutParams(-1, dp(56))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) {}
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {
                    if ((s?.progress ?: 0) >= 90) Actions.handle(this@AlarmActivity, id, "stopped", test)
                    else s?.progress = 0
                }
            })
        })
        root.addView(btn("STOP ALARM", Color.parseColor("#E5484D")) { Actions.handle(this, id, "stopped", test) })
        root.addView(btn("MARK AS TAKEN", Color.parseColor("#22B573")) { Actions.handle(this, id, "taken", test) })
        root.addView(btn("SNOOZE", Color.parseColor("#2A8FD8")) { Actions.handle(this, id, "snooze", test) })
        setContentView(ScrollView(this).apply { setBackgroundColor(Color.parseColor("#0B5D6B")); isFillViewport = true; addView(root) })
    }

    override fun onDestroy() { try { unregisterReceiver(closer) } catch (e: Exception) {}; super.onDestroy() }
}
