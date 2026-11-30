package com.screenrecorder.app.data

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.Size
import com.screenrecorder.app.model.RecordingItem
import com.screenrecorder.app.model.SortOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

data class PendingVideo(
    val uri: Uri,
    val displayName: String,
    val pfd: ParcelFileDescriptor
)

class MediaStoreRepository(private val context: Context) {

    companion object {
        const val RECORDINGS_SUBFOLDER = "ScreenRecorder"
        val RECORDINGS_RELATIVE_PATH: String =
            "${Environment.DIRECTORY_MOVIES}/$RECORDINGS_SUBFOLDER"
        private const val MIME_TYPE_MP4 = "video/mp4"
    }

    private val contentResolver get() = context.contentResolver

    @Throws(IOException::class)
    fun createPendingVideo(displayName: String): PendingVideo {
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Video.Media.MIME_TYPE, MIME_TYPE_MP4)
            put(MediaStore.Video.Media.RELATIVE_PATH, RECORDINGS_RELATIVE_PATH)
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }

        val uri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("Unable to create MediaStore video entry.")

        val pfd = try {
            contentResolver.openFileDescriptor(uri, "w")
                ?: throw IOException("Unable to open file descriptor for recording.")
        } catch (e: Exception) {
            deleteVideoSync(uri)
            throw IOException("Failed to open output file: ${e.message}", e)
        }

        return PendingVideo(uri = uri, displayName = displayName, pfd = pfd)
    }

    fun finalizeVideo(uri: Uri) {
        try {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.IS_PENDING, 0)
            }
            contentResolver.update(uri, values, null, null)
        } catch (_: Exception) {
            // Best-effort finalization; avoid crashing during teardown.
        }
    }

    fun deleteVideoSync(uri: Uri): Boolean {
        return try {
            contentResolver.delete(uri, null, null) > 0
        } catch (_: Exception) {
            false
        }
    }

    suspend fun deleteVideo(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        deleteVideoSync(uri)
    }

    suspend fun renameVideo(uri: Uri, rawNewName: String): Result<String> =
        withContext(Dispatchers.IO) {
            val sanitized = rawNewName
                .trim()
                .replace(Regex("[\\\\/:*?\"<>|]"), "_")
                .removeSuffix(".mp4")
                .removeSuffix(".MP4")
                .trim()

            if (sanitized.isEmpty()) {
                return@withContext Result.failure(
                    IllegalArgumentException("File name cannot be empty.")
                )
            }

            val finalName = "$sanitized.mp4"
            return@withContext try {
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, finalName)
                }
                val updated = contentResolver.update(uri, values, null, null)
                if (updated > 0) {
                    Result.success(finalName)
                } else {
                    Result.failure(IOException("Could not rename recording."))
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun loadRecordings(sortOrder: SortOrder): List<RecordingItem> =
        withContext(Dispatchers.IO) {
            val items = mutableListOf<RecordingItem>()
            val projection = arrayOf(
                MediaStore.Video.Media._ID,
                MediaStore.Video.Media.DISPLAY_NAME,
                MediaStore.Video.Media.DURATION,
                MediaStore.Video.Media.SIZE,
                MediaStore.Video.Media.DATE_ADDED
            )
            val selection = "${MediaStore.Video.Media.RELATIVE_PATH} LIKE ? AND " +
                "${MediaStore.Video.Media.IS_PENDING} = 0"
            val selectionArgs = arrayOf("$RECORDINGS_RELATIVE_PATH%")
            val sortClause = when (sortOrder) {
                SortOrder.NEWEST_FIRST -> "${MediaStore.Video.Media.DATE_ADDED} DESC"
                SortOrder.OLDEST_FIRST -> "${MediaStore.Video.Media.DATE_ADDED} ASC"
            }

            try {
                contentResolver.query(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    projection,
                    selection,
                    selectionArgs,
                    sortClause
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                    val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                    val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                    val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                    val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)

                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idCol)
                        val name = cursor.getString(nameCol) ?: "Recording_$id.mp4"
                        val duration = cursor.getLong(durationCol)
                        val size = cursor.getLong(sizeCol)
                        val dateAdded = cursor.getLong(dateCol)
                        val contentUri = ContentUris.withAppendedId(
                            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                            id
                        )
                        items.add(
                            RecordingItem(
                                id = id,
                                uri = contentUri,
                                displayName = name,
                                durationMs = duration,
                                sizeBytes = size,
                                dateAddedSeconds = dateAdded
                            )
                        )
                    }
                }
            } catch (_: Exception) {
                // Return empty list gracefully if MediaStore query fails.
            }

            items
        }

    suspend fun loadThumbnail(uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
        try {
            contentResolver.loadThumbnail(uri, Size(320, 180), null)
        } catch (_: Exception) {
            null
        }
    }
}
