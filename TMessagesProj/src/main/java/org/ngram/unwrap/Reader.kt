/*
 * This is the source code of Ngram for Android.
 * It is licensed under GNU GPL v. 3 or later.
 */
package org.ngram.unwrap

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.RectF
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.NotFoundException
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import org.telegram.messenger.FileLog
import java.io.File
import java.util.concurrent.TimeUnit

/** Reads the text and the code on a picture. Everything happens on the phone; nothing is sent anywhere. */
internal object Reader {

    private const val SIDE = 1600

    private val texts by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    fun read(file: File): List<Found> {
        val bitmap = open(file) ?: return emptyList()
        try {
            var place: RectF? = null
            val code = code(bitmap) { place = it }
            val other = if (code == null) other(bitmap) else null
            val digits = other?.takeIf { it.barcodeFormat in GOODS }?.text
            return Reading.all(lines(bitmap), code ?: if (digits == null) other?.text else null, place, digits)
        } finally {
            bitmap.recycle()
        }
    }

    private fun open(file: File): Bitmap? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, options)
        val side = maxOf(options.outWidth, options.outHeight)
        if (side < 200) return null
        options.inJustDecodeBounds = false
        options.inSampleSize = 1
        while (side / options.inSampleSize > SIDE) options.inSampleSize *= 2
        return BitmapFactory.decodeFile(file.path, options)
    }

    private fun lines(bitmap: Bitmap): List<Line> {
        val text = try {
            Tasks.await(texts.process(InputImage.fromBitmap(bitmap, 0)), 20, TimeUnit.SECONDS)
        } catch (e: Exception) {
            FileLog.e(e)
            return emptyList()
        }
        val w = bitmap.width.toFloat()
        val h = bitmap.height.toFloat()
        return text.textBlocks.flatMap { it.lines }.mapNotNull { line ->
            line.boundingBox?.let { Line(line.text, RectF(it.left / w, it.top / h, it.right / w, it.bottom / h)) }
        }.sortedWith(compareBy({ (it.place.top * 200).toInt() }, { it.place.left }))
    }

    private val GOODS = setOf(BarcodeFormat.EAN_13, BarcodeFormat.UPC_A)

    /** The codes of goods and tickets. */
    private fun other(bitmap: Bitmap): com.google.zxing.Result? {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return try {
            MultiFormatReader().decode(
                BinaryBitmap(HybridBinarizer(RGBLuminanceSource(bitmap.width, bitmap.height, pixels))),
                mapOf(DecodeHintType.POSSIBLE_FORMATS to GOODS + BarcodeFormat.AZTEC + BarcodeFormat.DATA_MATRIX + BarcodeFormat.PDF_417)
            )
        } catch (_: ReaderException) {
            null
        }
    }

    private fun code(bitmap: Bitmap, at: (RectF) -> Unit): String? {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return try {
            val result = QRCodeReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(bitmap.width, bitmap.height, pixels))), mapOf(DecodeHintType.TRY_HARDER to true))
            val points = result.resultPoints?.filterNotNull().orEmpty()
            if (points.size > 2) {
                val gap = .03f
                at(RectF(points.minOf { it.x } / bitmap.width - gap, points.minOf { it.y } / bitmap.height - gap, points.maxOf { it.x } / bitmap.width + gap, points.maxOf { it.y } / bitmap.height + gap))
            }
            result.text
        } catch (e: NotFoundException) {
            null
        } catch (e: ReaderException) {
            null
        }
    }
}
