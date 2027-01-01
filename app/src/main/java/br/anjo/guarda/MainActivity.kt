package br.anjo.guarda

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

/**
 * Tela principal: primeiro guia a pessoa, um passo por vez, pelas permissões.
 * Depois mostra só o botão grande de ligar/desligar a bolha.
 */
class MainActivity : AppCompatActivity() {

    private data class Passo(
        val emoji: String,
        val titulo: String,
        val explicacao: String,
        val ok: () -> Boolean,
        val pedir: () -> Unit,
    )

    private val passos by lazy {
        listOf(
            Passo(
                "🫧", "Mostrar a bolha",
                "O Anjo da Guarda fica numa bolinha por cima das outras telas.\n\n" +
                    "Toque em PERMITIR, procure \"Anjo da Guarda\" e ligue a chave.",
                { Settings.canDrawOverlays(this) },
                {
                    startActivity(
                        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
                    )
                },
            ),
            Passo(
                "🔔", "Avisos",
                "Um aviso pequeno fica no alto da tela enquanto o Anjo está ligado.\n\n" +
                    "Toque em PERMITIR e depois em \"Permitir\".",
                {
                    Build.VERSION.SDK_INT < 33 || tem(Manifest.permission.POST_NOTIFICATIONS)
                },
                {
                    if (Build.VERSION.SDK_INT >= 33)
                        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
                },
            ),
            Passo(
                "🎤", "Ouvir",
                "Para ouvir o que falam em inglês e traduzir, o Anjo precisa do microfone.\n\n" +
                    "Toque em PERMITIR e escolha \"Durante o uso do app\".",
                { tem(Manifest.permission.RECORD_AUDIO) },
                { requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 2) },
            ),
            Passo(
                "🖼️", "Ver seus prints",
                "Para traduzir a tela, você tira um print normal e o Anjo lê a imagem.\n\n" +
                    "Toque em PERMITIR e escolha \"Permitir\".",
                { Prints.temPermissao(this) },
                { requestPermissions(arrayOf(Prints.PERMISSAO), 3) },
            ),
            Passo(
                "🔋", "Ficar sempre ligado",
                "O celular às vezes desliga apps para economizar bateria.\n\n" +
                    "Toque em PERMITIR e depois em \"Permitir\" para o Anjo não sumir.",
                {
                    (getSystemService(POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(packageName)
                },
                {
                    startActivity(
                        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
                    )
                },
            ),
            Passo(
                "🧠", "Baixar o cérebro do Anjo",
                "Para entender e traduzir inglês, o Anjo precisa baixar uns 90 MB. É só uma vez.\n\n" +
                    "Use o Wi-Fi, se puder, e toque em PERMITIR.",
                { Modelo.pronto(this) && Tradutor.pronto(this) },
                { baixarModelo() },
            ),
        )
    }

    private var statusBaixa: TextView? = null
    private var emPalavras = false

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (emPalavras) { emPalavras = false; desenhar() } else @Suppress("DEPRECATION") super.onBackPressed()
    }

    /** Acrescentar ou ignorar palavras, e testar uma frase. */
    private fun telaPalavras(c: LinearLayout) {
        c.addView(Ui.texto(this, "📝", 64f))
        c.addView(Ui.texto(this, "Palavras vigiadas", 30f, negrito = true))
        c.addView(Ui.texto(this, "Escreva uma palavra ou frase em inglês.", 22f))
        val campo = EditText(this).apply {
            textSize = 24f
            hint = "ex.: stupid"
            isSingleLine = true
        }
        c.addView(campo)
        val resultado = Ui.texto(this, "", 22f, negrito = true)
        c.addView(Ui.botao(this, "🔍  Testar") {
            val a = Filtro.analisar(this, campo.text.toString())
            resultado.text = if (a.isEmpty()) "🟢 Nada impróprio"
            else "${Filtro.emoji(Filtro.nivel(a))} " + a.joinToString(", ") { it.termo }
            Voz.falar(Filtro.aviso(a) ?: "Nada impróprio.")
        })
        c.addView(resultado)
        c.addView(Ui.botao(this, "➕  Vigiar esta palavra", R.color.verde) {
            Filtro.vigiar(this, campo.text.toString()); desenhar()
        })
        c.addView(Ui.botao(this, "➖  Não vigiar esta palavra", R.color.vermelho) {
            Filtro.ignorar(this, campo.text.toString()); desenhar()
        })
        val mais = Filtro.adicionados(this)
        val menos = Filtro.ignorados(this)
        c.addView(Ui.texto(this, "Você acrescentou: " + (mais.sorted().joinToString(", ").ifEmpty { "nenhuma" }), 20f))
        c.addView(Ui.texto(this, "Você mandou ignorar: " + (menos.sorted().joinToString(", ").ifEmpty { "nenhuma" }), 20f))
        if (mais.isNotEmpty() || menos.isNotEmpty())
            c.addView(Ui.botao(this, "↩  Desfazer minhas mudanças") { Filtro.desfazerMudancas(this); desenhar() })
        c.addView(Ui.botao(this, "⬅  Voltar") { emPalavras = false; desenhar() })
    }

    private fun baixarModelo() {
        if (!Modelo.pronto(this)) {
            statusBaixa?.text = "Baixando (1 de 2)… 0%"
            Modelo.baixar(this,
                progresso = { statusBaixa?.text = "Baixando (1 de 2)… $it%" },
                fim = { ok -> if (ok) baixarTradutor() else falhaBaixa() })
        } else baixarTradutor()
    }

    private fun baixarTradutor() {
        statusBaixa?.text = "Baixando o tradutor (2 de 2)…"
        Tradutor.baixar(this) { ok ->
            if (ok) {
                Voz.orientar("Pronto. O cérebro do Anjo foi baixado.")
                desenhar()
            } else falhaBaixa()
        }
    }

    private fun falhaBaixa() {
        statusBaixa?.text = "❌ Não deu certo. Veja a internet e tente de novo."
        Voz.orientar("Não consegui baixar. Veja a internet e tente de novo.")
    }

    private fun tem(p: String) =
        ContextCompat.checkSelfPermission(this, p) == PackageManager.PERMISSION_GRANTED

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Voz.iniciar(this)
    }

    override fun onResume() {
        super.onResume()
        desenhar()
    }

    override fun onRequestPermissionsResult(rc: Int, p: Array<out String>, r: IntArray) {
        super.onRequestPermissionsResult(rc, p, r)
        desenhar()
    }

    private fun desenhar() {
        val idx = passos.indexOfFirst { !it.ok() }
        val corpo = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            val m = Ui.dp(this@MainActivity, 24)
            setPadding(m, m, m, m)
        }
        when {
            idx >= 0 -> telaPasso(corpo, idx)
            emPalavras -> telaPalavras(corpo)
            else -> telaPronto(corpo)
        }
        setContentView(ScrollView(this).apply { isFillViewport = true; addView(corpo) })
    }

    private fun telaPasso(c: LinearLayout, idx: Int) {
        val p = passos[idx]
        c.addView(Ui.texto(this, "Passo ${idx + 1} de ${passos.size}", 20f))
        c.addView(Ui.texto(this, p.emoji, 72f))
        c.addView(Ui.texto(this, p.titulo, 32f, negrito = true))
        c.addView(Ui.texto(this, p.explicacao, 22f))
        statusBaixa = if (p.emoji == "🧠")
            Ui.texto(this, if (Modelo.baixando) "Baixando…" else "", 24f, negrito = true).also { c.addView(it) }
        else null
        c.addView(Ui.botao(this, "✅  PERMITIR", R.color.verde) { p.pedir() })
        c.addView(Ui.botao(this, "🔊  Ouvir a explicação") { Voz.falar("${p.titulo}. ${p.explicacao}") })
    }

    // ---------- Atualização ----------

    private var versaoNova: Atualizador.Versao? = null
    private var areaAtualizar: LinearLayout? = null
    private var jaVerificou = false

    private fun desenharAtualizacao() {
        val a = areaAtualizar ?: return
        a.removeAllViews()
        val v = versaoNova ?: return
        a.addView(Ui.texto(this, "⬆️ Chegou uma versão nova do Anjo!", 24f, negrito = true))
        val status = Ui.texto(this, if (Atualizador.baixando) "Baixando…" else "", 22f)
        a.addView(Ui.botao(this, "⬆️  ATUALIZAR AGORA", R.color.verde) { atualizar(v, status) })
        a.addView(status)
    }

    private fun atualizar(v: Atualizador.Versao, status: TextView) {
        if (!packageManager.canRequestPackageInstalls()) {
            Voz.orientar("Para atualizar, ligue a chave Permitir desta fonte e volte aqui.")
            status.text = "Ligue a chave \"Permitir desta fonte\" e volte aqui."
            startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            return
        }
        status.text = "Baixando… 0%"
        Atualizador.baixarEInstalar(this, v,
            progresso = { status.text = "Baixando… $it%" },
            fim = { erro ->
                if (erro == null) status.text = "Toque em ATUALIZAR na janela do Android."
                else { status.text = "❌ Não deu certo. Veja a internet e tente de novo."; Voz.orientar("Não consegui baixar a atualização.") }
            })
    }

    private fun procurarAtualizacao(manual: Boolean) {
        Atualizador.verificar { v ->
            versaoNova = v
            desenharAtualizacao()
            if (manual && v == null) Voz.orientar("O Anjo já está na versão mais nova.")
            if (manual && v != null) Voz.orientar("Chegou uma versão nova. Toque em atualizar agora.")
        }
    }

    private fun textoOrientacao() =
        if (Voz.orientacaoLigada) "🔊  Orientação por voz: LIGADA" else "🔇  Orientação por voz: DESLIGADA"

    private fun telaPronto(c: LinearLayout) {
        val ligado = BolhaService.rodando
        areaAtualizar = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }.also { c.addView(it) }
        desenharAtualizacao()
        if (!jaVerificou) { jaVerificou = true; procurarAtualizacao(manual = false) }
        c.addView(Ui.texto(this, "😇", 80f))
        c.addView(Ui.texto(this, "Anjo da Guarda", 34f, negrito = true))
        c.addView(
            Ui.texto(
                this,
                if (ligado) "Está LIGADO.\nToque na bolinha azul para ver as opções."
                else "Está DESLIGADO.",
                24f,
            )
        )
        if (ligado) {
            c.addView(Ui.botao(this, "⏹  DESLIGAR", R.color.vermelho) {
                stopService(Intent(this, BolhaService::class.java))
                c.postDelayed({ desenhar() }, 300)
            })
        } else {
            c.addView(Ui.botao(this, "▶  LIGAR A BOLHA", R.color.verde) {
                ContextCompat.startForegroundService(this, Intent(this, BolhaService::class.java))
                Voz.orientar("Anjo da Guarda ligado. Toque na bolinha azul para ver as opções.")
                c.postDelayed({ desenhar() }, 300)
            })
        }
        c.addView(Ui.botao(this, "🔊  Como usar") {
            Voz.falar(
                "Ligue a bolha. Ela fica por cima das outras telas. " +
                    "Toque nela para ouvir, traduzir a tela, recortar um pedaço ou ver um vídeo. " +
                    "Arraste a bolha para mudar de lugar."
            )
        })
        c.addView(Ui.botao(this, textoOrientacao()) { b ->
            Voz.orientacaoLigada = !Voz.orientacaoLigada
            b.text = textoOrientacao()
            if (Voz.orientacaoLigada) Voz.falar("Pronto. Vou explicar tudo falando.")
        })
        c.addView(Ui.botao(this, "🗣️  Trocar a voz") { b -> b.text = "🗣️  Trocar a voz (" + Voz.proximaVoz() + ")" })
        c.addView(Ui.botao(this, "📝  Palavras vigiadas") { emPalavras = true; desenhar() })
        c.addView(Ui.botao(this, "🔄  Procurar atualização") { procurarAtualizacao(manual = true) })
        c.addView(Ui.texto(this, "Versão ${BuildConfig.VERSION_NAME}", 16f))
    }
}
