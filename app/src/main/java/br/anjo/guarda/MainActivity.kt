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
                "Para entender e traduzir inglês, o Anjo precisa baixar uns 60 MB. É só uma vez.\n\n" +
                    "Use o Wi-Fi, se puder, e toque em PERMITIR.",
                { Modelo.pronto(this) && Tradutor.pronto(this) },
                { baixarModelo() },
            ),
        )
    }

    private var statusBaixa: TextView? = null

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
                Voz.falar("Pronto. O cérebro do Anjo foi baixado.")
                desenhar()
            } else falhaBaixa()
        }
    }

    private fun falhaBaixa() {
        statusBaixa?.text = "❌ Não deu certo. Veja a internet e tente de novo."
        Voz.falar("Não consegui baixar. Veja a internet e tente de novo.")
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
        if (idx >= 0) telaPasso(corpo, idx) else telaPronto(corpo)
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

    private fun telaPronto(c: LinearLayout) {
        val ligado = BolhaService.rodando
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
                Voz.falar("Anjo da Guarda ligado. Toque na bolinha azul para ver as opções.")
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
        c.addView(Ui.texto(this, "Versão ${BuildConfig.VERSION_NAME}", 16f))
    }
}
