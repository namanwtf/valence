package io.github.namanwtf.valence.link

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.util.Log
import io.github.namanwtf.cosmos.ICosmosProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * One provider, bound on demand (spec section 6): the first call binds with an explicit component, calls run off the main
 * thread, and the connection is dropped 60 seconds after the last call. Nothing is polled; while unbound, Valence holds no
 * connection to the provider at all.
 */
class LinkConnection(
    private val context: Context,
    private val component: ComponentName,
    private val scope: CoroutineScope,
) {
    private val lock = Mutex()
    private var binder: ICosmosProvider? = null
    private var connection: ServiceConnection? = null
    private var idle: Job? = null

    /** Sends one request and returns the provider's answer, or null if it could not be reached. Never on the main thread. */
    suspend fun call(request: String): String? = withContext(Dispatchers.IO) {
        val provider = lock.withLock { binder ?: bind() } ?: return@withContext null
        try {
            provider.call(request)
        } catch (e: Exception) {
            // a provider that died or threw: drop the connection, the next call binds again
            Log.w(TAG, "call to ${component.packageName} failed", e)
            lock.withLock { unbindLocked() }
            null
        } finally {
            armIdle()
        }
    }

    private suspend fun bind(): ICosmosProvider? {
        val ready = CompletableDeferred<ICosmosProvider?>()
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, service: IBinder) {
                ready.complete(ICosmosProvider.Stub.asInterface(service))
            }

            override fun onServiceDisconnected(name: ComponentName) {
                binder = null
            }

            override fun onBindingDied(name: ComponentName) {
                scope.launch { lock.withLock { unbindLocked() } }
            }

            override fun onNullBinding(name: ComponentName) {
                ready.complete(null)
            }
        }
        val intent = Intent(io.github.namanwtf.cosmos.CosmosLink.ACTION_LINK).setComponent(component)
        val ok = try {
            context.bindService(intent, conn, Context.BIND_AUTO_CREATE)
        } catch (e: SecurityException) {
            false
        }
        if (!ok) {
            runCatching { context.unbindService(conn) }
            return null
        }
        connection = conn
        val provider = withTimeoutOrNull(BIND_TIMEOUT_MS) { ready.await() }
        if (provider == null) {
            unbindLocked()
            return null
        }
        binder = provider
        return provider
    }

    private fun armIdle() {
        idle?.cancel()
        idle = scope.launch {
            delay(IDLE_MS)
            lock.withLock { unbindLocked() }
        }
    }

    private fun unbindLocked() {
        connection?.let { runCatching { context.unbindService(it) } }
        connection = null
        binder = null
    }

    /** Drops the connection now (the home screen stopped). */
    fun close() {
        idle?.cancel()
        scope.launch { lock.withLock { unbindLocked() } }
    }

    companion object {
        private const val TAG = "ValenceLink"
        const val IDLE_MS = 60_000L
        const val BIND_TIMEOUT_MS = 3_000L
    }
}
