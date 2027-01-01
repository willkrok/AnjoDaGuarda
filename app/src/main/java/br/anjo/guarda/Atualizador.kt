package br.anjo.guarda

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.IntentCompat
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Atualização pelo próprio app: olha a última versão publicada no GitHub (Releases),
 * baixa o APK e pede ao Android para instalar por cima.
 * A etiqueta da versão no GitHub é "v" + versionCode (ex.: v10).
 */
object Atualizador {
    private const val API = "https://api.github.com/repos/willkrok/AnjoDaGuarda/releases/latest"
    private val ui = Handler(Looper.getMainLooper())

    data class Versao(val codigo: Int, val nome: String, val url: String, val tamanho: Long)

    @Volatile var baixando = false
        private set

    private fun abrir(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15000; readTimeout = 30000; instanceFollowRedirects = true
        setRequestProperty("User-Agent", "AnjoDaGuarda-app")
    }

    /** Devolve a versão nova (ou null se já está em dia / sem internet), na thread principal. */
    fun verificar(pronto: (Versao?) -> Unit) {
        Thread {
            val v = try {
                val js = JSONObject(abrir(API).inputStream.bufferedReader().readText())
                val codigo = js.getString("tag_name").trimStart('v', 'V').toInt()
                val assets = js.getJSONArray("assets")
                var achou: Versao? = null
                for (i in 0 until assets.length()) {
                    val a = assets.getJSONObject(i)
                    if (a.getString("name").endsWith(".apk")) {
                        achou = Versao(codigo, js.optString("name", "v$codigo"),
                            a.getString("browser_download_url"), a.getLong("size"))
                        break
                    }
                }
                achou?.takeIf { it.codigo > BuildConfig.VERSION_CODE }
            } catch (_: Exception) { null }
            ui.post { pronto(v) }
        }.start()
    }

    /** Baixa direto para o instalador do Android. progresso: 0..100; fim(erro) com erro = null se deu certo. */
    fun baixarEInstalar(c: Context, v: Versao, progresso: (Int) -> Unit, fim: (String?) -> Unit) {
        if (baixando) return
        baixando = true
        val ctx = c.applicationContext
        Thread {
            var erro: String? = null
            try {
                val pi = ctx.packageManager.packageInstaller
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                params.setAppPackageName(ctx.packageName)
                val id = pi.createSession(params)
                pi.openSession(id).use { s ->
                    abrir(v.url).inputStream.use { ent ->
                        s.openWrite("anjo.apk", 0, v.tamanho).use { sai ->
                            val buf = ByteArray(64 * 1024)
                            var total = 0L; var ultimo = -1
                            while (true) {
                                val n = ent.read(buf); if (n < 0) break
                                sai.write(buf, 0, n); total += n
                                val pct = (total * 100 / v.tamanho).toInt()
                                if (pct != ultimo) { ultimo = pct; ui.post { progresso(pct) } }
                            }
                            s.fsync(sai)
                        }
                    }
                    val pend = PendingIntent.getBroadcast(
                        ctx, id, Intent(ctx, InstalarReceiver::class.java),
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                    )
                    s.commit(pend.intentSender)
                }
            } catch (e: Exception) {
                erro = e.message ?: "erro"
            }
            baixando = false
            ui.post { fim(erro) }
        }.start()
    }

    /** Verificação em segundo plano (pela bolha), no máximo a cada 12 h; avisa por notificação. */
    fun verificarDeVezEmQuando(c: Context) {
        val p = c.getSharedPreferences("atualizar", Context.MODE_PRIVATE)
        val agora = System.currentTimeMillis()
        if (agora - p.getLong("ultima", 0) < 12 * 3600_000L) return
        p.edit().putLong("ultima", agora).apply()
        verificar { v ->
            if (v == null) return@verificar
            val nm = c.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel("atualizar", "Atualizações", NotificationManager.IMPORTANCE_DEFAULT))
            val abrir = PendingIntent.getActivity(c, 5, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            nm.notify(2, NotificationCompat.Builder(c, "atualizar")
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("Nova versão do Anjo da Guarda")
                .setContentText("Toque aqui e depois em ATUALIZAR.")
                .setContentIntent(abrir).setAutoCancel(true).build())
        }
    }
}

/** Recebe a resposta do instalador: abre a tela "Deseja atualizar?" do Android. */
class InstalarReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        when (i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                IntentCompat.getParcelableExtra(i, Intent.EXTRA_INTENT, Intent::class.java)?.let {
                    c.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
            PackageInstaller.STATUS_SUCCESS -> Unit
            else -> Toast.makeText(c, "Não deu para atualizar: " +
                (i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: ""), Toast.LENGTH_LONG).show()
        }
    }
}
