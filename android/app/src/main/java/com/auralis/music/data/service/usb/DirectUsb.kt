package com.auralis.music.data.service.usb

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import com.auralis.music.data.service.PcmSpec
import kotlinx.coroutines.flow.MutableStateFlow

internal data class DacOptions(
    val bits: Int? = null,
    val volume: UsbVolumeMode = UsbVolumeMode.HARDWARE,
    val convert: Boolean = false,
    val lead: Int = 0,
    val reconnect: Boolean = false,
    val autoReconnect: Boolean = false
)
internal data class UsbTarget(
    val device: UsbDevice?, val options: DacOptions,
    val android: android.media.AudioDeviceInfo? = null, val wired: Boolean = false
) {
    val name get() = device?.productName ?: android?.productName?.toString() ?: "USB DAC"
    val bits get() = options.bits
}
internal data class DirectState(
    val devices: List<UsbDevice> = emptyList(),
    val selected: UsbTarget? = null,
    val pending: Boolean = false,
    val setup: UsbDevice? = null,
    val message: String? = null,
    val input: PcmSpec? = null,
    val wire: UsbDescriptors.OutputFormat? = null,
    val exact: Boolean = true,
    val status: BitPerfectOutput.Status = BitPerfectOutput.Status(),
    val level: Float? = null,
    val underruns: Int = 0,
    val bufferFrames: Long = 0
) {
    fun verdict(sourceBits: Int?, codec: String?): String = when {
        wire == null -> "Waiting for the audio device."
        codec?.startsWith("DSD") == true -> "DSD converted to PCM."
        status.dacLimited -> "Converted to fit the device. Output is not bit-perfect."
        (sourceBits ?: 0) > status.sourceBits -> "Decoder precision is lower than the source."
        status.appliedGain != 1f -> "Digital gain changes the samples."
        !exact -> "Float samples were rounded to integer PCM."
        input?.rate != wire.sampleRate || input.channels != wire.channels -> "PCM format changed."
        !(status.dacOutputVerified || status.androidMixerOutputVerified || status.exclusiveOutputVerified) ->
            "Waiting for the driver to confirm playback."
        else -> "Exact decoded PCM sent to the output driver."
    }
}

/** USB grants and manual selection last only for the attached device. */
internal class DirectUsb(private val app: Context, private val restart: (Boolean) -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    val audio = app.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
    private val prefs = app.getSharedPreferences("audio.dac", Context.MODE_PRIVATE)
    @Volatile var transport: UsbDirectTransport? = null
    private val controls = java.util.concurrent.Executors.newSingleThreadExecutor()
    private var reconnectKey: String? = null
    private var reconnectUnit: String? = null
    private var activeUnit: String? = null
    private var setupOnly = false

    private fun key(device: UsbDevice) = "${device.vendorId}-${device.productId}-${device.productName}"
    private fun unitKey(device: UsbDevice): String {
        if (manager?.hasPermission(device) != true) return key(device)
        val serial = runCatching { device.serialNumber }.getOrNull()?.takeIf { it.isNotBlank() }
        return if (serial == null) key(device) else key(device) + "-" +
            java.util.UUID.nameUUIDFromBytes(serial.toByteArray())
    }
    fun options(device: UsbDevice): DacOptions {
        val k = unitKey(device).takeIf { prefs.contains("$it.bits") } ?: key(device)
        return DacOptions(prefs.getInt("$k.bits", 0).takeIf { it == 24 || it == 32 },
            if (prefs.getBoolean("$k.software", false)) UsbVolumeMode.SOFTWARE else UsbVolumeMode.HARDWARE,
            prefs.getBoolean("$k.convert", false), prefs.getInt("$k.lead", 0),
            prefs.getBoolean("$k.reopen", false), prefs.getBoolean("$k.auto", false))
    }
    fun saved(device: UsbDevice, kind: VolumeKind) =
        prefs.getFloat("${unitKey(device)}.$kind", -1f).takeIf { it >= 0 }
    fun volume(level: Float) {
        val active = transport ?: return
        val device = target?.device ?: return
        val value = level.coerceIn(0f, 1f)
        controls.execute {
            if (transport !== active) return@execute
            try {
                val hardware = active.volume
                val applied = when {
                    hardware != null -> DacVolume.fractionOf(active.setVolume(DacVolume.dbOf(hardware, value)))
                    active.softwareVolume -> value.also { active.softwareLevel = it }
                    else -> return@execute
                }
                val kind = if (hardware != null) VolumeKind.DIRECT_HARDWARE else VolumeKind.DIRECT_SOFTWARE
                prefs.edit().putFloat("${unitKey(device)}.$kind", applied).apply()
                main.post { if (transport === active) state.value = state.value.copy(level = applied) }
            } catch (_: Exception) {
                main.post { if (transport === active) disable("DAC volume adjustment failed") }
            }
        }
    }

    val manager = app.getSystemService(Context.USB_SERVICE) as? UsbManager
    val state = MutableStateFlow(DirectState())
    val target get() = state.value.selected
    private val permission = "${app.packageName}.DIRECT_USB_PERMISSION"
    private var waiting: UsbTarget? = null
    private var requestId = 0
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            refresh()
            if (intent.action != permission || intent.getIntExtra("request", -1) != requestId) return
            val candidate = waiting ?: return
            waiting = null
            if (manager?.hasPermission(requireNotNull(candidate.device)) == true) granted(candidate)
            else state.value = state.value.copy(pending = false, message = "USB access denied")
        }
    }

    init {
        OutputDiagnostics.context = app.applicationContext
        if (manager != null) {
            ContextCompat.registerReceiver(app, receiver, IntentFilter(permission).apply {
                addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
                addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            }, ContextCompat.RECEIVER_NOT_EXPORTED)
            refresh()
        }
    }

    fun refresh() {
        val devices = manager?.deviceList?.values.orEmpty().filter { device ->
            (0 until device.interfaceCount).any { index ->
                val iface = device.getInterface(index)
                iface.interfaceClass == UsbConstants.USB_CLASS_AUDIO && iface.interfaceSubclass == 2 &&
                    (0 until iface.endpointCount).any {
                        val ep = iface.getEndpoint(it)
                        ep.direction == UsbConstants.USB_DIR_OUT && ep.type == UsbConstants.USB_ENDPOINT_XFER_ISOC
                    }
            }
        }
        state.value = state.value.copy(devices = devices, setup = state.value.setup?.takeIf { it in devices })
        val current = target ?: waiting
        if (current == null && reconnectKey != null) {
            devices.singleOrNull { key(it) == reconnectKey }?.let {
                reconnectKey = null
                request(it, options(it), reconnecting = true)
            }
        } else if (current?.device != null && current.device !in devices) {
            val unit = activeUnit
            transport?.markDetached()
            disable("USB DAC disconnected")
            if (current.options.autoReconnect && current.options.volume != UsbVolumeMode.FIXED) {
                reconnectKey = key(current.device)
                reconnectUnit = unit
            }
        }
    }

    fun setup(device: UsbDevice) = request(device, DacOptions(), configure = true)
    fun dismissSetup() { state.value = state.value.copy(setup = null) }

    private fun granted(candidate: UsbTarget) {
        val device = requireNotNull(candidate.device)
        val expected = reconnectUnit
        reconnectUnit = null
        when {
            setupOnly -> state.value = state.value.copy(setup = device, pending = false, message = null)
            expected != null && expected != unitKey(device) -> disable("Different DAC connected. Set it up before playing.")
            expected != null -> activate(candidate.copy(options = options(device)))
            else -> activate(candidate)
        }
    }

    fun request(device: UsbDevice, options: DacOptions, configure: Boolean = false, reconnecting: Boolean = false) {
        reconnectKey = null
        val usb = manager ?: return
        refresh()
        if (device !in state.value.devices || waiting != null || target != null) return
        if (!reconnecting) reconnectUnit = null
        setupOnly = configure
        val candidate = UsbTarget(device, options)
        if (usb.hasPermission(device)) return granted(candidate)
        waiting = candidate
        state.value = state.value.copy(pending = true, message = "Waiting for USB permission")
        val id = ++requestId
        val intent = Intent(permission).setPackage(app.packageName).putExtra("request", id)
        try {
            usb.requestPermission(device, PendingIntent.getBroadcast(app, id, intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT))
        } catch (_: RuntimeException) {
            disable("Unable to request USB access")
        }
    }

    fun requestAndroid(id: Int, wired: Boolean, convert: Boolean) {
        val route = audio.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { it.id == id }
        if (route == null) {
            disable("Selected audio output disconnected")
            return
        }
        activate(UsbTarget(null, DacOptions(convert = convert), route, wired))
    }

    private fun activate(candidate: UsbTarget) {
        reconnectKey = null
        candidate.device?.let {
            val k = unitKey(it)
            activeUnit = k
            val o = candidate.options
            prefs.edit().putInt("$k.bits", o.bits ?: 0).putBoolean("$k.software", o.volume == UsbVolumeMode.SOFTWARE)
                .putBoolean("$k.convert", o.convert).putInt("$k.lead", o.lead).putBoolean("$k.reopen", o.reconnect)
                .putBoolean("$k.auto", o.autoReconnect && o.volume != UsbVolumeMode.FIXED).apply()
        }
        OutputDiagnostics.latest.value = ""
        state.value = DirectState(state.value.devices, candidate, message = "Waiting for decoded PCM")
        restart(true)
    }

    fun disable(reason: String? = null) {
        reconnectKey = null
        activeUnit = null
        reconnectUnit = null
        val wasActive = target != null
        waiting = null
        state.value = DirectState(state.value.devices, message = reason)
        if (wasActive) restart(false)
    }

    fun update(owner: UsbTarget, change: (DirectState) -> DirectState) {
        main.post { if (target === owner) state.value = change(state.value) }
    }

    fun fail(owner: UsbTarget, reason: String) {
        main.post { if (target === owner) disable(reason) }
    }

    fun release() {
        controls.shutdownNow()
        if (manager != null) app.unregisterReceiver(receiver)
        waiting = null
        state.value = DirectState()
    }
}
