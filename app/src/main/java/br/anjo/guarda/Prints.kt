package br.anjo.guarda

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.core.content.ContextCompat

/**
 * Percebe quando a pessoa tira um print normal do celular (ligar + abaixar volume)
 * e entrega a imagem. Só precisa da permissão de ver fotos; não usa acessibilidade
 * nem "compartilhar tela".
 */
class Prints(private val ctx: Context, private val novoPrint: (Bitmap) -> Unit) {
    private val ui = Handler(Looper.getMainLooper())
    private var ultimoId = -1L
    private var ativo = false

    companion object {
        val PERMISSAO = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES
        else Manifest.permission.READ_EXTERNAL_STORAGE

        fun temPermissao(c: Context) =
            ContextCompat.checkSelfPermission(c, PERMISSAO) == PackageManager.PERMISSION_GRANTED
    }

    private val observador = object : ContentObserver(ui) {
        override fun onChange(selfChange: Boolean, uri: Uri?) {
            ui.removeCallbacks(verificar)
            ui.postDelayed(verificar, 600) // espera o arquivo terminar de ser gravado
        }
    }

    private val verificar = Runnable { procurar(tentativa = 0) }

    fun iniciar() {
        if (ativo || !temPermissao(ctx)) return
        ativo = true
        ultimoId = maisRecente()?.first ?: -1L
        ctx.contentResolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, observador)
    }

    fun parar() {
        if (!ativo) return
        ativo = false
        ctx.contentResolver.unregisterContentObserver(observador)
    }

    /** (id, é print recente) da imagem mais nova. */
    private fun maisRecente(): Pair<Long, Boolean>? {
        val col = arrayOf(
            MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.RELATIVE_PATH, MediaStore.Images.Media.DATE_ADDED,
            MediaStore.Images.Media.IS_PENDING,
        )
        ctx.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI, col, null, null,
            "${MediaStore.Images.Media.DATE_ADDED} DESC"
        )?.use { c ->
            if (!c.moveToFirst()) return null
            val id = c.getLong(0)
            val nome = (c.getString(1) ?: "").lowercase()
            val pasta = (c.getString(2) ?: "").lowercase()
            val quando = c.getLong(3)
            val pendente = c.getInt(4) == 1
            val ehPrint = ("screenshot" in nome || "screenshot" in pasta || "captura" in pasta) &&
                System.currentTimeMillis() / 1000 - quando < 20 && !pendente
            return id to ehPrint
        }
        return null
    }

    private fun procurar(tentativa: Int) {
        if (!ativo) return
        val (id, ehPrint) = runCatching { maisRecente() }.getOrNull() ?: return
        if (id == ultimoId || !ehPrint) return
        val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
        val bmp = runCatching {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, uri)) { d, _, _ ->
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }.getOrNull()
        if (bmp == null) {
            if (tentativa < 4) ui.postDelayed({ procurar(tentativa + 1) }, 500)
            return
        }
        ultimoId = id
        novoPrint(bmp)
    }
}
