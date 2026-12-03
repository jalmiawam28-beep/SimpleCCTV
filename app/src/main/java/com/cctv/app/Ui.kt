package com.cctv.app

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.widget.Button
import android.widget.TextView

object Ui {
    fun dp(c: Context, v: Int) = (v * c.resources.displayMetrics.density).toInt()

    fun text(c: Context, s: String, size: Float = 16f): TextView = TextView(c).apply {
        text = s
        textSize = size
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
    }

    fun button(c: Context, s: String): Button = Button(c).apply {
        text = s
        isAllCaps = false
    }
}
