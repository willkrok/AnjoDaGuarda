package br.anjo.guarda

import android.content.Context

/** Trecho transcrito, com o tempo em milissegundos (usado depois nos vídeos). */
data class Trecho(val inicioMs: Long, val fimMs: Long, val texto: String)

/** Acesso direto ao whisper.cpp (libanjo.so). */
object Whisper {
    init { System.loadLibrary("anjo") }

    @JvmStatic external fun iniciar(caminho: String): Long
    @JvmStatic external fun transcrever(ctx: Long, audio: FloatArray, threads: Int): String
    @JvmStatic external fun liberar(ctx: Long)
}

/** Guarda o modelo carregado na memória e transcreve áudio 16 kHz mono (float). */
object Cerebro {
    private var ctx = 0L
    private const val THREADS = 4 // o G52 tem 4 núcleos rápidos

    @Synchronized
    fun transcrever(c: Context, audio: FloatArray): List<Trecho> {
        if (ctx == 0L) {
            if (!Modelo.pronto(c)) return emptyList()
            ctx = Whisper.iniciar(Modelo.arquivo(c).absolutePath)
            if (ctx == 0L) return emptyList()
        }
        return Whisper.transcrever(ctx, audio, THREADS).lines().mapNotNull { linha ->
            val p = linha.split("|", limit = 3)
            if (p.size < 3) return@mapNotNull null
            val txt = limpar(p[2])
            if (txt.isBlank()) null else Trecho(p[0].toLongOrNull() ?: 0, p[1].toLongOrNull() ?: 0, txt)
        }
    }

    /** Tira marcações que o Whisper inventa no silêncio, como [BLANK_AUDIO] ou (music). */
    private fun limpar(s: String) = s
        .replace(Regex("\\[[^\\]]*]"), "")
        .replace(Regex("\\([^)]*\\)"), "")
        .replace(Regex("\\*[A-Za-z][A-Za-z ]{2,}\\*"), "") // *laughs*, mas mantém f***
        .trim()

    @Synchronized
    fun liberar() {
        if (ctx != 0L) Whisper.liberar(ctx)
        ctx = 0L
    }
}
