package com.example.voicespikes.util

import android.content.Context
import java.io.File
import java.io.FileOutputStream

object Assets {
    /** Copies an asset to the app files dir and returns absolute path (required by PyTorch). */
    fun assetFilePath(context: Context, assetName: String): String {
        val file = File(context.filesDir, assetName)
        if (file.exists() && file.length() > 0) return file.absolutePath
        context.assets.open(assetName).use { input ->
            FileOutputStream(file).use { out ->
                val buffer = ByteArray(4 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n <= 0) break
                    out.write(buffer, 0, n)
                }
                out.flush()
            }
        }
        return file.absolutePath
    }
}