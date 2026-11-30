package com.phonelink.app.feature.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** On-device text recognition (MLKit). Runs synchronously for the command thread. */
object Ocr {
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    fun fromBitmap(bmp: Bitmap): String {
        val image = InputImage.fromBitmap(bmp, 0)
        val latch = CountDownLatch(1)
        var out = ""
        recognizer.process(image)
            .addOnSuccessListener { out = it.text; latch.countDown() }
            .addOnFailureListener { latch.countDown() }
        latch.await(15, TimeUnit.SECONDS)
        return out
    }

    fun fromFile(path: String): String {
        val bmp = BitmapFactory.decodeFile(path) ?: return ""
        return fromBitmap(bmp)
    }

    fun fromUri(ctx: Context, uri: Uri): String {
        val image = InputImage.fromFilePath(ctx, uri)
        val latch = CountDownLatch(1)
        var out = ""
        recognizer.process(image)
            .addOnSuccessListener { out = it.text; latch.countDown() }
            .addOnFailureListener { latch.countDown() }
        latch.await(15, TimeUnit.SECONDS)
        return out
    }
}
