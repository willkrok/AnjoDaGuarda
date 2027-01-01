package br.anjo.guarda

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

/** Fala em português do Brasil. Guarda a frase se o motor de voz ainda não estiver pronto. */
object Voz {
    private var tts: TextToSpeech? = null
    private var pronto = false
    private var pendente: String? = null

    fun iniciar(ctx: Context) {
        if (tts != null) return
        tts = TextToSpeech(ctx.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale("pt", "BR")
                tts?.setSpeechRate(0.9f)
                pronto = true
                pendente?.let { falar(it) }
                pendente = null
            }
        }
    }

    fun falar(texto: String) {
        if (!pronto) { pendente = texto; return }
        tts?.speak(texto, TextToSpeech.QUEUE_FLUSH, null, "anjo")
    }

    fun parar() { tts?.stop() }
}
