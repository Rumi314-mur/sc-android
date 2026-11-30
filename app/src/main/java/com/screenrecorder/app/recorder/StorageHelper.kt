package com.screenrecorder.app.recorder

import android.os.Environment
import android.os.StatFs

object StorageHelper {

    /** Minimum free space required to safely start and finalize an MP4 recording (100 MB). */
    const val MIN_REQUIRED_BYTES: Long = 100L * 1024L * 1024L

    fun getAvailableStorageBytes(): Long {
        return try {
            val stats = StatFs(Environment.getExternalStorageDirectory().path)
            stats.availableBytes
        } catch (_: Exception) {
            0L
        }
    }

    fun hasSufficientStorage(): Boolean {
        return getAvailableStorageBytes() >= MIN_REQUIRED_BYTES
    }
}
