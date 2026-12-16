package com.kuro.museswitcher

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.widget.TextView

/**
 * Token desain Diehao asli v0.8.0 (Liquid Glass, terang):
 * latar gradasi 155deg #EAEFFF -> #F5EFFF -> #EBF6FF, kartu kaca
 * rgba(255,255,255,0.62) radius 16, border kaca rgba(255,255,255,0.7),
 * teks #111827 / #64748B / #94A3B8, aksen primer #0064E0.
 */
object Design {
    val TEXT_MAIN = Color.parseColor("#111827")
    val TEXT_SUB = Color.parseColor("#64748B")
    val TEXT_MUTED = Color.parseColor("#94A3B8")
    val PRIMARY = Color.parseColor("#0064E0")
    val PRIMARY_HOVER = Color.parseColor("#0054BD")
    val DANGER = Color.parseColor("#EF4444")
    val GLASS_CARD = Color.argb(158, 255, 255, 255) // rgba(255,255,255,0.62)
    val GLASS_STRONG = Color.argb(184, 255, 255, 255) // rgba(255,255,255,0.72)
    val GLASS_BORDER = Color.argb(179, 255, 255, 255) // rgba(255,255,255,0.7)
    val ITEM_BG = Color.argb(10, 15, 23, 42) // rgba(15,23,42,0.04)
    val INNER_BORDER = Color.argb(20, 15, 23, 42) // rgba(15,23,42,0.08)

    fun dp(ctx: Context, v: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, ctx.resources.displayMetrics).toInt()

    fun backgroundGradient(): GradientDrawable = GradientDrawable(
        GradientDrawable.Orientation.TL_BR,
        intArrayOf(
            Color.parseColor("#EAEFFF"),
            Color.parseColor("#F5EFFF"),
            Color.parseColor("#EBF6FF")
        )
    )

    fun glassCard(ctx: Context, radiusDp: Float = 16f, strong: Boolean = false): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(ctx, radiusDp).toFloat()
            setColor(if (strong) GLASS_STRONG else GLASS_CARD)
            setStroke(dp(ctx, 1f), GLASS_BORDER)
        }

    fun pill(ctx: Context, fill: Int, stroke: Int? = null): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(ctx, 999f).toFloat()
            setColor(fill)
            if (stroke != null) setStroke(dp(ctx, 1f), stroke)
        }

    fun rounded(ctx: Context, fill: Int, radiusDp: Float, stroke: Int? = null): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(ctx, radiusDp).toFloat()
            setColor(fill)
            if (stroke != null) setStroke(dp(ctx, 1f), stroke)
        }

    fun text(
        ctx: Context,
        value: String,
        sizeSp: Float,
        color: Int,
        weight: Int = Typeface.NORMAL
    ): TextView = TextView(ctx).apply {
        text = value
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(color)
        typeface = Typeface.create(Typeface.DEFAULT, weight)
        includeFontPadding = false
    }

    fun centerText(ctx: Context, value: String, sizeSp: Float, color: Int, weight: Int): TextView =
        text(ctx, value, sizeSp, color, weight).apply { gravity = Gravity.CENTER }
}
