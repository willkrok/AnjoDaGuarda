package br.anjo.guarda

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.widget.Toast
import java.util.Locale

/**
 * Fala em português do Brasil, com a voz mais natural disponível no celular (Google, sem internet).
 * falar(): conteúdo (traduções, avisos, resumos) — sempre fala.
 * orientar(): instruções ("toque em…") — só fala se a orientação por voz estiver ligada; senão mostra na tela.
 */
object Voz {
    private var tts: TextToSpeech? = null
    private var pronto = false
    private var pendente: String? = null
    private lateinit var app: Context
    private val ui = Handler(Looper.getMainLooper())
    private const val GOOGLE = "com.google.android.tts"

    /** Verdadeiro enquanto o celular está falando (o Ouvinte ignora o microfone nesse tempo). */
    @Volatile var falando = false
        private set

    private fun prefs() = app.getSharedPreferences("voz", Context.MODE_PRIVATE)

    var orientacaoLigada: Boolean
        get() = prefs().getBoolean("orientar", true)
        set(v) { prefs().edit().putBoolean("orientar", v).apply() }

    fun iniciar(ctx: Context) {
        if (tts != null) return
        app = ctx.applicationContext
        val temGoogle = runCatching { app.packageManager.getPackageInfo(GOOGLE, 0) }.isSuccess
        val aoIniciar = TextToSpeech.OnInitListener { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale("pt", "BR")
                escolherVoz()
                tts?.setSpeechRate(0.92f) // um pouco mais calmo, mais fácil de entender
                tts?.setPitch(1.0f)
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
        tts = if (temGoogle) TextToSpeech(app, aoIniciar, GOOGLE) else TextToSpeech(app, aoIniciar)
    }

    /** Vozes em português do Brasil que funcionam sem internet, da melhor para a pior. */
    fun vozes(): List<Voice> = runCatching {
        tts?.voices.orEmpty()
            .filter {
                it.locale.language == "pt" && it.locale.country.equals("BR", true) &&
                    !it.isNetworkConnectionRequired &&
                    TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features
            }
            .sortedWith(compareByDescending<Voice> { it.quality }.thenBy { it.name })
    }.getOrDefault(emptyList())

    private fun escolherVoz() {
        val lista = vozes()
        if (lista.isEmpty()) return
        val salva = prefs().getString("voz", null)
        tts?.voice = lista.firstOrNull { it.name == salva } ?: lista.first()
    }

    /** Passa para a próxima voz, guarda a escolha e fala um exemplo. Devolve "2 de 4". */
    fun proximaVoz(): String {
        val lista = vozes()
        if (lista.isEmpty()) {
            falar("Olá! Eu sou o seu Anjo da Guarda. Este celular só tem esta voz.")
            return "1 de 1"
        }
        val atual = lista.indexOfFirst { it.name == tts?.voice?.name }
        val nova = lista[(atual + 1) % lista.size]
        tts?.voice = nova
        prefs().edit().putString("voz", nova.name).apply()
        falar("Olá! Eu sou o seu Anjo da Guarda. Esta é a minha voz.")
        return "${lista.indexOf(nova) + 1} de ${lista.size}"
    }

    /** naFila = true espera a fala anterior terminar em vez de cortá-la. */
    fun falar(texto: String, naFila: Boolean = false) {
        if (!pronto) { pendente = texto; return }
        falando = true
        tts?.speak(texto, if (naFila) TextToSpeech.QUEUE_ADD else TextToSpeech.QUEUE_FLUSH, null, "anjo")
    }

    /** Instrução para a pessoa: fala se a orientação por voz estiver ligada; senão, mostra na tela. */
    fun orientar(texto: String) {
        if (!::app.isInitialized) return
        if (orientacaoLigada) falar(texto)
        else ui.post { Toast.makeText(app, texto, Toast.LENGTH_LONG).show() }
    }

    fun parar() { tts?.stop(); falando = false }
}
