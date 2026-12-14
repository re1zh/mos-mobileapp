package ru.mos.food

import android.content.Context
import android.util.Log
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

// Keep registration independent of Activity recreation and early navigation away.
internal object CatalogRegistration {
    private val requested = AtomicBoolean()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun ensure(applicationContext: Context) {
        if (!requested.compareAndSet(false, true)) return
        scope.launch {
            try {
                CatalogSyncWorker.schedule(applicationContext)
            } catch (e: RuntimeException) {
                requested.set(false)
                Log.e("CatalogSync", "Cannot enqueue catalog refresh", e)
            }
        }
    }
}
