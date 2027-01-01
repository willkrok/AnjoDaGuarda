package br.anjo.guarda

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle

/** Guarda a permissão de captura (som interno e, depois, a tela) enquanto a bolha estiver ligada. */
object Captura {
    @Volatile var projecao: android.media.projection.MediaProjection? = null
    const val DEPOIS = "depois"
    const val OUVIR_INTERNO = "ouvir_interno"
    const val TELA = "tela"
    const val RECORTE = "recorte"
}

/**
 * Tela invisível que só pede ao Android a permissão "Iniciar gravação/transmissão"
 * e devolve a resposta para a bolha.
 */
class PedirCapturaActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val mpm = getSystemService(MediaProjectionManager::class.java)
        @Suppress("DEPRECATION")
        startActivityForResult(mpm.createScreenCaptureIntent(), 7)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        val i = Intent(this, BolhaService::class.java)
            .setAction(BolhaService.ACAO_CAPTURA)
            .putExtra("codigo", resultCode)
            .putExtra(Captura.DEPOIS, intent.getStringExtra(Captura.DEPOIS))
        if (resultCode == RESULT_OK && data != null) i.putExtra("dados", data)
        startForegroundService(i)
        finish()
    }
}
