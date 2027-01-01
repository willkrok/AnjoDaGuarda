package br.anjo.guarda

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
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
    private val interno: Boolean,
    private val onEstado: (String) -> Unit,
    private val onFrase: (String) -> Unit,
    private val onFim: () -> Unit,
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
            val rec = try { criarGravador() } catch (_: Exception) { null }
            if (rec == null || rec.state != AudioRecord.STATE_INITIALIZED) {
                ui.post { onEstado(if (interno) "⚠️ Não consegui pegar o som do celular" else "⚠️ Não consegui usar o microfone") }
                rec?.release()
                ativo = false
                ui.post { onFim() }
                return@Thread
            }
            rec.startRecording()
            ui.post { onEstado(rotulo()) }
            var mudo = 0
            var avisouMudo = false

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
                // Som do celular zerado por 15 s: o app que está tocando pode bloquear a captura
                if (interno) {
                    mudo = if (rms < 0.0005f) mudo + 1 else 0
                    if (mudo >= 150 && !avisouMudo) {
                        avisouMudo = true
                        ui.post { onEstado("🔇 Não chega som. Se o vídeo está tocando, esse app bloqueia. Use o Microfone.") }
                    }
                    if (mudo == 0 && avisouMudo) { avisouMudo = false; ui.post { onEstado(rotulo()) } }
                }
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
            // Ao parar: manda também a fala que estava no meio, e avisa o fim depois da fila esvaziar
            if (falando && fala.size - silencio >= MIN_BLOCOS) enviar(juntar(fala), forcar = true)
            fila.execute { ui.post { onFim() } }
        }.apply { start() }
    }

    private fun rotulo() = if (interno) "📱 Ouvindo o som do celular…" else "🎤 Ouvindo…"

    @SuppressLint("MissingPermission")
    private fun criarGravador(): AudioRecord? {
        val formato = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
            .setSampleRate(TAXA)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
            .build()
        val minBuf = AudioRecord.getMinBufferSize(TAXA, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        val b = AudioRecord.Builder().setAudioFormat(formato).setBufferSizeInBytes(max(minBuf, BLOCO * 4 * 4))
        if (interno) {
            val proj = Captura.projecao ?: return null
            b.setAudioPlaybackCaptureConfig(
                AudioPlaybackCaptureConfiguration.Builder(proj)
                    .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                    .addMatchingUsage(AudioAttributes.USAGE_GAME)
                    .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                    .build()
            )
        } else {
            b.setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
        }
        return b.build()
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

    private fun enviar(audio: FloatArray, forcar: Boolean = false) {
        if (!forcar && pendentes.get() >= 6) return // celular muito atrasado: descarta para não acumular sem fim
        pendentes.incrementAndGet()
        ui.post { onEstado("⏳ Entendendo…") }
        fila.execute {
            val texto = try {
                Cerebro.transcrever(ctx, audio).joinToString(" ") { it.texto }
            } catch (_: Throwable) { "" }
            val resta = pendentes.decrementAndGet()
            ui.post {
                if (texto.isNotBlank()) onFrase(texto)
                if (ativo && resta == 0) onEstado(rotulo())
            }
        }
    }
}
