package com.cloudgather.app

import android.app.Application
import com.cloudgather.app.data.ApiClient
import com.cloudgather.app.data.Prefs
import com.cloudgather.app.data.SessionVault
import com.cloudgather.app.transfer.TransferStore

class CloudGatherApplication : Application() {
    val vault by lazy { SessionVault(this) }
    val prefs by lazy { Prefs(this) }
    val transfers by lazy { TransferStore(this) }
    val api by lazy { ApiClient({ vault.token }) }

    override fun onCreate() {
        super.onCreate()
        transfers.prune()
    }
}
