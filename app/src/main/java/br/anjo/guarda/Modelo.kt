package br.anjo.guarda

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Baixa o "cérebro" (modelo Whisper em inglês) uma única vez e guarda no celular. */
object Modelo {
    // base.en: mais preciso que o tiny, um pouco mais pesado (57 MB)
    private const val NOME = "ggml-base.en-q5_1.bin"
    private const val TAMANHO = 59721011L
    private const val ANTIGO = "ggml-tiny.en-q5_1.bin"
    private const val URL_MODELO = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/$NOME"

    @Volatile var baixando = false
        private set

    fun arquivo(c: Context) = File(c.filesDir, NOME)
    fun pronto(c: Context) = arquivo(c).length() == TAMANHO

    /** progresso: 0..100. fim: true se deu certo. Chamados na thread principal. */
    fun baixar(c: Context, progresso: (Int) -> Unit, fim: (Boolean) -> Unit) {
        if (baixando) return
        baixando = true
        val ui = Handler(Looper.getMainLooper())
        Thread {
            val parcial = File(c.filesDir, "$NOME.part")
            var ok = false
            try {
                val con = URL(URL_MODELO).openConnection() as HttpURLConnection
                con.connectTimeout = 20000
                con.readTimeout = 30000
                con.instanceFollowRedirects = true
                con.inputStream.use { ent ->
                    parcial.outputStream().use { sai ->
                        val buf = ByteArray(64 * 1024)
                        var total = 0L
                        var ultimo = -1
                        while (true) {
                            val n = ent.read(buf)
                            if (n < 0) break
                            sai.write(buf, 0, n)
                            total += n
                            val pct = (total * 100 / TAMANHO).toInt()
                            if (pct != ultimo) { ultimo = pct; ui.post { progresso(pct) } }
                        }
                    }
                }
                ok = parcial.length() == TAMANHO && parcial.renameTo(arquivo(c))
                if (ok) File(c.filesDir, ANTIGO).delete() // apaga o modelo antigo (tiny)
            } catch (_: Exception) {
            } finally {
                if (!ok) parcial.delete()
                baixando = false
                ui.post { fim(ok) }
            }
        }.start()
    }
}
