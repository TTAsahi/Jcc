package com.example.phoneagent.capture

import android.graphics.Bitmap
import com.example.phoneagent.core.capture.Retention
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 帧图片落盘（SPEC 二.1：原图与发送图落盘，不存进 Room）。 */
class FrameStore(private val filesDir: File) {

    /** 返回写入的文件；失败抛 IOException。预览目录只保留最近 KEEP_PREVIEW_FILES 个文件。 */
    fun saveJpeg(target: SaveTarget, timestampMs: Long, kind: String, bitmap: Bitmap, quality: Int): File {
        val dir = File(filesDir, "frames/${target.dirName}")
        if (!dir.exists() && !dir.mkdirs()) throw IOException("无法创建目录 ${dir.path}")
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date(timestampMs))
        val file = File(dir, "${stamp}_$kind.jpg")
        file.outputStream().buffered().use { out ->
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)) {
                throw IOException("JPEG 压缩失败")
            }
        }
        if (target == SaveTarget.PREVIEW) trimPreview(dir)
        return file
    }

    private fun trimPreview(dir: File) {
        val names = dir.list()?.toList() ?: return
        for (name in Retention.filesToDelete(names, KEEP_PREVIEW_FILES)) {
            File(dir, name).delete()
        }
    }

    companion object {
        /** 每帧 2 个文件（原图 + 发送图），保留最近 30 帧。 */
        const val KEEP_PREVIEW_FILES = 60
    }
}
