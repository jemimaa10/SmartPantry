package com.example.mts.ui.common

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayOutputStream
import kotlin.math.max
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody

private const val JPEG_QUALITY = 85

/** Downscales and rotates upright so uploads stay small and within the server limit. */
fun prepareImage(context: Context, uri: Uri, maxEdge: Int = 1600): ByteArray {
    val resolver = context.contentResolver
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }

    var sample = 1
    while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxEdge) sample *= 2
    val bitmap = resolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
    } ?: error("Unreadable image")

    val orientation = resolver.openInputStream(uri)?.use {
        ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    } ?: ExifInterface.ORIENTATION_NORMAL
    val degrees = when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> 90f
        ExifInterface.ORIENTATION_ROTATE_180 -> 180f
        ExifInterface.ORIENTATION_ROTATE_270 -> 270f
        else -> 0f
    }

    val scale = minOf(1f, maxEdge.toFloat() / max(bitmap.width, bitmap.height))
    val matrix = Matrix().apply {
        postScale(scale, scale)
        postRotate(degrees)
    }
    val upright = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    return ByteArrayOutputStream().use {
        upright.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it)
        it.toByteArray()
    }
}


/** Wraps JPEG bytes as the multipart "image" field the API expects. */
fun jpegPart(bytes: ByteArray): MultipartBody.Part =
    MultipartBody.Part.createFormData("image", "image.jpg", bytes.toRequestBody("image/jpeg".toMediaType()))
