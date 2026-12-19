package com.studiotab.app.tabs

import android.content.Context
import android.graphics.Path
import android.graphics.PointF
import com.studiotab.engine.gp.PdfGlyph
import com.studiotab.engine.gp.PdfPageContent
import com.studiotab.engine.gp.PdfSegment
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.contentstream.PDFGraphicsStreamEngine
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImage
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.IOException
import java.io.InputStream
import kotlin.math.abs

/** Un PDF qu'on ne peut pas ouvrir : le message est affichable tel quel. */
class PdfReadException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * Lit un PDF avec PdfBox-Android : les caractères positionnés et les traits (lignes de portée, barres de mesure),
 * dans un repère unique (x vers la droite, y vers le bas, origine en haut à gauche de la page affichée).
 * Tout se passe sur l'appareil ; aucune donnée n'en sort.
 */
object PdfExtractor {
    private const val MAX_PAGES = 60
    private var initialised = false

    fun extract(context: Context, input: InputStream): List<PdfPageContent> {
        if (!initialised) {
            PDFBoxResourceLoader.init(context.applicationContext)
            initialised = true
        }
        val doc = try {
            PDDocument.load(input)
        } catch (e: IOException) {
            throw PdfReadException("Ce fichier n'est pas un PDF lisible (${e.message ?: "erreur"}).", e)
        }
        try {
            if (doc.isEncrypted) throw PdfReadException("Ce PDF est protégé : il faut d'abord enlever la protection.")
            return extract(doc)
        } finally {
            try { doc.close() } catch (_: Exception) { }
        }
    }

    internal fun extract(doc: PDDocument): List<PdfPageContent> {
        val count = doc.numberOfPages
        if (count > MAX_PAGES) throw PdfReadException("Ce PDF a $count pages : au-delà de $MAX_PAGES pages, il est refusé pour ne pas saturer l'appareil.")

        // 1. Texte : une position par caractère, avec les repères de la page affichée.
        val glyphs = HashMap<Int, MutableList<PdfGlyph>>()
        val stripper = object : PDFTextStripper() {
            override fun writeString(text: String?, textPositions: MutableList<TextPosition>?) {
                val list = glyphs.getOrPut(currentPageNo - 1) { ArrayList() }
                for (p in textPositions ?: return) {
                    val u = p.unicode ?: continue
                    if (u.isBlank()) continue
                    val size = p.fontSizeInPt.takeIf { it > 0f } ?: p.heightDir
                    // Le centre du dessin d'un chiffre est à peu près 0,36 corps au-dessus de la ligne de base.
                    list += PdfGlyph(p.xDirAdj, p.yDirAdj - 0.36f * size, p.widthDirAdj, size, u)
                }
            }
        }
        stripper.sortByPosition = false
        try {
            stripper.getText(doc)
        } catch (e: IOException) {
            throw PdfReadException("Le texte de ce PDF n'a pas pu être lu (${e.message ?: "erreur"}).", e)
        }

        // 2. Traits : on rejoue le contenu de chaque page en notant les segments dessinés.
        val pages = ArrayList<PdfPageContent>()
        for (index in 0 until count) {
            val page = doc.getPage(index)
            val collector = SegmentCollector(page)
            try {
                collector.processPage(page)
            } catch (_: Exception) {
                // Un contenu graphique qu'on ne sait pas rejouer : on garde ce qui a été relevé.
            }
            pages += PdfPageContent(glyphs[index].orEmpty(), collector.segments)
        }
        return pages
    }

    /** Relève les segments droits des traits et des remplissages, dans le repère de la page affichée. */
    private class SegmentCollector(private val page: PDPage) : PDFGraphicsStreamEngine(page) {
        val segments = ArrayList<PdfSegment>()
        private val current = ArrayList<PdfSegment>()
        private var cx = 0f
        private var cy = 0f
        private var startX = 0f
        private var startY = 0f

        private val box = page.cropBox ?: page.mediaBox
        private val rotation = ((page.rotation % 360) + 360) % 360

        /** Repère PDF (origine en bas à gauche de la page non tournée) → repère affiché (origine en haut à gauche). */
        private fun mapX(x: Float, y: Float): Float {
            val u = x - box.lowerLeftX
            val v = box.height - (y - box.lowerLeftY)
            return when (rotation) { 90 -> box.height - v; 180 -> box.width - u; 270 -> v; else -> u }
        }

        private fun mapY(x: Float, y: Float): Float {
            val u = x - box.lowerLeftX
            val v = box.height - (y - box.lowerLeftY)
            return when (rotation) { 90 -> u; 180 -> box.height - v; 270 -> box.width - u; else -> v }
        }

        private fun seg(x1: Float, y1: Float, x2: Float, y2: Float) {
            current += PdfSegment(mapX(x1, y1), mapY(x1, y1), mapX(x2, y2), mapY(x2, y2))
        }

        override fun appendRectangle(p0: PointF, p1: PointF, p2: PointF, p3: PointF) {
            val xs = floatArrayOf(p0.x, p1.x, p2.x, p3.x)
            val ys = floatArrayOf(p0.y, p1.y, p2.y, p3.y)
            val w = xs.max() - xs.min()
            val h = ys.max() - ys.min()
            val midX = (xs.min() + xs.max()) / 2
            val midY = (ys.min() + ys.max()) / 2
            when {
                // Un rectangle très fin est un trait (certains logiciels dessinent ainsi les lignes de portée).
                h <= 2f && w > h -> seg(xs.min(), midY, xs.max(), midY)
                w <= 2f && h > w -> seg(midX, ys.min(), midX, ys.max())
                else -> Unit
            }
        }

        override fun moveTo(x: Float, y: Float) { cx = x; cy = y; startX = x; startY = y }
        override fun lineTo(x: Float, y: Float) { seg(cx, cy, x, y); cx = x; cy = y }
        override fun curveTo(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) { cx = x3; cy = y3 }
        override fun getCurrentPoint(): PointF = PointF(cx, cy)
        override fun closePath() { seg(cx, cy, startX, startY); cx = startX; cy = startY }
        override fun endPath() { current.clear() }
        override fun strokePath() { flush() }
        override fun fillPath(windingRule: Path.FillType) { flush() }
        override fun fillAndStrokePath(windingRule: Path.FillType) { flush() }
        override fun drawImage(pdImage: PDImage) = Unit
        override fun clip(windingRule: Path.FillType) = Unit
        override fun shadingFill(shadingName: COSName) = Unit

        private fun flush() {
            for (s in current) {
                // Seuls les segments horizontaux ou verticaux servent (lignes de portée, barres de mesure).
                if (abs(s.y1 - s.y2) < 0.6f || abs(s.x1 - s.x2) < 0.6f) segments += s
            }
            current.clear()
        }
    }
}
