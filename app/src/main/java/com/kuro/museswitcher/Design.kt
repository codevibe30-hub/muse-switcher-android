package com.kuro.museswitcher

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.util.TypedValue
import android.view.Gravity
import android.widget.TextView

/**
 * Bahasa desain v1.3.0 — pilihan Baginda Raja "2+3":
 * gabungan Diehao asli Liquid Glass terang (permukaan kaca tembus cahaya,
 * tepi specular putih, radius besar, panel melayang di atas latar ambient)
 * dengan palet desktop Muse Switcher asli "Warm Ivory Paper & Cobalt Ink"
 * (ivory #F9F8F5, sidebar #F2F0EA, kobalt #0064E0).
 * Satu model diterapkan penuh: semua panel = kaca ivory, semua tombol
 * sekunder = kapsul kaca, primer = kapsul gradasi kobalt, teks tinta
 * #14171F di atas ivory. Bukan sidebar gelap v1.2.0.
 */
object Design {
    // Palet desktop asli (ivory + kobalt)
    val CHROME_BG = Color.parseColor("#F9F8F5")
    val SIDEBAR_BG = Color.parseColor("#F2F0EA")
    val PANEL_BG = Color.parseColor("#F9F8F5")
    val PANEL_SUBTLE = Color.parseColor("#F7F5F0")
    val STAGE_BG = Color.parseColor("#FBFAF7")
    val BORDER = Color.parseColor("#E6E2D8")
    val BORDER_STRONG = Color.parseColor("#D5CFC3")
    val TEXT_MAIN = Color.parseColor("#14171F")
    val TEXT_SUB = Color.parseColor("#4B5565")
    val TEXT_MUTED = Color.parseColor("#848E9F")
    val PRIMARY = Color.parseColor("#0064E0")
    val PRIMARY_HOVER = Color.parseColor("#0051B8")
    val PRIMARY_SOFT = Color.argb(28, 0, 100, 224)
    val ONLINE = Color.parseColor("#0E9F6E")
    val ONLINE_SOFT = Color.argb(31, 14, 159, 110)
    val WARN = Color.parseColor("#C27803")
    val WARN_SOFT = Color.argb(31, 194, 120, 3)
    val DANGER = Color.parseColor("#D92D4B")
    val DANGER_SOFT = Color.argb(26, 217, 45, 75)
    val SEG_TRACK = Color.parseColor("#EAE7DF")

    // Kaca Liquid Glass terang: putih tembus cahaya di atas ivory,
    // tepi specular putih, garis dalam hangat sangat tipis.
    val GLASS_FILL = Color.argb(178, 255, 255, 255)        // putih 70%
    val GLASS_FILL_STRONG = Color.argb(222, 255, 255, 255) // putih 87%
    val GLASS_FILL_SOFT = Color.argb(120, 255, 255, 255)   // putih 47%
    val GLASS_EDGE = Color.argb(230, 255, 255, 255)        // specular
    val GLASS_CARD = GLASS_FILL
    val GLASS_STRONG = GLASS_FILL_STRONG
    val GLASS_BORDER = GLASS_EDGE
    val ITEM_BG = Color.argb(140, 255, 255, 255)
    val INNER_BORDER = Color.argb(90, 213, 207, 195)

    // Sidebar kaca terang (bukan gelap): teks tinta di atas kaca ivory.
    val SIDEBAR_ITEM = GLASS_FILL_STRONG
    val SIDEBAR_TEXT = TEXT_MAIN
    val SIDEBAR_MUTED = TEXT_MUTED
    val SIDEBAR_LINE = Color.argb(110, 213, 207, 195)

    fun dp(ctx: Context, v: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, ctx.resources.displayMetrics).toInt()

    /**
     * Latar ambient Liquid Glass di atas ivory desktop: sapuan kobalt
     * sangat pucat dari kiri-atas, ivory hangat di tengah, semburat
     * peach pucat di kanan-bawah — kaca di atasnya terbaca melayang.
     */
    fun backgroundGradient(): GradientDrawable = GradientDrawable(
        GradientDrawable.Orientation.TL_BR,
        intArrayOf(
            Color.parseColor("#DCE9FB"),
            Color.parseColor("#F2F0EA"),
            Color.parseColor("#F9F8F5"),
            Color.parseColor("#FBEEDD")
        )
    ).apply { shape = GradientDrawable.RECTANGLE }

    /**
     * Panel kaca: isi putih tembus cahaya, tepi specular putih 1dp,
     * kilau atas (lapisan putih memudar) supaya terasa kaca, bukan kartu
     * datar. Radius besar khas Liquid Glass.
     */
    fun glassCard(ctx: Context, radiusDp: Float = 22f, strong: Boolean = false): LayerDrawable {
        val r = dp(ctx, radiusDp).toFloat()
        val dasar = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = r
            setColor(if (strong) GLASS_FILL_STRONG else GLASS_FILL)
            setStroke(dp(ctx, 1f), GLASS_EDGE)
        }
        val kilau = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.argb(120, 255, 255, 255), Color.argb(0, 255, 255, 255))
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = r
        }
        return LayerDrawable(arrayOf(dasar, kilau))
    }

    /** Kapsul kaca Liquid Glass (tombol sekunder, segmented, chip). */
    fun pill(ctx: Context, fill: Int, stroke: Int? = null): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(ctx, 999f).toFloat()
            setColor(fill)
            setStroke(dp(ctx, 1f), stroke ?: GLASS_EDGE)
        }

    /** Tombol primer: kapsul gradasi kobalt desktop + tepi specular. */
    fun primaryButton(ctx: Context): GradientDrawable = GradientDrawable(
        GradientDrawable.Orientation.TL_BR,
        intArrayOf(Color.parseColor("#0059D6"), Color.parseColor("#1A7EFF"))
    ).apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(ctx, 999f).toFloat()
        setStroke(dp(ctx, 1f), Color.argb(140, 255, 255, 255))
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

    /** Badge status lembut desktop, kapsul penuh. */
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
