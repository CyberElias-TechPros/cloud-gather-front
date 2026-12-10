package com.cloudgather.app.ui

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import com.cloudgather.app.data.CloudFile
import com.cloudgather.app.data.AppViewModel
import com.cloudgather.app.transfer.TransferStore
import com.cloudgather.app.transfer.TransferWorker

/**
 * SAF-backed download flow.
 *
 * The token is bearer authentication, so it can never appear in a URL handed
 * to the system download manager. Instead the user picks a destination and our
 * authenticated worker streams the bytes into that document.
 */
class DownloadController(private val vm: AppViewModel, private val context: Context) {
    private var pending by mutableStateOf<CloudFile?>(null)
    private var launcher: ((String) -> Unit)? = null

    fun install(launch: (String) -> Unit) {
        launcher = launch
    }

    fun start(file: CloudFile) {
        pending = file
        launcher?.invoke(sanitize(file.name))
    }

    fun destination(uri: Uri?) {
        val file = pending ?: return
        pending = null
        if (uri == null) return
        val entry = vm.transfers.newId()
        val path = "/files/${Uri.encode(file.id)}/download"
        vm.transfers.add(
            TransferStore.Entry(entry, vm.vault.owner ?: "", "download", file.name, uri.toString(), path, null, null, System.currentTimeMillis())
        )
        TransferWorker.enqueueDownload(context, uri, file.name, path, entry = entry)
        vm.say("Downloading “${file.name}”…")
    }

    companion object {
        fun sanitize(name: String): String {
            val cleaned = name.replace(Regex("[\\\\/:*?\"<>|\\x00-\\x1f]"), "_").trim().trim('.')
            return cleaned.ifBlank { "download" }.take(120)
        }
    }
}

@Composable
fun rememberDownloader(vm: AppViewModel): Pair<DownloadController, (CloudFile) -> Unit> {
    val context = androidx.compose.ui.platform.LocalContext.current
    val controller = remember(vm) { DownloadController(vm, context) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) {
        controller.destination(it)
    }
    androidx.compose.runtime.LaunchedEffect(controller) {
        controller.install { launcher.launch(it) }
    }
    return controller to { file: CloudFile -> controller.start(file) }
}
