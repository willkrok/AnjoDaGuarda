package br.anjo.guarda

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/** Fala em português do Brasil. Guarda a frase se o motor de voz ainda não estiver pronto. */
object Voz {
    private var tts: TextToSpeech? = null
    private var pronto = false
    private var pendente: String? = null

    /** Verdadeiro enquanto o celular está falando (o Ouvinte ignora o microfone nesse tempo). */
    @Volatile var falando = false
        private set

    fun iniciar(ctx: Context) {
        if (tts != null) return
        tts = TextToSpeech(ctx.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale("pt", "BR")
                tts?.setSpeechRate(0.9f)
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) { falando = true }
                    override fun onDone(id: String?) { falando = false }
                    @Deprecated("Deprecated in Java")
                    override fun onError(id: String?) { falando = false }
                })
                pronto = true
                pendente?.let { falar(it) }
                pendente = null
            }
        }
    }

    /** naFila = true espera a fala anterior terminar em vez de cortá-la. */
    fun falar(texto: String, naFila: Boolean = false) {
        if (!pronto) { pendente = texto; return }
        falando = true
        tts?.speak(texto, if (naFila) TextToSpeech.QUEUE_ADD else TextToSpeech.QUEUE_FLUSH, null, "anjo")
    }

    fun parar() { tts?.stop(); falando = false }
}
