package br.anjo.guarda

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.nio.ByteOrder

/** Tira o áudio de um vídeo/áudio do celular e converte para 16 kHz mono (formato do Whisper). */
object Audio {
    private const val ALVO = 16000

    /** Lista de floats que cresce sem copiar tudo a cada amostra. */
    private class Floats {
        var dados = FloatArray(ALVO * 60); var n = 0
        fun add(v: Float) {
            if (n == dados.size) dados = dados.copyOf(dados.size * 2)
            dados[n++] = v
        }
        fun pronto() = dados.copyOf(n)
    }

    /** Converte a taxa original para 16 kHz enquanto decodifica (média para reduzir, linha reta para aumentar). */
    private class Conversor(taxa: Int, private val saida: Floats) {
        private val passo = taxa.toDouble() / ALVO
        private var soma = 0.0; private var conta = 0; private var pos = 0.0; private var limite = passo
        private var anterior = 0f; private var t = 0.0
        fun add(s: Float) {
            if (passo >= 1.0) {
                soma += s; conta++; pos += 1.0
                if (pos >= limite) { saida.add((soma / conta).toFloat()); soma = 0.0; conta = 0; limite += passo }
            } else {
                while (t <= 1.0) { saida.add(anterior + (s - anterior) * t.toFloat()); t += passo }
                t -= 1.0; anterior = s
            }
        }
    }

    /**
     * Devolve o áudio (ou null se o arquivo não tiver som). maxSegundos corta vídeos longos.
     * progresso recebe 0..100 da leitura.
     */
    fun decodificar(ctx: Context, uri: Uri, maxSegundos: Int, progresso: (Int) -> Unit): FloatArray? {
        val ex = MediaExtractor()
        try {
            ex.setDataSource(ctx, uri, null)
            val trilha = (0 until ex.trackCount).firstOrNull {
                ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return null
            ex.selectTrack(trilha)
            val fmt = ex.getTrackFormat(trilha)
            val duracaoUs = if (fmt.containsKey(MediaFormat.KEY_DURATION)) fmt.getLong(MediaFormat.KEY_DURATION) else 0L
            val limiteUs = maxSegundos * 1_000_000L
            val codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
            codec.configure(fmt, null, null, 0)
            codec.start()

            var taxa = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var canais = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var pcmFloat = false
            val saida = Floats()
            var conv = Conversor(taxa, saida)
            val info = MediaCodec.BufferInfo()
            var fimEntrada = false; var fimSaida = false; var ultimoPct = -1

            while (!fimSaida) {
                if (!fimEntrada) {
                    val i = codec.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val buf = codec.getInputBuffer(i)!!
                        val n = ex.readSampleData(buf, 0)
                        if (n < 0 || ex.sampleTime > limiteUs) {
                            codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); fimEntrada = true
                        } else {
                            codec.queueInputBuffer(i, 0, n, ex.sampleTime, 0)
                            if (duracaoUs > 0) {
                                val pct = (minOf(ex.sampleTime, minOf(duracaoUs, limiteUs)) * 100 / minOf(duracaoUs, limiteUs)).toInt()
                                if (pct != ultimoPct) { ultimoPct = pct; progresso(pct) }
                            }
                            ex.advance()
                        }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val nf = codec.outputFormat
                        taxa = nf.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        canais = nf.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        pcmFloat = nf.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                            nf.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                        if (saida.n == 0) conv = Conversor(taxa, saida)
                    }
                    o >= 0 -> {
                        val buf = codec.getOutputBuffer(o)!!.order(ByteOrder.LITTLE_ENDIAN)
                        buf.position(info.offset); buf.limit(info.offset + info.size)
                        if (pcmFloat) {
                            val fb = buf.asFloatBuffer()
                            while (fb.remaining() >= canais) {
                                var s = 0f; repeat(canais) { s += fb.get() }; conv.add(s / canais)
                            }
                        } else {
                            val sb = buf.asShortBuffer()
                            while (sb.remaining() >= canais) {
                                var s = 0f; repeat(canais) { s += sb.get() / 32768f }; conv.add(s / canais)
                            }
                        }
                        codec.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) fimSaida = true
                    }
                }
            }
            codec.stop(); codec.release()
            return saida.pronto().takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            return null
        } finally {
            ex.release()
        }
    }
}
