package com.kuro.museswitcher

import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Notebook Markdown global: satu catatan bersama semua akun, bisa
 * disisipkan ke kolom pesan akun mana pun dari dashboard.
 */
class NotebookActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Design.backgroundGradient()
            setPadding(dp(16f), dp(14f), dp(16f), dp(16f))
        }
        root.addView(Design.text(this, "‹  Kembali", 14f, Design.PRIMARY, Typeface.BOLD).apply {
            isClickable = true
            setPadding(0, 0, 0, dp(10f))
            setOnClickListener { finish() }
        })
        root.addView(Design.text(this, "Notebook", 20f, Design.TEXT_MAIN, Typeface.BOLD))
        root.addView(Design.text(this,
            "Catatan Markdown global untuk semua akun. Dari dashboard, tombol Catatan menyisipkan isi notebook ini ke kolom pesan akun yang sedang dibuka.",
            12.5f, Design.TEXT_SUB).apply { setPadding(0, dp(4f), 0, dp(12f)) })

        val editor = EditText(this).apply {
            hint = "# Catatan\n\nTulis di sini…"
            setText(FiturStore.getNotebook(this@NotebookActivity))
            setTextColor(Design.TEXT_MAIN)
            setHintTextColor(Design.TEXT_MUTED)
            textSize = 14f
            typeface = Typeface.MONOSPACE
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            gravity = Gravity.TOP or Gravity.START
            background = Design.rounded(this@NotebookActivity,
                Design.GLASS_FILL_STRONG, 18f, Design.GLASS_EDGE)
            setPadding(dp(16f), dp(14f), dp(16f), dp(14f))
        }
        root.addView(editor, LinearLayout.LayoutParams(-1, 0, 1f))

        root.addView(Design.centerText(this, "Simpan Notebook", 13.5f,
            android.graphics.Color.WHITE, Typeface.BOLD).apply {
            background = Design.primaryButton(this@NotebookActivity)
            setPadding(dp(18f), dp(12f), dp(18f), dp(12f))
            isClickable = true
            setOnClickListener {
                FiturStore.setNotebook(this@NotebookActivity, editor.text.toString())
                Toast.makeText(this@NotebookActivity, "Notebook tersimpan", Toast.LENGTH_SHORT).show()
                finish()
            }
            val p = LinearLayout.LayoutParams(-1, -2)
            p.topMargin = dp(12f)
            layoutParams = p
        })

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            root.setPadding(dp(16f), bars.top + dp(14f), dp(16f), bars.bottom + dp(16f))
            insets
        }
        setContentView(root)
    }

    private fun dp(v: Float) = Design.dp(this, v)
}
