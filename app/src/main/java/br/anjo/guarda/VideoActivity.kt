package br.anjo.guarda

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat

/**
 * Analisa um vídeo (ou áudio) do celular: recebido por "Compartilhar" ou escolhido na lista.
 * Mostra a nota 🟢🟡🔴, os trechos com aviso e o minuto de cada um, e tudo o que foi dito traduzido.
 */
class VideoActivity : AppCompatActivity() {

    companion object {
        private const val MAX_SEGUNDOS = 60 // vídeos longos: analisa só o primeiro minuto
        private const val PEDACO = 30 * 16000      // o Whisper trabalha em pedaços de 30 s
    }

    private data class Fala(val ms: Long, val en: String, var pt: String? = null, val achados: List<Achado>)

    private lateinit var corpo: LinearLayout
    private lateinit var status: TextView
    private lateinit var barra: ProgressBar
    private var rodando = false

    private val escolher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) analisar(uri) else finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Voz.iniciar(this)
        val m = Ui.dp(this, 20)
        corpo = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(m, m, m, m)
        }
        setContentView(ScrollView(this).apply { addView(corpo) })
        if (savedInstanceState != null) return

        if (!Modelo.pronto(this) || !Tradutor.pronto(this)) {
            corpo.addView(Ui.texto(this, "Falta baixar o cérebro do Anjo.\nAbra o Anjo da Guarda e toque em PERMITIR no passo de baixar.", 24f))
            corpo.addView(Ui.botao(this, "⬅  Voltar") { finish() })
            Voz.orientar("Falta baixar o cérebro do Anjo. Abra o aplicativo primeiro.")
            return
        }
        val uri: Uri? = when (intent?.action) {
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            Intent.ACTION_VIEW -> intent.data
            else -> null
        }
        if (uri != null) analisar(uri)
        else {
            Voz.orientar("Escolha o vídeo que você quer que o Anjo veja.")
            escolher.launch("video/*")
        }
    }

    private fun analisar(uri: Uri) {
        if (rodando) return
        rodando = true
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        corpo.removeAllViews()
        corpo.addView(Ui.texto(this, "🎬", 64f))
        status = Ui.texto(this, "Abrindo o vídeo…", 24f, negrito = true).also { corpo.addView(it) }
        barra = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this@VideoActivity, 24))
                .apply { topMargin = Ui.dp(this@VideoActivity, 16) }
        }
        corpo.addView(barra)
        corpo.addView(Ui.texto(this, "Pode deixar o celular parado. Isso leva um pouco.", 20f))
        Voz.orientar("Vou ver o vídeo. Espere um pouco.")

        Thread {
            // 1) tira o áudio (0–20% da barra)
            val audio = Audio.decodificar(this, uri, MAX_SEGUNDOS) { p ->
                runOnUiThread { status.text = "Lendo o som do vídeo…"; barra.progress = p / 5 }
            }
            if (audio == null) {
                runOnUiThread { falha("Esse arquivo não tem som que eu consiga ouvir.") }
                return@Thread
            }
            // 2) transcreve em pedaços de 30 s (20–95%)
            val falas = ArrayList<Fala>()
            val pedacos = (audio.size + PEDACO - 1) / PEDACO
            for (i in 0 until pedacos) {
                val ini = i * PEDACO
                val trecho = audio.copyOfRange(ini, minOf(audio.size, ini + PEDACO))
                runOnUiThread {
                    status.text = "Ouvindo o vídeo… ${formatar(ini / 16L)} de ${formatar(audio.size / 16L)}"
                    barra.progress = 20 + 75 * i / pedacos
                }
                if (trecho.size < 16000 / 2) continue
                Cerebro.transcrever(this, trecho).forEach { t ->
                    falas += Fala(ini / 16L + t.inicioMs, t.texto, achados = Filtro.analisar(this, t.texto))
                }
            }
            runOnUiThread { traduzirEMostrar(falas, audio.size / 16L) }
        }.start()
    }

    private fun falha(msg: String) {
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        corpo.removeAllViews()
        corpo.addView(Ui.texto(this, "❌", 64f))
        corpo.addView(Ui.texto(this, msg, 24f))
        corpo.addView(Ui.botao(this, "⬅  Voltar") { finish() })
        Voz.orientar(msg)
    }

    private fun traduzirEMostrar(falas: List<Fala>, duracaoMs: Long) {
        status.text = "Traduzindo…"
        barra.progress = 95
        if (falas.isEmpty()) { mostrar(falas, duracaoMs); return }
        var faltam = falas.size
        falas.forEach { f ->
            Tradutor.traduzir(f.en) { pt -> f.pt = pt; if (--faltam == 0) mostrar(falas, duracaoMs) }
        }
    }

    private fun mostrar(falas: List<Fala>, duracaoMs: Long) {
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val todos = falas.flatMap { it.achados }
        val nivel = Filtro.nivel(todos)
        val comAviso = falas.filter { it.achados.isNotEmpty() }
        corpo.removeAllViews()

        corpo.addView(Ui.texto(this, Filtro.emoji(nivel), 72f))
        corpo.addView(Ui.texto(this,
            when (nivel) { 2 -> "Impróprio"; 1 -> "Atenção"; else -> "Tudo limpo" }, 32f, negrito = true).apply {
            setTextColor(ContextCompat.getColor(this@VideoActivity,
                when (nivel) { 2 -> R.color.vermelho; 1 -> R.color.texto; else -> R.color.verde }))
        })
        val resumo = resumoFalado(nivel, comAviso.size, todos)
        corpo.addView(Ui.texto(this, "Analisei ${formatar(duracaoMs)} · ${falas.size} frase(s) em inglês", 20f))
        if (duracaoMs >= MAX_SEGUNDOS * 1000L - 1500)
            corpo.addView(Ui.texto(this, "ℹ️ O Anjo vê no máximo 1 minuto de cada vídeo.", 20f))
        corpo.addView(Ui.botao(this, "🔊  Ouvir o resumo") { Voz.falar(resumo) })

        if (comAviso.isNotEmpty()) {
            corpo.addView(Ui.texto(this, "⚠️ Trechos com aviso", 26f, negrito = true))
            comAviso.forEach { f ->
                corpo.addView(cartao(f, destaque = true))
            }
        }
        corpo.addView(Ui.texto(this, "📜 Tudo o que foi dito", 26f, negrito = true))
        if (falas.isEmpty()) corpo.addView(Ui.texto(this, "Não entendi nenhuma fala em inglês.", 22f))
        falas.forEach { corpo.addView(cartao(it, destaque = false)) }
        if (falas.isNotEmpty())
            corpo.addView(Ui.botao(this, "🔊  Ler a tradução toda") {
                Voz.falar(falas.mapNotNull { it.pt }.joinToString(". "))
            })
        corpo.addView(Ui.botao(this, "🎬  Ver outro vídeo") { rodando = false; escolher.launch("video/*") })
        corpo.addView(Ui.botao(this, "⬅  Voltar", R.color.vermelho) { Voz.parar(); finish() })
        Voz.falar(resumo)
    }

    private fun cartao(f: Fala, destaque: Boolean): TextView {
        val n = Filtro.nivel(f.achados)
        val aviso = if (f.achados.isEmpty()) "" else "  (" + f.achados.joinToString(", ") { it.termo } + ")"
        return Ui.texto(this,
            "⏱ ${formatar(f.ms)}  ${Filtro.emoji(n)}$aviso\n🇧🇷 ${f.pt ?: "(sem tradução)"}\n🇺🇸 ${f.en}",
            if (destaque) 22f else 19f, centro = false
        ).apply {
            val p = Ui.dp(this@VideoActivity, 10)
            setPadding(p, p, p, p)
            setBackgroundColor(when {
                n >= 2 -> 0xFFFFCDD2.toInt(); n == 1 -> 0xFFFFF59D.toInt(); else -> 0xFFF1F1F1.toInt()
            })
            setOnClickListener { f.pt?.let { Voz.falar(it) } } // tocar lê a tradução
        }
    }

    private fun resumoFalado(nivel: Int, trechos: Int, todos: List<Achado>): String {
        if (nivel == 0) return "Tudo limpo. Não ouvi nada impróprio no vídeo."
        val cats = todos.map {
            when (it.categoria) { "sexual" -> "conteúdo adulto"; "ofensa" -> "ofensa"; "drogas" -> "fala de drogas"; else -> "palavrão" }
        }.distinct().joinToString(" e ")
        return (if (nivel >= 2) "Cuidado. " else "Atenção. ") + "Ouvi $cats em $trechos trecho(s) do vídeo."
    }

    private fun formatar(ms: Long): String {
        val s = ms / 1000
        return "%d:%02d".format(s / 60, s % 60)
    }
}
