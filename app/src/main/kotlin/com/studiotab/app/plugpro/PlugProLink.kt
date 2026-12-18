package com.studiotab.app.plugpro

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import com.studiotab.engine.plugpro.PlugProProtocol
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

/**
 * Liaison Bluetooth Low Energy MIDI avec le NUX Mighty Plug Pro : recherche, connexion, envoi et réception
 * des trames. Ne sait rien du contenu des messages (voir `engine/plugpro`).
 *
 * Ce code n'a pas pu être essayé avec un vrai Plug Pro au moment de son écriture : la séquence de
 * connexion et le rythme d'envoi (≈ 10 ms entre deux messages) suivent Mightier Amp.
 */
@SuppressLint("MissingPermission") // les droits sont vérifiés par [hasPermissions] avant chaque opération
class PlugProLink(private val context: Context) {

    sealed interface State {
        data object Disconnected : State
        data object Scanning : State
        data class Connecting(val name: String) : State
        data class Ready(val name: String) : State
        data class Failed(val message: String) : State
    }

    data class Found(val address: String, val name: String, val likelyPlugPro: Boolean)

    private val _state = MutableStateFlow<State>(State.Disconnected)
    val state: StateFlow<State> = _state

    private val _found = MutableStateFlow<List<Found>>(emptyList())
    val found: StateFlow<List<Found>> = _found

    private val _incoming = MutableSharedFlow<ByteArray>(extraBufferCapacity = 256)
    val incoming: SharedFlow<ByteArray> = _incoming

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val adapter: BluetoothAdapter? =
        context.getSystemService(BluetoothManager::class.java)?.adapter

    private var gatt: BluetoothGatt? = null
    private var midiChar: BluetoothGattCharacteristic? = null
    private var scanJob: Job? = null
    private var connectTimeout: Job? = null
    private var deviceName = ""

    // File d'envoi : un seul message en vol, un petit délai entre deux.
    private class Out(var bytes: ByteArray, val withResponse: Boolean, val key: Int?)

    private val lock = Any()
    private val queue = ArrayDeque<Out>()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private var writer: Job? = null
    @Volatile private var inFlight = false
    @Volatile private var writeDone: CompletableDeferred<Int>? = null

    fun isSupported(): Boolean = adapter != null

    fun hasPermissions(): Boolean =
        context.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED &&
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    fun isBluetoothOn(): Boolean = adapter?.isEnabled == true

    // ------------------------------------------------------------------ recherche

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val name = result.scanRecord?.deviceName ?: runCatching { result.device.name }.getOrNull() ?: return
            if (name.isBlank()) return
            val likely = name.contains("MIGHTY", ignoreCase = true) || name.contains("PLUG", ignoreCase = true) ||
                name.contains("NUX", ignoreCase = true)
            val item = Found(result.device.address, name, likely)
            _found.value = (_found.value.filter { it.address != item.address } + item)
                .sortedWith(compareByDescending<Found> { it.likelyPlugPro }.thenBy { it.name })
        }

        override fun onScanFailed(errorCode: Int) {
            _state.value = State.Failed("La recherche Bluetooth a échoué (code $errorCode).")
        }
    }

    fun startScan() {
        val bt = adapter ?: return
        if (!hasPermissions() || !bt.isEnabled) return
        val scanner = bt.bluetoothLeScanner ?: return
        stopScan()
        _found.value = emptyList()
        _state.value = State.Scanning
        scanner.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), scanCallback)
        scanJob = scope.launch {
            delay(SCAN_MS)
            stopScan()
        }
    }

    fun stopScan() {
        scanJob?.cancel()
        scanJob = null
        if (hasPermissions()) runCatching { adapter?.bluetoothLeScanner?.stopScan(scanCallback) }
        if (_state.value == State.Scanning) _state.value = State.Disconnected
    }

    // ------------------------------------------------------------------ connexion

    fun connect(address: String, name: String) {
        val bt = adapter ?: return
        if (!hasPermissions() || !bt.isEnabled) return
        stopScan()
        closeGatt()
        deviceName = name
        _state.value = State.Connecting(name)
        val device = runCatching { bt.getRemoteDevice(address) }.getOrNull() ?: run {
            _state.value = State.Failed("Appareil introuvable.")
            return
        }
        gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
        connectTimeout?.cancel()
        connectTimeout = scope.launch {
            delay(CONNECT_MS)
            if (_state.value is State.Connecting) {
                closeGatt()
                _state.value = State.Failed(
                    "Pas de réponse du Plug Pro. Vérifiez qu'il est allumé et proche, et que l'appli MightyAmp est fermée.",
                )
            }
        }
    }

    fun disconnect() {
        closeGatt()
        _state.value = State.Disconnected
    }

    private fun closeGatt() {
        connectTimeout?.cancel()
        writer?.cancel()
        writer = null
        synchronized(lock) { queue.clear() }
        inFlight = false
        midiChar = null
        gatt?.let {
            runCatching { it.disconnect() }
            runCatching { it.close() }
        }
        gatt = null
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (g != gatt) return
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                // Même demande que l'appli officielle : un grand MTU, pour que les gros messages tiennent en un paquet.
                if (!g.requestMtu(512)) g.discoverServices()
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                val wasConnecting = _state.value is State.Connecting
                closeGatt()
                _state.value = if (wasConnecting) {
                    State.Failed(
                        "Connexion impossible (code $status). Fermez l'appli MightyAmp, éteignez puis rallumez le " +
                            "Plug Pro, et réessayez.",
                    )
                } else State.Disconnected
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            if (g == gatt) g.discoverServices()
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (g != gatt) return
            val ch = g.getService(UUID.fromString(PlugProProtocol.MIDI_SERVICE_UUID))
                ?.getCharacteristic(UUID.fromString(PlugProProtocol.MIDI_CHARACTERISTIC_UUID))
            val cccd = ch?.getDescriptor(CCCD)
            if (ch == null || cccd == null) {
                closeGatt()
                _state.value = State.Failed("Ce Bluetooth n'expose pas le service MIDI du Plug Pro. Est-ce le bon appareil ?")
                return
            }
            midiChar = ch
            g.setCharacteristicNotification(ch, true)
            g.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            if (g != gatt) return
            if (status != BluetoothGatt.GATT_SUCCESS) {
                closeGatt()
                _state.value = State.Failed("Activation des notifications refusée (code $status).")
                return
            }
            connectTimeout?.cancel()
            startWriter()
            _state.value = State.Ready(deviceName)
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            _incoming.tryEmit(value.copyOf())
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            writeDone?.complete(status)
        }
    }

    // ------------------------------------------------------------------ envoi

    /**
     * Met un message en file. Avec [key] (numéro de CC), un message encore en attente pour la même clé est
     * remplacé par le plus récent : un curseur déplacé vite n'envoie pas des dizaines de valeurs périmées.
     */
    fun send(bytes: ByteArray, withResponse: Boolean = false, key: Int? = null) {
        synchronized(lock) {
            if (key != null) {
                val pending = queue.firstOrNull { it.key == key }
                if (pending != null) {
                    pending.bytes = bytes
                    return
                }
            }
            queue.addLast(Out(bytes, withResponse, key))
        }
        wake.trySend(Unit)
    }

    fun sendAll(messages: List<ByteArray>, key: (ByteArray) -> Int? = { null }) {
        for (m in messages) send(m, key = key(m))
    }

    /** Attend que la file soit vide et que le dernier message soit parti. */
    suspend fun awaitIdle(timeoutMs: Long = 15_000) {
        withTimeoutOrNull(timeoutMs) {
            while (synchronized(lock) { queue.isNotEmpty() } || inFlight) delay(20)
        }
        delay(150)
    }

    private fun startWriter() {
        writer?.cancel()
        writer = scope.launch {
            while (isActive) {
                val next = synchronized(lock) { queue.removeFirstOrNull() }
                if (next == null) {
                    wake.receive()
                    continue
                }
                inFlight = true
                try {
                    write(next)
                } finally {
                    inFlight = false
                }
            }
        }
    }

    private suspend fun write(m: Out) {
        val g = gatt ?: return
        val ch = midiChar ?: return
        val type = if (m.withResponse) BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        else BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        repeat(MAX_RETRIES) {
            val done = if (m.withResponse) CompletableDeferred<Int>().also { writeDone = it } else null
            val rc = g.writeCharacteristic(ch, m.bytes, type)
            if (rc == BluetoothStatusCodes.SUCCESS) {
                if (done != null) withTimeoutOrNull(1_500) { done.await() }
                delay(if (m.withResponse) AFTER_RESPONSE_MS else BETWEEN_MS)
                return
            }
            if (rc == BluetoothStatusCodes.ERROR_GATT_WRITE_REQUEST_BUSY) {
                delay(15)
            } else {
                return // erreur définitive : message abandonné
            }
        }
    }

    companion object {
        private val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        private const val SCAN_MS = 12_000L
        private const val CONNECT_MS = 15_000L
        private const val BETWEEN_MS = 10L
        private const val AFTER_RESPONSE_MS = 100L
        private const val MAX_RETRIES = 30
    }
}
