package com.cctv.app

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = Ui.dp(this, 32)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(pad, pad, pad, pad)
        }
        root.addView(Ui.text(this, "Simple CCTV", 28f))

        val lp = { LinearLayout.LayoutParams(-1, -2).apply { topMargin = Ui.dp(this@MainActivity, 24) } }

        val cam = Ui.button(this, "Mode Kamera (HP 1)")
        cam.setOnClickListener { startActivity(Intent(this, CameraActivity::class.java)) }
        root.addView(cam, lp())

        val mon = Ui.button(this, "Mode Monitor (HP 2)")
        mon.setOnClickListener { startActivity(Intent(this, MonitorActivity::class.java)) }
        root.addView(mon, lp())

        setContentView(root)
    }
}
