package com.demircantv.app.data

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import com.demircantv.core.pair.Pairing
import com.demircantv.core.phone.PhoneForm
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/**
 * "Tabletten liste al" on the TV and "TV'ye gönder" on the tablet (see [Pairing]). The TV listens
 * on the home network and announces itself (NSD, [Pairing.SERVICE_TYPE]); the tablet finds it, or
 * is given its address by hand. What goes over is the lists, encrypted; nothing is kept of the
 * exchange afterwards.
 */
class ListTransfer(private val context: Context, private val settings: SettingsStore, private val scope: CoroutineScope) {

    // ---------------------------------------------------------------- the TV

    sealed interface Receive {
        data object Off : Receive
        data object NoNetwork : Receive
        /** Listening; the address for typing by hand on the tablet. */
        data class Waiting(val address: String, val note: String? = null) : Receive
        data class Code(val code: String) : Receive
        data class Received(val names: List<String>) : Receive
        data object Locked : Receive
    }

    private val _receive = MutableStateFlow<Receive>(Receive.Off)
    val receive: StateFlow<Receive> = _receive.asStateFlow()
    private var receiver: Pairing.Receiver? = null
    private var registration: NsdManager.RegistrationListener? = null
    private val nsd: NsdManager? get() = context.getSystemService(NsdManager::class.java)

    /** Called with the names added, on the main thread, after the lists are saved. */
    var onReceived: ((List<String>) -> Unit)? = null

    fun startReceiving() {
        stopReceiving()
        scope.launch {
            val address = withContext(Dispatchers.IO) { PhoneForm.lanAddress() }
            if (address == null) {
                _receive.value = Receive.NoNetwork
                return@launch
            }
            val r = Pairing.Receiver(object : Pairing.Listener {
                override fun onCode(code: String) {
                    _receive.value = Receive.Code(code)
                }

                override fun onPayload(payload: ByteArray): String? = runBlocking {
                    try {
                        val names = settings.receiveLists(String(payload, Charsets.UTF_8))
                        _receive.value = Receive.Received(names)
                        scope.launch { onReceived?.invoke(names) }
                        null
                    } catch (e: Exception) {
                        e.message ?: "Liste kaydedilemedi."
                    }
                }

                override fun onFailed(message: String, failures: Int) {
                    _receive.update { now -> if (now is Receive.Received) now else Receive.Waiting(addressText, message) }
                }

                override fun onLocked() {
                    unregister()
                    _receive.value = Receive.Locked
                }
            })
            val port = withContext(Dispatchers.IO) { r.start(address) } ?: return@launch
            receiver = r
            addressText = "${address.hostAddress}:$port"
            _receive.value = Receive.Waiting(addressText)
            register(port)
        }
    }

    private var addressText = ""

    fun stopReceiving() {
        receiver?.close()
        receiver = null
        unregister()
        _receive.value = Receive.Off
    }

    private fun register(port: Int) {
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) = Unit
            override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) = Unit // the address by hand still works
            override fun onServiceUnregistered(info: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int) = Unit
        }
        val info = NsdServiceInfo().apply {
            serviceName = "DemircanTV · ${Build.MODEL}"
            serviceType = Pairing.SERVICE_TYPE
            setPort(port)
        }
        runCatching { nsd?.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener) }.onSuccess { registration = listener }
    }

    private fun unregister() {
        registration?.let { l -> runCatching { nsd?.unregisterService(l) } }
        registration = null
    }

    // ---------------------------------------------------------------- the tablet

    data class FoundTv(val name: String, val host: String, val port: Int)

    sealed interface Send {
        data object Off : Send
        /** Looking for TVs; [found] so far. */
        data object Looking : Send
        data class Connecting(val tv: String) : Send
        /** The TV shows six digits: type them. [attempt] 2 and 3 follow a mismatch. */
        data class AskCode(val attempt: Int) : Send
        data object Sent : Send
        data class Failed(val message: String) : Send
    }

    private val _send = MutableStateFlow<Send>(Send.Off)
    val send: StateFlow<Send> = _send.asStateFlow()
    private val _found = MutableStateFlow<List<FoundTv>>(emptyList())
    val found: StateFlow<List<FoundTv>> = _found.asStateFlow()
    private var discovery: NsdManager.DiscoveryListener? = null
    private var code: CompletableDeferred<String?>? = null
    private var sending: Job? = null

    fun startLooking() {
        stopLooking()
        _found.value = emptyList()
        _send.value = Send.Looking
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) = Unit
            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            override fun onServiceFound(info: NsdServiceInfo) = resolve(info)
            override fun onServiceLost(info: NsdServiceInfo) {
                _found.update { list -> list.filterNot { it.name == info.serviceName } }
            }
        }
        runCatching { nsd?.discoverServices(Pairing.SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener) }.onSuccess { discovery = listener }
    }

    /** One resolve at a time (NSD refuses a second while one runs). */
    private val resolving = ArrayDeque<NsdServiceInfo>()
    private var resolveBusy = false

    private fun resolve(info: NsdServiceInfo) {
        synchronized(resolving) {
            resolving.addLast(info)
            if (resolveBusy) return
            resolveBusy = true
        }
        resolveNext()
    }

    @Suppress("DEPRECATION") // resolveService and host: the newer calls need Android 14; the TV is 11
    private fun resolveNext() {
        val next = synchronized(resolving) {
            resolving.removeFirstOrNull().also { if (it == null) resolveBusy = false }
        } ?: return
        val done = object : NsdManager.ResolveListener {
            override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) = resolveNext()
            override fun onServiceResolved(info: NsdServiceInfo) {
                val host = info.host?.hostAddress
                if (host != null) {
                    val tv = FoundTv(info.serviceName.removePrefix("DemircanTV · ").ifBlank { "TV" }, host, info.port)
                    _found.update { list -> list.filterNot { it.name == tv.name } + tv }
                }
                resolveNext()
            }
        }
        runCatching { nsd?.resolveService(next, done) }.onFailure { resolveNext() }
    }

    fun stopLooking() {
        discovery?.let { l -> runCatching { nsd?.stopServiceDiscovery(l) } }
        discovery = null
    }

    /** Sends the lists to [host]:[port]; the digits come through [submitCode]. */
    fun sendTo(name: String, host: String, port: Int) {
        stopLooking()
        sending?.cancel()
        _send.value = Send.Connecting(name)
        sending = scope.launch {
            val payload = settings.listsForTransfer().toByteArray(Charsets.UTF_8)
            val result = withContext(Dispatchers.IO) {
                Pairing.send(host, port, payload) { attempt ->
                    val wait = CompletableDeferred<String?>()
                    code = wait
                    _send.value = Send.AskCode(attempt)
                    runBlocking { wait.await() }
                }
            }
            code = null
            _send.value = when (result) {
                Pairing.Result.Sent -> Send.Sent
                Pairing.Result.WrongCode -> Send.Failed("Kod üç kez tutmadı; hiçbir şey gönderilmedi. TV'de yeniden başlatıp dene.")
                is Pairing.Result.Failed -> Send.Failed(result.message)
            }
        }
    }

    fun submitCode(digits: String?) {
        code?.complete(digits)
    }

    fun stopSending() {
        code?.complete(null)
        sending?.cancel()
        stopLooking()
        _send.value = Send.Off
    }

    companion object {
        /** "192.168.1.20:41234" typed by hand. */
        fun parseAddress(text: String): Pair<String, Int>? {
            val t = text.trim()
            val host = t.substringBeforeLast(':', "").trim()
            val port = t.substringAfterLast(':', "").trim().toIntOrNull()
            return if (host.isNotEmpty() && port != null && port in 1..65535) host to port else null
        }
    }
}
