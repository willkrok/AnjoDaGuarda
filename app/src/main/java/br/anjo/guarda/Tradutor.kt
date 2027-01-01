package br.anjo.guarda

import android.content.Context
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions

/** Tradução inglês -> português no próprio celular (Google ML Kit, funciona sem internet depois de baixar). */
object Tradutor {
    private val tradutor: Translator by lazy {
        Translation.getClient(
            TranslatorOptions.Builder()
                .setSourceLanguage(TranslateLanguage.ENGLISH)
                .setTargetLanguage(TranslateLanguage.PORTUGUESE)
                .build()
        )
    }

    private fun prefs(c: Context) = c.getSharedPreferences("tradutor", Context.MODE_PRIVATE)

    /** Marca salva depois que o download deu certo (o ML Kit só responde isso de forma assíncrona). */
    fun pronto(c: Context) = prefs(c).getBoolean("pronto", false)

    fun baixar(c: Context, fim: (Boolean) -> Unit) {
        tradutor.downloadModelIfNeeded()
            .addOnSuccessListener { prefs(c).edit().putBoolean("pronto", true).apply(); fim(true) }
            .addOnFailureListener { fim(false) }
    }

    /** Devolve a tradução na thread principal; se falhar, devolve null. */
    fun traduzir(texto: String, pronto: (String?) -> Unit) {
        tradutor.translate(texto)
            .addOnSuccessListener { pronto(it) }
            .addOnFailureListener { pronto(null) }
    }
}
