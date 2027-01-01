package br.anjo.guarda

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton

/** Peças de tela grandes e simples, pensadas para quem enxerga pouco ou tem pouca prática. */
object Ui {
    fun dp(ctx: Context, v: Int) = (v * ctx.resources.displayMetrics.density).toInt()

    fun texto(ctx: Context, s: String, sp: Float, negrito: Boolean = false, centro: Boolean = true) =
        TextView(ctx).apply {
            text = s
            textSize = sp
            setTextColor(ContextCompat.getColor(ctx, R.color.texto))
            if (negrito) setTypeface(typeface, Typeface.BOLD)
            if (centro) gravity = Gravity.CENTER
            setLineSpacing(0f, 1.15f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(ctx, 12) }
        }

    fun botao(ctx: Context, s: String, cor: Int = R.color.azul, acao: (MaterialButton) -> Unit) =
        MaterialButton(ctx).apply {
            text = s
            textSize = 24f
            isAllCaps = false
            cornerRadius = dp(ctx, 20)
            backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(ctx, cor))
            setTextColor(0xFFFFFFFF.toInt())
            minHeight = dp(ctx, 76)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(ctx, 14) }
            setOnClickListener { acao(this) }
        }
}
