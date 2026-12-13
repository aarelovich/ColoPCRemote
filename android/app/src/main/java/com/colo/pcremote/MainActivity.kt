package com.colo.pcremote

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {

    private lateinit var conn: Connection
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        conn = Connection { connected, host -> runOnUiThread { showState(connected, host) } }

        val trackpad = TrackpadView(this, conn)
        status = TextView(this).apply {
            gravity = Gravity.CENTER
            textSize = 24f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.argb(220, 20, 20, 24))
            isClickable = true // blocks the trackpad while connecting
        }
        val trackpadArea = FrameLayout(this).apply {
            addView(trackpad, FrameLayout.LayoutParams(-1, -1))
            addView(status, FrameLayout.LayoutParams(-1, -1))
        }
        val keyboardBar = KeyboardBar(this, conn)
        val barHeight = (64 * resources.displayMetrics.density).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            addView(trackpadArea, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(keyboardBar, LinearLayout.LayoutParams(-1, barHeight))
        }

        // Keep content clear of the status/navigation bars and the on-screen keyboard.
        root.setOnApplyWindowInsetsListener { v, insets ->
            val types = WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or
                WindowInsets.Type.ime()
            val i = insets.getInsets(types)
            v.setPadding(i.left, i.top, i.right, i.bottom)
            keyboardBar.keyboardVisible = insets.isVisible(WindowInsets.Type.ime())
            WindowInsets.CONSUMED
        }

        setContentView(root)
        showState(false, null)
        conn.start()
    }

    private fun showState(connected: Boolean, host: String?) {
        if (connected) {
            status.visibility = View.GONE
        } else {
            status.text = "Connecting to PC…"
            status.visibility = View.VISIBLE
        }
    }

    override fun onDestroy() {
        conn.stop()
        super.onDestroy()
    }
}
