package io.github.namanwtf.valence.link

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.DeadObjectException
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.util.Log
import io.github.namanwtf.cosmos.ICosmosProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * One provider, bound on demand (spec section 6): [connect] binds with an explicit component, calls run off the main thread,
 * and the connection is dropped 60 seconds after the last call. Nothing is polled; while unbound, Valence holds no connection
 * to the provider at all.
 *
 * There is never more than one binding. Every way it can end (the idle minute, [close], the provider dying or its binding
 * dying, a bind that fails, times out or is cancelled) unbinds it, and a callback only ever ends its own binding. Each new
 * binding gets the next [connect] generation, so the owner can open a fresh session on it. [mayBind] is asked just before
 * binding: once the home screen has stopped, nothing binds. [disconnect] drops the binding for now (the home screen stopped);
 * [close] ends this connection for good (another provider was chosen, or Valence is going away): nothing binds after it, not
 * even a bind that was already under way.
 */
class LinkConnection(
    private val context: Context,
    private val component: ComponentName,
    private val scope: CoroutineScope,
    private val mayBind: () -> Boolean,
) {
    /** One bind at a time. */
    private val binding = Mutex()

    /** Guards every field below; callbacks arrive on the main thread, calls on worker threads. */
    private val state = Any()
    private var connection: ServiceConnection? = null
    private var pending: CompletableDeferred<ICosmosProvider?>? = null
    private var binder: ICosmosProvider? = null
    private var generation = 0L
    private var idle: Job? = null
    private var closed = false

    /** The link failed: not bound, the binding ended, or the provider threw or did not answer in time. */
    class Unavailable(message: String, cause: Throwable? = null) : IOException(message, cause)

    /**
     * Binds if not bound yet and returns the binding's generation, which changes each time a new binding is made.
     * Throws [Unavailable] if the provider cannot be bound.
     */
    suspend fun connect(): Long = withContext(Dispatchers.IO) {
        holdIdle()
        val bound = binding.withLock {
            synchronized(state) { if (binder != null) generation else null } ?: bind()
        }
        armIdle()
        bound
    }

    /**
     * Sends one request on binding [generation] (from [connect]) and returns the provider's answer. Throws [Unavailable] if
     * that binding has ended (the next [connect] binds again), the provider threw, or it did not answer in time; a request
     * is never sent on a newer binding than the one asked for. Never on the main thread.
     */
    suspend fun call(request: String, generation: Long): String? = withContext(Dispatchers.IO) {
        val provider = synchronized(state) { binder.takeIf { this@LinkConnection.generation == generation } }
            ?: throw Unavailable("not bound")
        holdIdle()
        try {
            // a provider that never answers must not hold the page: stop waiting, drop the binding, let the call finish alone
            val answer = scope.async(Dispatchers.IO) { runCatching { provider.call(request) } }
            val result = withTimeoutOrNull(CALL_TIMEOUT_MS) { answer.await() } ?: throw Unavailable("no answer in time")
            result.getOrElse { throw Unavailable("call failed", it) }
        } catch (e: Unavailable) {
            // the provider's own text (its exception message) and its package are never logged
            Log.w(TAG, "a call failed: ${e.message}${e.cause?.let { ", " + it::class.java.simpleName }.orEmpty()}")
            dropGeneration(generation)
            throw e
        } finally {
            armIdle()
        }
    }

    /**
     * Reads the file at [uri] (`open`, an attachment of an item) on binding [generation], whole, into memory: never to disk,
     * since the provider sends it decrypted. Null if the provider has no such file, refuses it (locked, busy, not allowed),
     * it is over [maxBytes], or it is not read in time; a provider that died ends this binding. Never on the main thread.
     *
     * A read nobody waits for any more (the caller was cancelled, or it timed out) closes its pipe at once, even one whose
     * `open` is still under way, so the provider stops sending and its file slot is free again.
     */
    suspend fun readFile(uri: String, generation: Long, maxBytes: Long): ByteArray? = withContext(Dispatchers.IO) {
        val provider = synchronized(state) { binder.takeIf { this@LinkConnection.generation == generation } } ?: return@withContext null
        holdIdle()
        val pipe = AtomicReference<ParcelFileDescriptor?>(null)
        val abandoned = AtomicBoolean(false)
        fun abandon() {
            abandoned.set(true)
            pipe.getAndSet(null)?.let { runCatching { it.close() } }
        }
        val read = scope.async(Dispatchers.IO) {
            runCatching {
                val fd = provider.open(uri) ?: return@runCatching null
                pipe.set(fd)
                // left while open() was under way: close now rather than read a file nobody is waiting for
                if (abandoned.get()) {
                    abandon()
                    return@runCatching null
                }
                ParcelFileDescriptor.AutoCloseInputStream(fd).use { input -> readAtMost(input, maxBytes) { !abandoned.get() } }
            }
        }
        try {
            val result = withTimeoutOrNull(FILE_TIMEOUT_MS) { read.await() }
            if (result == null) {
                abandon() // not read in time
                return@withContext null
            }
            result.getOrElse { e ->
                // the provider's own text is never logged
                if (!abandoned.get()) Log.w(TAG, "a file could not be read: ${e::class.java.simpleName}")
                if (e is DeadObjectException) dropGeneration(generation)
                null
            }
        } catch (e: CancellationException) {
            abandon()
            throw e
        } finally {
            armIdle()
        }
    }

    private suspend fun bind(): Long {
        val ready = CompletableDeferred<ICosmosProvider?>()
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, service: IBinder) {
                ready.complete(ICosmosProvider.Stub.asInterface(service))
            }

            // the provider's process died: end this binding rather than let the system start the service again behind it
            override fun onServiceDisconnected(name: ComponentName) = dropConnection(this)

            override fun onBindingDied(name: ComponentName) = dropConnection(this)

            override fun onNullBinding(name: ComponentName) {
                ready.complete(null)
                dropConnection(this)
            }
        }
        val intent = Intent(io.github.namanwtf.cosmos.CosmosLink.ACTION_LINK).setComponent(component)
        synchronized(state) {
            // checked with the lock held, so a close() or a stopping home screen cannot slip in between
            if (closed) throw Unavailable("closed")
            if (!mayBind()) throw Unavailable("not started")
            val ok = try {
                context.bindService(intent, conn, Context.BIND_AUTO_CREATE)
            } catch (e: SecurityException) {
                false
            }
            if (!ok) {
                runCatching { context.unbindService(conn) }
                throw Unavailable("bind refused")
            }
            connection = conn
            pending = ready
        }
        try {
            val provider = withTimeoutOrNull(BIND_TIMEOUT_MS) { ready.await() } ?: throw Unavailable("no binder")
            synchronized(state) {
                if (connection !== conn) throw Unavailable("closed while binding")
                pending = null
                binder = provider
                generation += 1
                return generation
            }
        } catch (e: Throwable) {
            // timed out, closed, or the caller was cancelled while waiting: this binding goes
            dropConnection(conn)
            throw e
        }
    }

    /** The minute without calls starts again from now. */
    private fun armIdle() = synchronized(state) {
        idle?.cancel()
        idle = if (connection == null) null else scope.launch {
            delay(IDLE_MS)
            // checked under the lock: a bind or call that started meanwhile has cancelled this
            synchronized(state) { if (isActive) connection?.let { dropConnection(it) } }
        }
    }

    /** No idle drop while a bind or a call is under way; [armIdle] follows it. */
    private fun holdIdle() = synchronized(state) {
        idle?.cancel()
        idle = null
    }

    /** Ends the binding made by [conn], if it is still the current one. */
    private fun dropConnection(conn: ServiceConnection) = synchronized(state) {
        if (connection !== conn) return@synchronized
        runCatching { context.unbindService(conn) }
        connection = null
        binder = null
        pending?.complete(null)
        pending = null
    }

    /** Ends binding [generation], if it is still the current one (not a newer bind under way). */
    private fun dropGeneration(generation: Long) = synchronized(state) {
        val conn = connection
        if (conn != null && binder != null && this.generation == generation) dropConnection(conn)
    }

    /** Drops the connection now (the home screen stopped); the next [connect] binds again. Synchronous; any thread. */
    fun disconnect() = synchronized(state) {
        holdIdle()
        connection?.let { dropConnection(it) }
    }

    /** Drops the connection and ends this one for good: no bind after it, not even one already under way. Synchronous; any thread. */
    fun close() = synchronized(state) {
        closed = true
        disconnect()
    }

    companion object {
        private const val TAG = "ValenceLink"
        const val IDLE_MS = 60_000L
        const val BIND_TIMEOUT_MS = 3_000L
        const val CALL_TIMEOUT_MS = 10_000L
        const val FILE_TIMEOUT_MS = 15_000L

        /** The whole stream; null when it is longer than [max] bytes, or [wanted] turns false between chunks. */
        internal fun readAtMost(input: InputStream, max: Long, wanted: () -> Boolean = { true }): ByteArray? {
            val out = ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                if (!wanted()) return null
                val n = input.read(buf)
                if (n < 0) return out.toByteArray()
                total += n
                if (total > max) return null
                out.write(buf, 0, n)
            }
        }
    }
}
