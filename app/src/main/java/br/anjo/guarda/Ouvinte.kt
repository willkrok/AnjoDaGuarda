package br.anjo.guarda

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Escuta o microfone, separa as falas pelas pausas (detector de voz simples por volume)
 * e manda cada fala para o Whisper. Os avisos chegam na thread principal.
 */
class Ouvinte(
    private val ctx: Context,
    private val onEstado: (String) -> Unit,
    private val onFrase: (String) -> Unit,
) {
    companion object {
        private const val TAXA = 16000
        private const val BLOCO = TAXA / 10          // 100 ms
        private const val SILENCIO_FIM = 7            // 700 ms de silêncio encerra a fala
        private const val MAX_BLOCOS = 100            // fala de no máximo 10 s
        private const val MIN_BLOCOS = 5              // ignora barulhos menores que 0,5 s
        private const val PRE_ROLL = 3                // guarda 300 ms antes da fala começar
    }

    @Volatile private var ativo = false
    private var thread: Thread? = null
    private val ui = Handler(Looper.getMainLooper())
    private val fila = Executors.newSingleThreadExecutor()
    private val pendentes = AtomicInteger(0)

    @SuppressLint("MissingPermission")
    fun iniciar() {
        if (ativo) return
        ativo = true
        thread = Thread {
            val minBuf = AudioRecord.getMinBufferSize(TAXA, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT)
            val rec = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION, TAXA,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT, max(minBuf, BLOCO * 4 * 4)
            )
            if (rec.state != AudioRecord.STATE_INITIALIZED) {
                ui.post { onEstado("⚠️ Não consegui usar o microfone") }
                ativo = false
                return@Thread
            }
            rec.startRecording()
            ui.post { onEstado("🎤 Ouvindo…") }

            val bloco = FloatArray(BLOCO)
            val anteriores = ArrayDeque<FloatArray>()
            val fala = ArrayList<FloatArray>()
            var piso = 0.005f      // ruído de fundo estimado
            var silencio = 0
            var falando = false

            while (ativo) {
                var lidos = 0
                while (lidos < BLOCO && ativo) {
                    val n = rec.read(bloco, lidos, BLOCO - lidos, AudioRecord.READ_BLOCKING)
                    if (n <= 0) break
                    lidos += n
                }
                if (lidos < BLOCO) continue
                if (Voz.falando) { anteriores.clear(); continue }
                val copia = bloco.copyOf()
                var soma = 0f
                for (v in copia) soma += v * v
                val rms = sqrt(soma / BLOCO)
                val voz = rms > max(0.012f, piso * 3f)
                if (!voz) piso = piso * 0.95f + rms * 0.05f

                if (!falando) {
                    anteriores.addLast(copia)
                    if (anteriores.size > PRE_ROLL) anteriores.removeFirst()
                    if (voz) { falando = true; silencio = 0; fala.clear(); fala.addAll(anteriores); anteriores.clear() }
                } else {
                    fala.add(copia)
                    silencio = if (voz) 0 else silencio + 1
                    if (silencio >= SILENCIO_FIM || fala.size >= MAX_BLOCOS) {
                        falando = false
                        if (fala.size - silencio >= MIN_BLOCOS) enviar(juntar(fala))
                        fala.clear()
                    }
                }
            }
            rec.stop()
            rec.release()
        }.apply { start() }
    }

    fun parar() {
        ativo = false
        thread = null
    }

    private fun juntar(partes: List<FloatArray>): FloatArray {
        val out = FloatArray(partes.size * BLOCO)
        partes.forEachIndexed { i, p -> System.arraycopy(p, 0, out, i * BLOCO, BLOCO) }
        return out
    }

    private fun enviar(audio: FloatArray) {
        if (pendentes.get() >= 2) return // celular atrasado: descarta para não acumular
        pendentes.incrementAndGet()
        ui.post { onEstado("⏳ Entendendo…") }
        fila.execute {
            val texto = try {
                Cerebro.transcrever(ctx, audio).joinToString(" ") { it.texto }
            } catch (_: Throwable) { "" }
            val resta = pendentes.decrementAndGet()
            ui.post {
                if (texto.isNotBlank()) onFrase(texto)
                if (ativo && resta == 0) onEstado("🎤 Ouvindo…")
            }
        }
    }
}
