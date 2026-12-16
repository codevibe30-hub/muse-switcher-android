package com.kuro.museswitcher

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.widget.TextView

/**
 * Bahasa desain Muse Switcher desktop (lucaisgrowing/muse-switcher,
 * "Muse Atelier — Warm Ivory Paper & Cobalt Ink", src/renderer/styles.css):
 * chrome ivory #F9F8F5, sidebar #F2F0EA, kartu putih radius 14-16 border
 * hangat #E6E2D8, primer kobalt #0064E0 gradasi, segmented track #EAE7DF,
 * badge status lembut (online hijau, bekerja biru, menunggu oranye),
 * kotak kuota panel-subtle #F7F5F0 dengan bar gradasi biru.
 */
object Design {
    val CHROME_BG = Color.parseColor("#F9F8F5")
    val SIDEBAR_BG = Color.parseColor("#F2F0EA")
    val PANEL_BG = Color.WHITE
    val PANEL_SUBTLE = Color.parseColor("#F7F5F0")
    val STAGE_BG = Color.parseColor("#FBFAF7")
    val BORDER = Color.parseColor("#E6E2D8")
    val BORDER_STRONG = Color.parseColor("#D5CFC3")
    val TEXT_MAIN = Color.parseColor("#14171F")
    val TEXT_SUB = Color.parseColor("#4B5565")
    val TEXT_MUTED = Color.parseColor("#848E9F")
    val PRIMARY = Color.parseColor("#0064E0")
    val PRIMARY_HOVER = Color.parseColor("#0051B8")
    val PRIMARY_SOFT = Color.argb(24, 0, 100, 224)
    val ONLINE = Color.parseColor("#0E9F6E")
    val ONLINE_SOFT = Color.argb(31, 14, 159, 110)
    val WARN = Color.parseColor("#C27803")
    val WARN_SOFT = Color.argb(31, 194, 120, 3)
    val DANGER = Color.parseColor("#D92D4B")
    val DANGER_SOFT = Color.argb(26, 217, 45, 75)
    val SEG_TRACK = Color.parseColor("#EAE7DF")
    val GLASS_CARD = PANEL_BG
    val GLASS_STRONG = PANEL_BG
    val GLASS_BORDER = BORDER
    val ITEM_BG = PANEL_SUBTLE
    val INNER_BORDER = BORDER

    fun dp(ctx: Context, v: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, ctx.resources.displayMetrics).toInt()

    /** Latar ivory kertas desktop, bukan gradasi kaca. */
    fun backgroundGradient(): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        setColor(SIDEBAR_BG)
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
            cornerRadius = dp(ctx, 9f).toFloat()
            setColor(fill)
            if (stroke != null) setStroke(dp(ctx, 1f), stroke)
        }

    /** Tombol primer gradasi kobalt desktop. */
    fun primaryButton(ctx: Context): GradientDrawable = GradientDrawable(
        GradientDrawable.Orientation.TL_BR,
        intArrayOf(Color.parseColor("#0059D6"), Color.parseColor("#1A7EFF"))
    ).apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(ctx, 9f).toFloat()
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
