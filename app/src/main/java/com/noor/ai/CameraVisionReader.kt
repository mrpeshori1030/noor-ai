package com.noor.ai

import android.content.Context
import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

object CameraVisionReader {

    fun readTextFromBitmap(
        context: Context,
        bitmap: Bitmap,
        onResult: (String) -> Unit
    ) {
        val image = InputImage.fromBitmap(bitmap, 0)
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_TOOLS_OPTIONS)

        recognizer.process(image)
            .addOnSuccessListener { visionText ->
                val extracted = visionText.text.trim()
                if (extracted.isNotEmpty()) {
                    onResult(extracted)
                } else {
                    onResult("Camera mein saaf text nazar nahi aaya, qareeb la kar dobara koshish karein.")
                }
            }
            .addOnFailureListener {
                onResult("Text parhne mein masla aaya, dobara koshish karein.")
            }
    }
}
