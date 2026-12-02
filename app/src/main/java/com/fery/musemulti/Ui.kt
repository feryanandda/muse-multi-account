package com.fery.musemulti

import android.content.Context
import android.graphics.drawable.GradientDrawable

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

fun roundRect(color: Int, radiusPx: Float, strokeColor: Int = 0, strokePx: Int = 0): GradientDrawable =
    GradientDrawable().apply {
        setColor(color)
        cornerRadius = radiusPx
        if (strokePx > 0) setStroke(strokePx, strokeColor)
    }

object Palette {
    val BG = 0xFF0B0B14.toInt()
    val CARD = 0xFF171724.toInt()
    val TEXT = 0xFFFFFFFF.toInt()
    val MUTED = 0xFF9A9AB0.toInt()
    val ACCENT = 0xFF8B5CF6.toInt()

    private val avatars = intArrayOf(
        0xFF8B5CF6.toInt(), 0xFF3B82F6.toInt(), 0xFFF97316.toInt(), 0xFF10B981.toInt(), 0xFFEC4899.toInt(),
        0xFFEAB308.toInt(), 0xFF06B6D4.toInt(), 0xFFEF4444.toInt(), 0xFF84CC16.toInt(), 0xFF6366F1.toInt()
    )

    fun forSlot(slot: Int): Int = avatars[slot % avatars.size]
}
