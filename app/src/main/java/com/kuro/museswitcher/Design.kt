package com.kuro.museswitcher

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.widget.TextView

/**
 * Bahasa desain v1.2.0 (prinsip UI/UX Pro Max + anti AI slop):
 * sidebar tinta gelap ramping, konten netral terang, satu warna aksen
 * biru solid tanpa gradien, tanpa emoji, radius kecil konsisten 8-12,
 * hierarki teks jelas, spacing kelipatan 4. Bukan desain Isolat Web.
 */
object Design {
    val CHROME_BG = Color.parseColor("#FFFFFF")
    val SIDEBAR_BG = Color.parseColor("#111318")
    val PANEL_BG = Color.WHITE
    val PANEL_SUBTLE = Color.parseColor("#F4F5F7")
    val STAGE_BG = Color.parseColor("#FFFFFF")
    val BORDER = Color.parseColor("#E3E6EB")
    val BORDER_STRONG = Color.parseColor("#C9CFD8")
    val TEXT_MAIN = Color.parseColor("#171A21")
    val TEXT_SUB = Color.parseColor("#5B6472")
    val TEXT_MUTED = Color.parseColor("#8A93A3")
    val PRIMARY = Color.parseColor("#2563EB")
    val PRIMARY_HOVER = Color.parseColor("#1D4ED8")
    val PRIMARY_SOFT = Color.argb(24, 37, 99, 235)
    val ONLINE = Color.parseColor("#0E9F6E")
    val ONLINE_SOFT = Color.argb(31, 14, 159, 110)
    val WARN = Color.parseColor("#C27803")
    val WARN_SOFT = Color.argb(31, 194, 120, 3)
    val DANGER = Color.parseColor("#D92D4B")
    val DANGER_SOFT = Color.argb(26, 217, 45, 75)
    val SEG_TRACK = Color.parseColor("#EEF0F3")
    val GLASS_CARD = PANEL_BG
    val GLASS_STRONG = PANEL_BG
    val GLASS_BORDER = BORDER
    val ITEM_BG = PANEL_SUBTLE
    val INNER_BORDER = BORDER
    val SIDEBAR_ITEM = Color.parseColor("#1E222B")
    val SIDEBAR_TEXT = Color.parseColor("#E8EAEE")
    val SIDEBAR_MUTED = Color.parseColor("#9AA3B2")
    val SIDEBAR_LINE = Color.parseColor("#262B35")

    fun dp(ctx: Context, v: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, ctx.resources.displayMetrics).toInt()

    /** Latar netral solid, tanpa gradien. */
    fun backgroundGradient(): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        setColor(PANEL_SUBTLE)
    }

    fun glassCard(ctx: Context, radiusDp: Float = 16f, strong: Boolean = false): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(ctx, radiusDp).toFloat()
            setColor(if (strong) CHROME_BG else PANEL_BG)
            setStroke(dp(ctx, 1f), BORDER)
        }

    /** Tombol desktop: radius 9, bukan kapsul penuh. */
    fun pill(ctx: Context, fill: Int, stroke: Int? = null): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(ctx, 8f).toFloat()
            setColor(fill)
            if (stroke != null) setStroke(dp(ctx, 1f), stroke)
        }

    /** Tombol primer biru solid, tanpa gradien. */
    fun primaryButton(ctx: Context): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(ctx, 8f).toFloat()
        setColor(PRIMARY)
    }

    fun rounded(ctx: Context, fill: Int, radiusDp: Float, stroke: Int? = null): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(ctx, radiusDp).toFloat()
            setColor(fill)
            if (stroke != null) setStroke(dp(ctx, 1f), stroke)
        }

    fun lingkaran(fill: Int, stroke: Int? = null): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(fill)
            if (stroke != null) setStroke(2, stroke)
        }

    /** Badge status desktop: lembut, radius penuh, teks kecil tebal. */
    fun badge(ctx: Context, teks: String, warnaTeks: Int, warnaLatar: Int): TextView =
        centerText(ctx, teks, 10.5f, warnaTeks, Typeface.BOLD).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(ctx, 999f).toFloat()
                setColor(warnaLatar)
            }
            setPadding(dp(ctx, 8f), dp(ctx, 3f), dp(ctx, 8f), dp(ctx, 3f))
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

    fun centerText(ctx: Context, value: String, sizeSp: Float, color: Int, weight: Int = Typeface.NORMAL): TextView =
        text(ctx, value, sizeSp, color, weight).apply { gravity = Gravity.CENTER }
}
