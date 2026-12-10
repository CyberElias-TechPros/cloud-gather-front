package com.cloudgather.app.transfer

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.app.NotificationCompat
import androidx.work.*
import com.cloudgather.app.CloudGatherApplication
import com.cloudgather.app.MainActivity
import com.cloudgather.app.R
import com.cloudgather.app.data.ApiClient
import com.cloudgather.app.data.json
import com.cloudgather.app.data.rows
import com.cloudgather.app.data.text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import java.io.File
import java.io.IOException

/**
 * Background transfer engine.
 *
 * • Persisted URI grants (never file paths, never credentials) cross the
 *   WorkManager boundary.
 * • Files above the single-request limit use the resumable multipart API.
 * • Resume points are written to the server (`/api/transfers/checkpoints`) so a
 *   transfer interrupted by process death continues from the last confirmed
 *   part instead of restarting or duplicating work.
 * • Upload creation is never silently retried after an ambiguous failure, so a
 *   lost response cannot create duplicate files.
 */
class TransferWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val app = applicationContext as CloudGatherApplication
        val owner = inputData.getString("owner")
        if (owner == null || owner != app.vault.owner || app.vault.token == null) {
            return@withContext Result.failure(workDataOf("error" to "Sign in again before transferring files."))
        }
        // Capture this session. A queued transfer can never adopt another account's credentials.
        val sessionToken = app.vault.token
        val api = ApiClient(token = { sessionToken?.takeIf { app.vault.owner == owner } })
        val entryId = inputData.getString("entry") ?: id.toString()

        try {
            setForeground(foreground())
            when (inputData.getString("kind")) {
                "download" -> download(app, api)
                "delete" -> deleteManaged(app, api)
                else -> upload(app, api, owner)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            app.transfers.remove(entryId)
            Result.failure(workDataOf("error" to (e.message ?: "Transfer failed. Select the file again to retry.")))
        }
    }

    /* --------------------------------------------------------------- upload */

    private suspend fun upload(app: CloudGatherApplication, api: ApiClient, owner: String): Result {
        val uri = Uri.parse(inputData.getString("uri") ?: error("Document is unavailable"))
        val resolver = app.contentResolver
        var name = inputData.getString("name") ?: "upload"
        var size = -1L
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use {
            if (it.moveToFirst()) {
                name = it.getString(0) ?: name
                if (!it.isNull(1)) size = it.getLong(1)
            }
        }
        val mime = resolver.getType(uri) ?: "application/octet-stream"
        val parent = inputData.getString("parent")
        val replace = inputData.getString("replace")
        val entryId = inputData.getString("entry") ?: id.toString()

        if (size > 8L * 1024 * 1024) {
            return resumableUpload(app, api, uri, name, size, mime, parent, replace, entryId, owner)
        }

        val source = object : RequestBody() {
            override fun contentType() = mime.toMediaTypeOrNull()
            override fun contentLength() = size
            override fun writeTo(sink: BufferedSink) {
                resolver.openInputStream(uri)?.use { input ->
                    val bytes = ByteArray(64 * 1024)
                    var total = 0L
                    var last = -1
                    while (true) {
                        if (isStopped) throw IOException("Upload cancelled")
                        val read = input.read(bytes)
                        if (read == -1) break
                        sink.write(bytes, 0, read)
                        total += read
                        val percent = if (size > 0) (total * 100 / size).toInt() else 0
                        if (percent != last) {
                            last = percent
                            setProgressAsync(workDataOf("percent" to percent))
                        }
                    }
                } ?: throw IOException("File permission expired. Select the file again.")
            }
        }
        val body = MultipartBody.Builder().setType(MultipartBody.FORM).addFormDataPart("file", name, source)
        parent?.let { body.addFormDataPart("parent_folder_id", it) }
        replace?.let { body.addFormDataPart("replace_file_id", it) }
        api.execute(api.request("/files/upload", "POST", body.build())).use { api.check(it) }
        app.transfers.remove(entryId)
        return Result.success(workDataOf("percent" to 100, "name" to name))
    }

    private suspend fun resumableUpload(
        app: CloudGatherApplication,
        api: ApiClient,
        uri: Uri,
        name: String,
        size: Long,
        mime: String,
        parent: String?,
        replace: String?,
        entryId: String,
        owner: String,
    ): Result {
        val resolver = app.contentResolver
        val fingerprint = TransferStore.fingerprint(name, size, uri.toString())
        val deviceId = app.prefs.deviceId

        // Find a server-side checkpoint for this exact document.
        var partSize = 8 * 1024 * 1024
        val completed = sortedSetOf<Int>()
        var uploadId: String? = null
        var bytesAlreadySent = 0L
        val checkpoint = runCatching {
            api.get("/transfers/checkpoints?device_id=${Uri.encode(deviceId)}&fingerprint=${Uri.encode(fingerprint)}")
                .rows("checkpoints").firstOrNull()
        }.getOrNull()
        if (checkpoint != null) {
            val candidate = checkpoint.text("upload_id")
            val session = runCatching { api.get("/uploads").rows("uploads").firstOrNull { it.text("id") == candidate } }.getOrNull()
            if (session != null) {
                uploadId = candidate
                // The resumable API uses a fixed 8 MiB part size for resumed sessions.
                partSize = 8 * 1024 * 1024
                checkpoint.optJSONArray("parts_done")?.let { arr -> (0 until arr.length()).forEach { completed.add(arr.optInt(it)) } }
                bytesAlreadySent = checkpoint.optLong("bytes_sent")
                setProgressAsync(workDataOf("percent" to (bytesAlreadySent * 100 / size).toInt().coerceIn(0, 99), "resumed" to true))
            } else {
                // The previous session expired server-side: remove the stale
                // checkpoint and start a clean session for the same document.
                runCatching { api.delete("/transfers/checkpoints/${checkpoint.text("id")}") }
            }
        }
        if (uploadId == null) {
            val created = api.post(
                "/uploads",
                json(
                    "filename" to name, "size" to size, "mime_type" to mime,
                    "parent_folder_id" to parent, "replace_file_id" to replace,
                ),
            )
            val session = created.getJSONObject("upload")
            uploadId = session.getString("id")
            partSize = session.getInt("part_size").coerceIn(1, 16 * 1024 * 1024)
            completed.clear()
            bytesAlreadySent = 0
            saveCheckpoint(api, deviceId, fingerprint, uploadId, completed, 0, size, name)
        }
        require(partSize in 1..(16 * 1024 * 1024)) { "Server returned an unsupported part size" }

        var completing = false
        try {
            resolver.openInputStream(uri)?.use { input ->
                val buffer = ByteArray(partSize)
                var part = 1
                var sent = 0L
                while (sent < size) {
                    if (isStopped) throw IOException("Upload cancelled")
                    val expected = minOf(partSize.toLong(), size - sent).toInt()
                    if (part in completed) {
                        // Already stored server-side: skip without re-sending.
                        var skipped = 0L
                        while (skipped < expected) {
                            val skippedNow = input.skip(expected - skipped)
                            if (skippedNow <= 0) throw IOException("The selected file changed. Select it again.")
                            skipped += skippedNow
                        }
                        sent += expected
                        part++
                        continue
                    }
                    var used = 0
                    while (used < expected) {
                        val read = input.read(buffer, used, expected - used)
                        if (read < 0) throw IOException("The selected file changed. Select it again.")
                        used += read
                    }
                    api.execute(
                        api.request(
                            "/uploads/$uploadId/parts/$part", "PUT",
                            buffer.toRequestBody("application/octet-stream".toMediaTypeOrNull(), 0, used),
                        ),
                    ).use { api.check(it) }
                    completed.add(part)
                    saveCheckpoint(api, deviceId, fingerprint, uploadId, completed, sent + used, size, name)
                    sent += used
                    part++
                    setProgressAsync(workDataOf("percent" to (sent * 100 / size).toInt().coerceIn(0, 99)))
                }
                require(input.read() == -1) { "The selected file changed during upload." }
            } ?: throw IOException("Cannot read the selected file")

            completing = true
            api.post("/uploads/$uploadId/complete")
            runCatching { api.get("/transfers/checkpoints?device_id=${Uri.encode(deviceId)}&fingerprint=${Uri.encode(fingerprint)}").rows("checkpoints").forEach { api.delete("/transfers/checkpoints/${it.text("id")}") } }
            app.transfers.remove(entryId)
            return Result.success(workDataOf("percent" to 100, "name" to name))
        } catch (e: Exception) {
            // Never abort after completion may have committed: a lost response is
            // ambiguous, and an automatic retry could duplicate or delete good data.
            if (!completing) runCatching { api.delete("/uploads/$uploadId") }
            throw e
        }
    }

    private suspend fun saveCheckpoint(
        api: ApiClient, deviceId: String, fingerprint: String, uploadId: String,
        parts: Set<Int>, bytes: Long, total: Long, name: String,
    ) {
        runCatching {
            api.put(
                "/transfers/checkpoints",
                json(
                    "device_id" to deviceId, "fingerprint" to fingerprint, "upload_id" to uploadId,
                    "parts" to parts.toList(), "bytes_sent" to bytes, "total_bytes" to total, "filename" to name,
                ),
            )
        }
    }

    /* ------------------------------------------------------------- download */

    private suspend fun download(app: CloudGatherApplication, api: ApiClient): Result {
        val uri = Uri.parse(inputData.getString("uri") ?: error("Destination is unavailable"))
        val storedPath = inputData.getString("path") ?: error("Missing download")
        val path = if (storedPath.startsWith("vault:")) {
            app.vault.get("download:${storedPath.removePrefix("vault:")}") ?: error("Link permission expired. Open the link again.")
        } else storedPath
        val resolver = app.contentResolver
        api.execute(api.request(path)).use { response ->
            api.check(response)
            val body = response.body ?: error("Empty download")
            // SAF owns the destination. No MANAGE_EXTERNAL_STORAGE / broad media permission.
            resolver.openOutputStream(uri, "wt")?.use { output ->
                body.byteStream().use { input ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    var last = -1
                    while (true) {
                        if (isStopped) throw IOException("Download cancelled")
                        val count = input.read(buffer)
                        if (count == -1) break
                        output.write(buffer, 0, count)
                        total += count
                        val percent = if (body.contentLength() > 0) (total * 100 / body.contentLength()).toInt() else 0
                        if (last != percent) {
                            last = percent
                            setProgressAsync(workDataOf("percent" to percent))
                        }
                    }
                }
            } ?: error("Could not open the selected destination")
        }
        inputData.getString("path")?.takeIf { it.startsWith("vault:") }
            ?.let { app.vault.remove("download:${it.removePrefix("vault:")}") }
        if (inputData.getBoolean("staged", false)) {
            // Staged shares are owned by us. Persisted SAF documents are never deleted.
            runCatching { resolver.delete(uri, null, null) }
        }
        app.transfers.remove(inputData.getString("entry") ?: id.toString())
        return Result.success(workDataOf("percent" to 100, "name" to inputData.getString("name")))
    }

    /* --------------------------------------------------------- delete stale */

    private suspend fun deleteManaged(app: CloudGatherApplication, api: ApiClient): Result {
        val uploadId = inputData.getString("upload_id") ?: return Result.success()
        runCatching { api.delete("/uploads/$uploadId") }
        app.transfers.remove(inputData.getString("entry") ?: id.toString())
        return Result.success()
    }

    /* ------------------------------------------------------------ foreground */

    private fun foreground(): ForegroundInfo {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel("transfers", applicationContext.getString(R.string.channel_transfers), NotificationManager.IMPORTANCE_LOW).apply {
                description = applicationContext.getString(R.string.transfer_channel_description)
                setShowBadge(false)
            }
        )
        val intent = PendingIntent.getActivity(
            applicationContext, 0, Intent(applicationContext, MainActivity::class.java).putExtra("open", "transfers"),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(applicationContext, "transfers")
            .setSmallIcon(R.drawable.ic_cloudgather)
            .setContentTitle(inputData.getString("kind").let { if (it == "download") "Downloading" else "Uploading" })
            .setContentText(inputData.getString("name") ?: "Transferring file")
            .setContentIntent(intent).setOngoing(true).setProgress(0, 0, true)
            .addAction(0, "Cancel", WorkManager.getInstance(applicationContext).createCancelPendingIntent(id))
            .build()
        return ForegroundInfo(id.hashCode(), notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    companion object {
        const val TAG = "transfer"

        /** Queues an upload of a SAF document; `entry` links it to the durable transfer index. */
        fun enqueueUpload(context: Context, uri: Uri, name: String, parent: String? = null, replace: String? = null, entry: String? = null) {
            enqueue(context, uri, "upload", name, parent = parent, replace = replace, entry = entry)
        }

        /** Queues a download to a SAF-created destination document. */
        fun enqueueDownload(context: Context, uri: Uri, name: String, path: String, staged: Boolean = false, entry: String? = null) {
            enqueue(context, uri, "download", name, path = path, staged = staged, entry = entry)
        }

        fun enqueue(
            context: Context,
            uri: Uri,
            kind: String,
            name: String,
            path: String? = null,
            parent: String? = null,
            replace: String? = null,
            staged: Boolean = false,
            entry: String? = null,
        ) {
            val owner = (context.applicationContext as CloudGatherApplication).vault.owner ?: return
            val request = OneTimeWorkRequestBuilder<TransferWorker>()
                .setInputData(
                    workDataOf(
                        "uri" to uri.toString(), "kind" to kind, "name" to name, "path" to path,
                        "parent" to parent, "replace" to replace, "owner" to owner,
                        "staged" to staged, "entry" to (entry ?: java.util.UUID.randomUUID().toString()),
                    )
                )
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .addTag(TAG).addTag("owner:$owner").build()
            WorkManager.getInstance(context).enqueue(request)
        }
    }
}
