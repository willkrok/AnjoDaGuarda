package br.anjo.guarda

import android.content.Context

/** Uma palavra vigiada encontrada no texto. gravidade: 2 = vermelho, 1 = amarelo. */
data class Achado(val termo: String, val categoria: String, val gravidade: Int)

/**
 * Procura palavrões, ofensas, conteúdo adulto e drogas num texto em inglês, sem internet.
 * Lista base em assets/palavras.txt; a pessoa pode acrescentar ou ignorar termos pelo app.
 */
object Filtro {
    private data class Regra(val termo: String, val categoria: String, val gravidade: Int, val re: Regex)

    private var regras: List<Regra> = emptyList()
    private var carregado = false

    private const val PREFS = "filtro"
    private val censurado = Regex("(?<![a-z])[a-z]+\\*+[a-z]*") // f***, s**t: o Whisper às vezes censura sozinho

    fun adicionados(c: Context): Set<String> =
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet("mais", emptySet())!!
    fun ignorados(c: Context): Set<String> =
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet("menos", emptySet())!!

    fun vigiar(c: Context, termo: String) = mudar(c, termo.trim().lowercase(), add = true)
    fun ignorar(c: Context, termo: String) = mudar(c, termo.trim().lowercase(), add = false)

    fun desfazerMudancas(c: Context) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
        carregar(c)
    }

    private fun mudar(c: Context, t: String, add: Boolean) {
        if (t.isBlank()) return
        val mais = adicionados(c).toMutableSet()
        val menos = ignorados(c).toMutableSet()
        if (add) { mais += t; menos -= t } else { menos += t; mais -= t }
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putStringSet("mais", mais).putStringSet("menos", menos).apply()
        carregar(c)
    }

    @Synchronized
    fun carregar(c: Context) {
        val menos = ignorados(c)
        val lista = ArrayList<Regra>()
        c.assets.open("palavras.txt").bufferedReader().useLines { linhas ->
            linhas.forEach { l ->
                if (l.isBlank() || l.startsWith("#")) return@forEach
                val p = l.split("|", limit = 3)
                if (p.size < 3) return@forEach
                val termo = p[2].trim()
                if (termo.trim('*') in menos || termo in menos) return@forEach
                lista += Regra(termo.trim('*'), p[0], p[1].toIntOrNull() ?: 2, compilar(termo))
            }
        }
        adicionados(c).forEach { t -> lista += Regra(t.trim('*'), "palavrao", 2, compilar(t)) }
        regras = lista
        carregado = true
    }

    private fun compilar(termo: String): Regex {
        val t = termo.lowercase()
        val ini = if (t.startsWith("*")) "[a-z]*" else ""
        val fim = if (t.endsWith("*")) "[a-z]*" else ""
        val meio = t.trim('*').split(Regex("\\s+")).joinToString("\\s+") { Regex.escape(it) }
        return Regex("(?<![a-z])$ini$meio$fim(?![a-z])")
    }

    /** Deixa o texto comparável: minúsculas, pontuação vira espaço e troca 1→i, 0→o, @→a, $→s etc. nas palavras. */
    private fun normalizar(s: String): String =
        s.lowercase().replace(Regex("[^a-z0-9@$*\\s]"), " ").trim().split(Regex("\\s+")).joinToString(" ") { w ->
            if (w.any { it.isLetter() }) w.map {
                when (it) {
                    '@', '4' -> 'a'; '$', '5' -> 's'; '0' -> 'o'; '1' -> 'i'; '3' -> 'e'; '7' -> 't'
                    else -> it
                }
            }.joinToString("") else w
        }

    fun analisar(c: Context, texto: String): List<Achado> {
        if (!carregado) carregar(c)
        val n = normalizar(texto)
        val achados = ArrayList<Achado>()
        for (r in regras) {
            r.re.findAll(n).forEach { achados += Achado(it.value, r.categoria, r.gravidade) }
        }
        censurado.findAll(n).forEach { achados += Achado(it.value, "palavrao", 2) }
        return achados.distinctBy { it.termo }
    }

    fun nivel(a: List<Achado>) = a.maxOfOrNull { it.gravidade } ?: 0

    fun emoji(nivel: Int) = when (nivel) { 2 -> "🔴"; 1 -> "🟡"; else -> "🟢" }

    /** Frase curta para o celular falar quando encontra algo. */
    fun aviso(a: List<Achado>): String? {
        val pior = a.maxByOrNull { it.gravidade * 10 + ordem(it.categoria) } ?: return null
        val nome = when (pior.categoria) {
            "sexual" -> "conteúdo adulto"
            "ofensa" -> "ofensa"
            "drogas" -> "fala de drogas"
            else -> "palavrão"
        }
        return if (pior.gravidade >= 2) "Cuidado! $nome." else "Atenção: $nome."
    }

    private fun ordem(cat: String) = when (cat) { "sexual" -> 4; "ofensa" -> 3; "palavrao" -> 2; else -> 1 }
}
