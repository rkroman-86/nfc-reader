package com.plugyourhome.qrcards

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream

/** Renders a card to a shareable/printable PNG: preview image + QR + URL. */
object CardExporter {

    private const val W = 1080
    private const val H = 1620

    fun render(card: LinkCard): Bitmap {
        val bmp = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)

        // Background: preview image (center-crop) or gradient fallback
        val bg = card.imagePath?.let { runCatching { BitmapFactory.decodeFile(it) }.getOrNull() }
        if (bg != null) drawCenterCrop(c, bg) else drawGradient(c)

        // Scrim for legibility
        val scrim = Paint().apply {
            shader = LinearGradient(
                0f, 0f, 0f, H.toFloat(),
                intArrayOf(0x77000000, 0x11000000, 0xCC000000.toInt()),
                floatArrayOf(0f, 0.4f, 1f), Shader.TileMode.CLAMP
            )
        }
        c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), scrim)

        // Title (wrapped, centered, near top)
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; textSize = 68f; isFakeBoldText = true
            setShadowLayer(8f, 0f, 2f, 0x99000000.toInt())
        }
        val title = card.title.ifBlank { "Carte" }
        val titleLayout = StaticLayout.Builder
            .obtain(title, 0, title.length, tp, W - 160)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setMaxLines(3).setEllipsize(TextUtils.TruncateAt.END).build()
        c.save(); c.translate(80f, 90f); titleLayout.draw(c); c.restore()

        // QR on a white rounded panel, at the card's stored position/size
        val qrSize = (W * card.qrScale).toInt().coerceIn(220, 820)
        val qr = qrBitmap(card.url, qrSize)
        val cx = card.qrX * W
        val cy = card.qrY * H
        val pad = 30f
        val panel = RectF(
            cx - qrSize / 2 - pad, cy - qrSize / 2 - pad,
            cx + qrSize / 2 + pad, cy + qrSize / 2 + pad
        )
        c.drawRoundRect(panel, 40f, 40f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
        c.drawBitmap(qr, cx - qrSize / 2f, cy - qrSize / 2f, null)

        // URL at the bottom
        val up = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; textSize = 42f; typeface = Typeface.MONOSPACE
            setShadowLayer(8f, 0f, 2f, 0xAA000000.toInt())
        }
        val url = TextUtils.ellipsize(card.url, up, (W - 120).toFloat(), TextUtils.TruncateAt.MIDDLE)
        c.drawText(url, 0, url.length, W / 2f, H - 90f, up.apply { textAlign = Paint.Align.CENTER })

        return bmp
    }

    fun share(ctx: Context, card: LinkCard) {
        val uri = writePng(ctx, card)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(send, "Partager la carte"))
    }

    private fun writePng(ctx: Context, card: LinkCard): android.net.Uri {
        val dir = File(ctx.cacheDir, "export").apply { mkdirs() }
        val f = File(dir, "carte_${card.id}.png")
        FileOutputStream(f).use { render(card).compress(Bitmap.CompressFormat.PNG, 100, it) }
        return FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", f)
    }

    private fun drawCenterCrop(c: Canvas, src: Bitmap) {
        val scale = maxOf(W.toFloat() / src.width, H.toFloat() / src.height)
        val dw = src.width * scale
        val dh = src.height * scale
        val left = (W - dw) / 2f
        val top = (H - dh) / 2f
        c.drawBitmap(src, Rect(0, 0, src.width, src.height),
            RectF(left, top, left + dw, top + dh), Paint(Paint.FILTER_BITMAP_FLAG))
    }

    private fun drawGradient(c: Canvas) {
        val p = Paint().apply {
            shader = LinearGradient(
                0f, 0f, W.toFloat(), H.toFloat(),
                0xFF1E3A8A.toInt(), 0xFF0F1720.toInt(), Shader.TileMode.CLAMP
            )
        }
        c.drawRect(0f, 0f, W.toFloat(), H.toFloat(), p)
    }
}
