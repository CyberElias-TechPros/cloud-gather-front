package com.cloudgather.app.transfer

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.cloudgather.app.CloudGatherApplication
import com.cloudgather.app.data.ApiClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okio.BufferedSink
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Periodic photo backup.
 *
 * Opt-in only. Uses MediaStore as a changelog (id > last seen id), uploads new
 * images and video into a user-chosen CloudGather folder, then records the
 * checkpoint locally so nothing is uploaded twice. The worker never runs while
 * the app is signed out and never touches the network without a live session.
 */
class CameraUploadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val app = applicationContext as CloudGatherApplication
        if (!app.prefs.cameraUpload) return@withContext Result.success()
        val owner = app.vault.owner ?: return@withContext Result.success()
        val sessionToken = app.vault.token ?: return@withContext Result.success()
        val api = ApiClient(token = { sessionToken.takeIf { app.vault.owner == owner } })

        val collection = MediaStore.Files.getContentUri("external")
        // IS_PENDING only exists on Android 10+; minSdk is 26 so guard the column.
        val pending = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q
        val projection = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.MIME_TYPE, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE)
        val since = app.prefs.cameraUploadLastId
        val cursor = app.contentResolver.query(
            collection, projection,
            "${MediaStore.MediaColumns._ID} > ? AND (${MediaStore.MediaColumns.MIME_TYPE} LIKE 'image/%' OR ${MediaStore.MediaColumns.MIME_TYPE} LIKE 'video/%')" +
                (if (pending) " AND ${MediaStore.MediaColumns.IS_PENDING} = 0" else ""),
            arrayOf(since.toString()),
            "${MediaStore.MediaColumns._ID} ASC",
        )
        var uploaded = 0
        var lastId = since
        try {
            cursor?.use { rows ->
                val folder = app.prefs.cameraUploadFolder.ifBlank { null }
                while (rows.moveToNext() && uploaded < 25) {
                    val id = rows.getLong(0)
                    lastId = maxOf(lastId, id)
                    val mime = rows.getString(1) ?: continue
                    val name = rows.getString(2)?.take(200) ?: "IMG_$id"
                    val size = rows.getLong(3)
                    // Skip anything huge; auto-upload should never silently burn a plan.
                    if (size <= 0 || size > 200L * 1024 * 1024) continue
                    val uri = Uri.withAppendedPath(collection, id.toString())
                    val outcome = runCatching { uploadOne(app, api, uri, name, mime, size, folder) }
                    if (outcome.isSuccess) uploaded++
                    else if ((outcome.exceptionOrNull() as? com.cloudgather.app.data.ApiException)?.status == 401) {
                        // Session revoked mid-run: stop cleanly and keep the checkpoint.
                        return@withContext Result.failure()
                    }
                }
            }
        } finally {
            app.prefs.cameraUploadLastId = lastId
        }
        if (uploaded > 0) app.transfers.prune()
        return@withContext Result.success()
    }

    private suspend fun uploadOne(app: CloudGatherApplication, api: ApiClient, uri: Uri, name: String, mime: String, size: Long, folder: String?) {
        val source = object : RequestBody() {
            override fun contentType() = mime.toMediaTypeOrNull()
            override fun contentLength() = size
            override fun writeTo(sink: BufferedSink) {
                app.contentResolver.openInputStream(uri)?.use { input -> input.copyTo(sink.outputStream()) }
                    ?: throw IOException("Media item is no longer readable")
            }
        }
        val body = MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("file", name, source)
        folder?.let { body.addFormDataPart("parent_folder_id", it) }
        api.execute(api.request("/files/upload", "POST", body.build())).use { response -> api.check(response) }
    }

    companion object {
        private const val NAME = "camera-upload"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<CameraUploadWorker>(6, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(NAME)
        }
    }
}

/** One-off camera capture upload, used right after a photo is taken in-app. */
fun uploadCapture(app: CloudGatherApplication, uri: Uri) {
    val name = "IMG_${System.currentTimeMillis()}.jpg"
    val folder = app.prefs.cameraUploadFolder.ifBlank { null }
    TransferWorker.enqueueUpload(app, uri, name, parent = folder)
}
