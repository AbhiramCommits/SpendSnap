package com.spendsnap.core.receipt

import android.content.Context
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Reads the text on a receipt photo. */
interface ReceiptReader {
    suspend fun read(uri: String): List<TextLine>
}

/** Runs on the phone. The photo is not sent anywhere. */
@Singleton
class MlKitReceiptReader
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : ReceiptReader {
        private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

        override suspend fun read(uri: String): List<TextLine> = readPhoto(uri).straighten()

        suspend fun readPhoto(uri: String): List<PhotoLine> {
            val image = withContext(Dispatchers.IO) { InputImage.fromFilePath(context, Uri.parse(uri)) }
            val text =
                suspendCancellableCoroutine { continuation ->
                    recognizer.process(image)
                        .addOnSuccessListener { continuation.resume(it) }
                        .addOnFailureListener { continuation.resumeWithException(it) }
                }
            return text.textBlocks.flatMap { it.lines }.mapNotNull { line ->
                line.cornerPoints?.let { corners -> PhotoLine(line.text, corners.map { listOf(it.x, it.y) }, line.angle) }
            }
        }
    }
