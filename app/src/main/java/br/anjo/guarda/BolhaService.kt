package br.anjo.guarda

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.google.android.material.button.MaterialButton
import kotlin.math.abs

/** Mantém a bolha flutuante na tela e abre o menu grande ao tocar nela. */
class BolhaService : Service() {

    companion object {
        @Volatile var rodando = false
        private const val CANAL = "anjo"
        private const val ID_NOTIF = 1
        private const val ACAO_PARAR = "br.anjo.guarda.PARAR"
        const val ACAO_CAPTURA = "br.anjo.guarda.CAPTURA"
    }

    private lateinit var wm: WindowManager
    private var bolha: TextView? = null
    private var menu: View? = null
    private lateinit var lpBolha: WindowManager.LayoutParams
    // Os botões Material precisam do tema do app; o Service não tem tema próprio (causava a falha ao abrir o menu).
    private val tc by lazy { ContextThemeWrapper(this, R.style.Tema) }
    private val prefs by lazy { getSharedPreferences("bolha", Context.MODE_PRIVATE) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        Voz.iniciar(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACAO_PARAR) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACAO_CAPTURA) {
            receberCaptura(intent)
            return START_STICKY
        }
        entrarPrimeiroPlano(Captura.projecao != null)
        rodando = true
        if (bolha == null) mostrarBolha()
        return START_STICKY
    }

    private fun entrarPrimeiroPlano(comCaptura: Boolean) {
        var tipo = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        if (temMicrofone() && Build.VERSION.SDK_INT >= 30) tipo = tipo or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        if (comCaptura) tipo = tipo or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        ServiceCompat.startForeground(this, ID_NOTIF, notificacao(), tipo)
    }

    /** Resposta da janela "Iniciar gravação": guarda a permissão e continua o que a pessoa pediu. */
    private fun receberCaptura(i: Intent) {
        val dados = IntentCompat.getParcelableExtra(i, "dados", Intent::class.java)
        val codigo = i.getIntExtra("codigo", 0)
        if (dados == null || codigo != android.app.Activity.RESULT_OK) {
            entrarPrimeiroPlano(false)
            Voz.falar("Sem essa permissão não consigo pegar o som do celular. Você pode usar o microfone.")
            return
        }
        entrarPrimeiroPlano(true) // o Android exige isso antes de liberar a captura
        val mpm = getSystemService(MediaProjectionManager::class.java)
        val p = mpm.getMediaProjection(codigo, dados) ?: return
        p.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                Captura.projecao = null
                if (ouvinteInterno) pararOuvir()
            }
        }, android.os.Handler(mainLooper))
        Captura.projecao = p
        when (i.getStringExtra(Captura.DEPOIS)) {
            Captura.OUVIR_INTERNO -> iniciarOuvir(interno = true)
        }
    }

    private fun pedirCaptura(depois: String) {
        startActivity(
            Intent(this, PedirCapturaActivity::class.java)
                .putExtra(Captura.DEPOIS, depois)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    override fun onDestroy() {
        rodando = false
        fecharPainel()
        Captura.projecao?.stop()
        Captura.projecao = null
        fecharMenu()
        bolha?.let { runCatching { wm.removeView(it) } }
        bolha = null
        super.onDestroy()
    }

    // ---------- Notificação ----------

    private fun notificacao(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CANAL, "Anjo da Guarda ligado", NotificationManager.IMPORTANCE_LOW)
        )
        val abrir = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val parar = PendingIntent.getService(
            this, 1, Intent(this, BolhaService::class.java).setAction(ACAO_PARAR), PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CANAL)
            .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
            .setContentTitle("Anjo da Guarda está ligado")
            .setContentText("Toque na bolinha azul para usar.")
            .setContentIntent(abrir)
            .addAction(0, "Desligar", parar)
            .setOngoing(true)
            .build()
    }

    // ---------- Bolha ----------

    private fun tipoOverlay() = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY

    @SuppressLint("ClickableViewAccessibility")
    private fun mostrarBolha() {
        val tam = Ui.dp(this, 72)
        val b = TextView(this).apply {
            text = "😇"
            textSize = 34f
            gravity = Gravity.CENTER
            setBackgroundResource(R.drawable.bolha_fundo)
            elevation = Ui.dp(this@BolhaService, 6).toFloat()
            contentDescription = "Anjo da Guarda. Toque para abrir."
        }
        lpBolha = WindowManager.LayoutParams(
            tam, tam, tipoOverlay(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = prefs.getInt("x", 0)
            y = prefs.getInt("y", Ui.dp(this@BolhaService, 200))
        }

        var iniX = 0; var iniY = 0; var toqueX = 0f; var toqueY = 0f; var arrastou = false
        val limite = Ui.dp(this, 10)
        b.setOnTouchListener { v, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    iniX = lpBolha.x; iniY = lpBolha.y
                    toqueX = e.rawX; toqueY = e.rawY; arrastou = false
                    v.animate().scaleX(0.9f).scaleY(0.9f).setDuration(80).start()
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (e.rawX - toqueX).toInt(); val dy = (e.rawY - toqueY).toInt()
                    if (abs(dx) > limite || abs(dy) > limite) arrastou = true
                    if (arrastou) {
                        lpBolha.x = iniX + dx; lpBolha.y = iniY + dy
                        wm.updateViewLayout(v, lpBolha)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate().scaleX(1f).scaleY(1f).setDuration(80).start()
                    if (arrastou) grudarNaBorda(v) else if (e.action == MotionEvent.ACTION_UP) alternarMenu()
                }
            }
            true
        }
        wm.addView(b, lpBolha)
        bolha = b
    }

    /** Leva a bolha para a borda mais próxima (esquerda ou direita) e lembra a posição. */
    private fun grudarNaBorda(v: View) {
        val largura = resources.displayMetrics.widthPixels
        val altura = resources.displayMetrics.heightPixels
        lpBolha.x = if (lpBolha.x + v.width / 2 < largura / 2) 0 else largura - v.width
        lpBolha.y = lpBolha.y.coerceIn(0, altura - v.height)
        wm.updateViewLayout(v, lpBolha)
        prefs.edit().putInt("x", lpBolha.x).putInt("y", lpBolha.y).apply()
    }

    // ---------- Menu ----------

    private var fechouEm = 0L

    private fun alternarMenu() {
        // Tocar na bolha com o menu aberto já fecha o menu (toque "fora"); não reabrir na mesma hora.
        if (System.currentTimeMillis() - fechouEm < 400) return
        if (menu != null) fecharMenu() else abrirMenu()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun abrirMenu() = mostrarMenu(
        "O que você quer fazer?",
        listOf(
            "🎤  Ouvir" to { abrirMenuOuvir() },
            "📄  Traduzir a tela" to { emBreve("Traduzir a tela") },
            "✂️  Recortar um pedaço" to { emBreve("Recortar um pedaço") },
            "🎬  Ver um vídeo" to { emBreve("Ver um vídeo") },
        )
    )

    private fun abrirMenuOuvir() = mostrarMenu(
        "Ouvir de onde?",
        listOf(
            "📱  Som do celular\n(vídeo tocando aqui)" to { iniciarOuvirInterno() },
            "🎙️  Microfone\n(som de fora, TV, pessoa)" to { iniciarOuvir(interno = false) },
        )
    )

    @SuppressLint("ClickableViewAccessibility")
    private fun mostrarMenu(titulo: String, itens: List<Pair<String, () -> Unit>>) {
        fecharMenu()
        fechouEm = 0
        val m = Ui.dp(this, 20)
        val caixa = LinearLayout(tc).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.menu_fundo)
            setPadding(m, m / 2, m, m)
            elevation = Ui.dp(this@BolhaService, 10).toFloat()
        }
        caixa.addView(Ui.texto(tc, titulo, 24f, negrito = true))
        itens.forEach { (rotulo, acao) -> caixa.addView(Ui.botao(tc, rotulo) { fecharMenu(); acao() }) }
        caixa.addView(Ui.botao(tc, "✖  Fechar", R.color.vermelho) { fecharMenu() })

        val lp = WindowManager.LayoutParams(
            (resources.displayMetrics.widthPixels * 0.88).toInt(),
            WindowManager.LayoutParams.WRAP_CONTENT,
            tipoOverlay(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.CENTER }

        // Tocar fora do menu fecha o menu
        caixa.setOnTouchListener { _, e ->
            if (e.action == MotionEvent.ACTION_OUTSIDE) { fecharMenu(); true } else false
        }
        wm.addView(caixa, lp)
        menu = caixa
    }

    private fun fecharMenu() {
        menu?.let { runCatching { wm.removeView(it) }; fechouEm = System.currentTimeMillis() }
        menu = null
    }

    // ---------- Ouvir (microfone -> Whisper) ----------

    private var ouvinte: Ouvinte? = null
    private var painel: View? = null
    private var painelEstado: TextView? = null
    private var painelTexto: TextView? = null
    private var painelResumo: TextView? = null
    private val todosAchados = ArrayList<Achado>()
    private var contaAchados = 0
    private var piorNivel = 0
    private var ultimoAviso = 0L
    private var lerEmVoz = false
    private fun textoLer() = if (lerEmVoz) "🔊  Lendo em voz alta: SIM" else "🔇  Lendo em voz alta: NÃO"

    private fun temMicrofone() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun abrirApp() =
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    private var ouvinteInterno = false

    private fun iniciarOuvirInterno() {
        if (Captura.projecao != null) iniciarOuvir(interno = true)
        else {
            Voz.falar("O celular vai perguntar se pode gravar. Toque em Iniciar agora.")
            pedirCaptura(Captura.OUVIR_INTERNO)
        }
    }

    private data class Ouvido(val en: String, var pt: String?, val nivel: Int)
    private val historico = ArrayList<Ouvido>()
    private var sessao = 0               // ignora respostas atrasadas de uma escuta anterior
    private var traducoesPendentes = 0
    private var ouvinteTerminou = false
    private var finalizando = false
    private var botaoParar: MaterialButton? = null

    private fun iniciarOuvir(interno: Boolean) {
        fecharPainel()
        ouvinteInterno = interno
        if (!temMicrofone()) {
            Voz.falar("Preciso de permissão para usar o microfone. Abra o Anjo da Guarda.")
            abrirApp(); return
        }
        if (!Modelo.pronto(this) || !Tradutor.pronto(this)) {
            Voz.falar("Falta baixar o cérebro do Anjo. Abra o aplicativo e toque em baixar.")
            abrirApp(); return
        }
        val s = ++sessao
        historico.clear(); traducoesPendentes = 0; ouvinteTerminou = false; finalizando = false
        lerEmVoz = prefs.getBoolean("lerEmVoz", false)
        todosAchados.clear(); contaAchados = 0; piorNivel = 0; ultimoAviso = 0
        mostrarPainel()
        atualizarResumo()
        ouvinte = Ouvinte(this, interno,
            onEstado = { if (s == sessao && !finalizando) painelEstado?.text = it },
            onFrase = { ingles -> if (s == sessao) receberFrase(ingles, s) },
            onFim = { if (s == sessao) { ouvinteTerminou = true; tentarConcluir() } },
        ).also { it.iniciar() }
    }

    private fun receberFrase(ingles: String, s: Int) {
        val achados = Filtro.analisar(this, ingles)
        val nivel = Filtro.nivel(achados)
        achados.forEach { a -> if (todosAchados.none { it.termo == a.termo }) todosAchados += a }
        if (nivel > 0) { contaAchados += achados.size; piorNivel = maxOf(piorNivel, nivel) }
        atualizarResumo()
        val aviso = Filtro.aviso(achados)
        val agora = System.currentTimeMillis()
        // avisa no máximo a cada 6 s, para não ficar repetindo (ao parar, o resumo já avisa)
        if (!finalizando && aviso != null && agora - ultimoAviso > 6000) { ultimoAviso = agora; Voz.falar(aviso) }
        val item = Ouvido(ingles, null, nivel)
        historico += item
        traducoesPendentes++
        Tradutor.traduzir(ingles) { pt ->
            if (s != sessao) return@traduzir
            item.pt = pt
            traducoesPendentes--
            if (!finalizando) {
                painelTexto?.text = historico.takeLast(3).joinToString("\n\n") { formatar(it) }
                if (lerEmVoz && pt != null) Voz.falar(pt, naFila = true)
            }
            tentarConcluir()
        }
    }

    private fun formatar(o: Ouvido) = "${Filtro.emoji(o.nivel)} 🇧🇷 ${o.pt ?: "(sem tradução)"}\n🇺🇸 ${o.en}"

    private fun atualizarResumo() {
        painelResumo?.text = when (piorNivel) {
            0 -> if (finalizando) "🟢 Nada impróprio" else "🟢 Nada impróprio até agora"
            else -> "${Filtro.emoji(piorNivel)} $contaAchados aviso(s): " +
                todosAchados.take(5).joinToString(", ") { it.termo }
        }
        painelResumo?.setTextColor(ContextCompat.getColor(this,
            when (piorNivel) { 2 -> R.color.vermelho; 1 -> R.color.texto; else -> R.color.verde }))
    }

    /** Fala o resumo do que foi ouvido quando a pessoa para. */
    private fun falarResumo() {
        val cats = todosAchados.groupBy { it.categoria }
        val partes = listOfNotNull(
            cats["palavrao"]?.let { "palavrão" },
            cats["sexual"]?.let { "conteúdo adulto" },
            cats["ofensa"]?.let { "ofensa" },
            cats["drogas"]?.let { "fala de drogas" },
        )
        Voz.falar(
            when (piorNivel) {
                0 -> "Resumo: tudo limpo. Não ouvi nada impróprio."
                2 -> "Resumo: cuidado. Ouvi ${partes.joinToString(" e ")}."
                else -> "Resumo: atenção. Ouvi ${partes.joinToString(" e ")}, mas leve."
            }
        )
    }

    /** Botão Parar: termina de entender e traduzir o que já foi ouvido e depois mostra tudo. */
    private fun pararOuvir() {
        val o = ouvinte ?: return
        finalizando = true
        painelEstado?.text = "⏳ Terminando de traduzir o que já ouvi…"
        botaoParar?.apply { isEnabled = false; text = "⏳  Aguarde…" }
        o.parar()
    }

    private fun tentarConcluir() {
        if (!finalizando || !ouvinteTerminou || traducoesPendentes > 0 || ouvinte == null) return
        ouvinte = null
        mostrarResultado()
        falarResumo()
    }

    /** Fecha tudo sem resumo (bolha desligada ou nova escuta). */
    private fun fecharPainel() {
        sessao++
        ouvinte?.parar()
        ouvinte = null
        painel?.let { runCatching { wm.removeView(it) } }
        painel = null; painelEstado = null; painelTexto = null; painelResumo = null; botaoParar = null
    }

    private fun novoCartao() = LinearLayout(tc).apply {
        val m = Ui.dp(this@BolhaService, 16)
        orientation = LinearLayout.VERTICAL
        setBackgroundResource(R.drawable.menu_fundo)
        setPadding(m, m / 2, m, m / 2)
        elevation = Ui.dp(this@BolhaService, 10).toFloat()
    }

    private fun trocarPainel(caixa: View) {
        painel?.let { runCatching { wm.removeView(it) } }
        val lp = WindowManager.LayoutParams(
            (resources.displayMetrics.widthPixels * 0.94).toInt(),
            WindowManager.LayoutParams.WRAP_CONTENT,
            tipoOverlay(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = Ui.dp(this@BolhaService, 40)
        }
        wm.addView(caixa, lp)
        painel = caixa
    }

    /** Cartão no alto da tela: resumo 🟢🟡🔴, frases em PT/EN, ler em voz alta e Parar. */
    private fun mostrarPainel() {
        val caixa = novoCartao()
        painelEstado = Ui.texto(tc, "🎤 Preparando…", 22f, negrito = true).also { caixa.addView(it) }
        painelResumo = Ui.texto(tc, "", 22f, negrito = true).also { caixa.addView(it) }
        painelTexto = Ui.texto(tc, "Fale ou toque algo em inglês perto do celular.", 22f, centro = false).apply {
            maxLines = 8
        }.also { caixa.addView(it) }
        caixa.addView(Ui.botao(tc, textoLer()) { b ->
            lerEmVoz = !lerEmVoz
            prefs.edit().putBoolean("lerEmVoz", lerEmVoz).apply()
            b.text = textoLer()
            if (!lerEmVoz) Voz.parar()
        })
        botaoParar = Ui.botao(tc, "⏹  Parar de ouvir", R.color.vermelho) { pararOuvir() }.also { caixa.addView(it) }
        trocarPainel(caixa)
    }

    /** Depois de parar: tudo o que foi ouvido, traduzido, com o resumo. */
    private fun mostrarResultado() {
        val caixa = novoCartao()
        caixa.addView(Ui.texto(tc, "✅ Tudo o que ouvi", 24f, negrito = true))
        painelEstado = null
        painelTexto = null
        botaoParar = null
        painelResumo = Ui.texto(tc, "", 22f, negrito = true).also { caixa.addView(it) }
        atualizarResumo()
        val lista = Ui.texto(tc,
            if (historico.isEmpty()) "Não entendi nenhuma fala em inglês."
            else historico.joinToString("\n\n") { formatar(it) },
            21f, centro = false)
        caixa.addView(ScrollView(tc).apply {
            addView(lista)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                if (historico.size > 3) (resources.displayMetrics.heightPixels * 0.45).toInt()
                else LinearLayout.LayoutParams.WRAP_CONTENT
            )
        })
        if (historico.any { it.pt != null })
            caixa.addView(Ui.botao(tc, "🔊  Ler a tradução") {
                Voz.falar(historico.mapNotNull { it.pt }.joinToString(". "))
            })
        caixa.addView(Ui.botao(tc, "✖  Fechar", R.color.vermelho) { Voz.parar(); fecharPainel() })
        trocarPainel(caixa)
    }

    private fun emBreve(nome: String) {
        fecharMenu()
        val msg = "$nome: essa função chega na próxima atualização."
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
        Voz.falar(msg)
    }
}
