package br.anjo.guarda

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlin.math.max
import kotlin.math.min

/** Tira "print" da tela pela permissão de captura e lê o texto da imagem (ML Kit, sem internet). */
object Tela {
    data class Bloco(val texto: String, val caixa: Rect)

    private val leitor by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    fun tamanhoReal(ctx: Context): DisplayMetrics {
        val real = DisplayMetrics()
        @Suppress("DEPRECATION")
        ctx.getSystemService(WindowManager::class.java).defaultDisplay.getRealMetrics(real)
        return real
    }

    /** Devolve a imagem da tela inteira (ou null se falhar) na thread principal. */
    @SuppressLint("WrongConstant")
    fun capturar(ctx: Context, proj: MediaProjection, pronto: (Bitmap?) -> Unit) {
        val real = tamanhoReal(ctx)
        val w = real.widthPixels
        val h = real.heightPixels
        val ui = Handler(Looper.getMainLooper())
        val leitorImg = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        var vd: VirtualDisplay? = null
        var feito = false

        fun terminar(bmp: Bitmap?) {
            if (feito) return
            feito = true
            runCatching { vd?.release() }
            runCatching { leitorImg.close() }
            pronto(bmp)
        }

        leitorImg.setOnImageAvailableListener({ r ->
            val img = runCatching { r.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
            val bmp = try {
                val plano = img.planes[0]
                val passo = plano.pixelStride
                val sobra = plano.rowStride - passo * w
                val tmp = Bitmap.createBitmap(w + sobra / passo, h, Bitmap.Config.ARGB_8888)
                tmp.copyPixelsFromBuffer(plano.buffer)
                if (sobra == 0) tmp else Bitmap.createBitmap(tmp, 0, 0, w, h)
            } catch (_: Exception) { null } finally { img.close() }
            terminar(bmp)
        }, ui)

        try {
            vd = proj.createVirtualDisplay(
                "anjo", w, h, real.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, leitorImg.surface, null, ui
            )
        } catch (_: Exception) {
            terminar(null); return
        }
        ui.postDelayed({ terminar(null) }, 4000)
    }

    /** Lê os blocos de texto da imagem. */
    fun ler(bmp: Bitmap, pronto: (List<Bloco>) -> Unit) {
        leitor.process(InputImage.fromBitmap(bmp, 0))
            .addOnSuccessListener { t ->
                pronto(t.textBlocks.mapNotNull { b ->
                    val caixa = b.boundingBox ?: return@mapNotNull null
                    val txt = b.lines.joinToString(" ") { it.text }.trim()
                    if (txt.length < 2 || txt.none { it.isLetter() }) null else Bloco(txt, caixa)
                })
            }
            .addOnFailureListener { pronto(emptyList()) }
    }
}

/**
 * Mostra o print parado e deixa a pessoa arrastar o dedo para marcar um retângulo.
 * Fora do retângulo fica escurecido.
 */
class RecorteView(ctx: Context, private val imagem: Bitmap, private val mudou: (Rect?) -> Unit) : View(ctx) {
    private var x0 = 0f; private var y0 = 0f; private var x1 = 0f; private var y1 = 0f
    private var marcado = false
    private val desloc = IntArray(2) // onde a janela começa na tela (barra de status etc.)

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        getLocationOnScreen(desloc)
    }
    private val escuro = Paint().apply { color = Color.argb(150, 0, 0, 0) }
    private val borda = Paint().apply {
        color = Color.rgb(255, 193, 7); style = Paint.Style.STROKE; strokeWidth = 8f
    }

    fun selecao(): Rect? {
        if (!marcado) return null
        val r = Rect(min(x0, x1).toInt(), min(y0, y1).toInt(), max(x0, x1).toInt(), max(y0, y1).toInt())
        r.offset(desloc[0], desloc[1])
        r.intersect(0, 0, imagem.width, imagem.height)
        return if (r.width() > 30 && r.height() > 20) r else null
    }

    override fun onDraw(c: Canvas) {
        c.drawBitmap(imagem, -desloc[0].toFloat(), -desloc[1].toFloat(), null)
        val r = RectF(min(x0, x1), min(y0, y1), max(x0, x1), max(y0, y1))
        if (!marcado) { c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), escuro); return }
        c.drawRect(0f, 0f, width.toFloat(), r.top, escuro)
        c.drawRect(0f, r.bottom, width.toFloat(), height.toFloat(), escuro)
        c.drawRect(0f, r.top, r.left, r.bottom, escuro)
        c.drawRect(r.right, r.top, width.toFloat(), r.bottom, escuro)
        c.drawRect(r, borda)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.action) {
            MotionEvent.ACTION_DOWN -> { x0 = e.x; y0 = e.y; x1 = e.x; y1 = e.y; marcado = true }
            MotionEvent.ACTION_MOVE -> { x1 = e.x; y1 = e.y }
            MotionEvent.ACTION_UP -> { x1 = e.x; y1 = e.y; mudou(selecao()) }
        }
        invalidate()
        return true
    }
}
