package com.voicepad.app.transmit

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.edit
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext

/**
 * Acts as a Bluetooth HID keyboard using [BluetoothHidDevice] (API 30+; the
 * non-deprecated [BluetoothHidDevice.registerApp] form requires API 30).
 *
 * [start] registers the app as a boot keyboard, after which the *host* (the
 * computer or tablet) can pair to the phone as a keyboard. [type] then sends
 * one key-down/key-up report pair per character, paced so hosts don't drop
 * keys. The phone cannot initiate the first connection in this role.
 *
 * Every Bluetooth call needs BLUETOOTH_CONNECT on Android 12+; without it the
 * sink reports [SinkStatus.FAILED] instead of throwing.
 */
@RequiresApi(Build.VERSION_CODES.R)
class BluetoothKeyboardSink(context: Context) : KeyboardSink {

    private val context = context.applicationContext

    private val adapter: BluetoothAdapter? =
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    private val _state = MutableStateFlow(
        SinkState(if (adapter == null) SinkStatus.UNAVAILABLE else SinkStatus.IDLE)
    )
    override val state: StateFlow<SinkState> = _state.asStateFlow()

    @Volatile
    private var profile: BluetoothHidDevice? = null

    @Volatile
    private var registered = false

    /** Set by [start], cleared by [stop]; a proxy that binds after [stop] is closed again. */
    @Volatile
    private var wanted = false

    @Volatile
    private var connected: BluetoothDevice? = null

    private val prefs = this.context.getSharedPreferences("keyboard", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())

    /** Computers keyboard mode has connected to, most recent first. */
    @Volatile
    private var known: List<KnownHost> = KnownHosts.decode(prefs.getString(KNOWN_HOSTS, null)).ifEmpty {
        // Earlier builds remembered only the last host's address.
        listOfNotNull(prefs.getString("lastHost", null)?.let { KnownHost(it, it, 0) })
    }

    private val _scan = MutableStateFlow(ScanState())
    override val scan: StateFlow<ScanState> = _scan.asStateFlow()

    private val _notices = MutableSharedFlow<String>(extraBufferCapacity = 8)
    override val notices: SharedFlow<String> = _notices.asSharedFlow()

    /** True once registration has worked in this process (so a later hang isn't "no HID profile"). */
    @Volatile
    private var everRegistered = false

    /**
     * The computer that dropped us and that we're trying to get back, or null.
     * Set by [hostLost]; cleared when it (or anything) connects, or we give up.
     */
    @Volatile
    private var reconnectTo: String? = null

    /** How many reconnect tries [reconnectTo] has had, for [ReconnectPolicy]. */
    private var reconnectAttempt = 0

    private val reconnectRunnable = Runnable { attemptReconnect() }

    /** Times the registration was dropped and redone in a row (reset once it registers). */
    private var reregisterAttempts = 0

    /**
     * A host to connect to once the keyboard is registered, or once the
     * current host has disconnected (switching computers).
     */
    @Volatile
    private var pendingConnect: String? = null

    /** The host [connect] is waiting on, for [connectTimeout]'s message. */
    @Volatile
    private var connectingTo: String? = null

    private val connectTimeout = Runnable {
        val address = connectingTo ?: return@Runnable
        val name = nameOf(address)
        connectingTo = null
        // A reconnect try that didn't land: quietly wait and try again.
        if (address == reconnectTo) {
            scheduleReconnect()
            return@Runnable
        }
        _scan.value = _scan.value.copy(pairing = null)
        if (_state.value.status == SinkStatus.ADVERTISING) {
            _state.value = SinkState(
                SinkStatus.ADVERTISING,
                "Couldn't connect to $name. Make sure its Bluetooth is on and it's nearby; " +
                    "if it was reset, forget it and pair again.",
            )
        }
    }

    /**
     * Some manufacturers ship with the HID Device profile disabled: the proxy
     * request "succeeds" but nothing ever answers. Fail with a clear message
     * instead of sitting in REGISTERING forever.
     */
    private val registrationTimeout = Runnable {
        if (_state.value.status == SinkStatus.REGISTERING) {
            val worked = everRegistered
            stop()
            if (worked) {
                // It registered fine earlier in this session, so the profile exists:
                // this was a re-registration after a reset that didn't come back.
                _state.value = SinkState(SinkStatus.FAILED, "Bluetooth keyboard stopped responding. Turn it on again.")
                return@Runnable
            }
            // Remembered so the keyboard button and its Settings entry stop being offered:
            // this stack has no keyboard role, and nothing but a firmware update adds one.
            prefs.edit { putBoolean(NO_HID_PROFILE, true) }
            _state.value = SinkState(
                SinkStatus.FAILED,
                "This phone didn't enable Bluetooth keyboard mode. Its manufacturer may have " +
                    "turned off the HID Device profile.",
            )
        }
    }

    private val callback = object : BluetoothHidDevice.Callback() {
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) {
            this@BluetoothKeyboardSink.registered = registered
            if (registered && _state.value.status == SinkStatus.REGISTERING) {
                main.removeCallbacks(registrationTimeout)
                everRegistered = true
                reregisterAttempts = 0
                // It works here after all: forget an earlier failed guess.
                prefs.edit { remove(NO_HID_PROFILE) }
                _state.value = SinkState(SinkStatus.ADVERTISING)
                val pending = pendingConnect
                pendingConnect = null
                if (pending != null) connect(pending) else reconnectLastHost()
            } else if (!registered && profile != null) {
                // The system dropped our registration (a Bluetooth stack reset, or another
                // app took the HID slot). Register again and get the computer back, rather
                // than sitting broken until the app is restarted.
                val host = connected?.address ?: reconnectTo ?: connectingTo
                connected = null
                connectingTo = null
                main.removeCallbacks(connectTimeout)
                cancelReconnect()
                if (wanted && reregisterAttempts < MAX_REREGISTER_ATTEMPTS) {
                    reregisterAttempts++
                    if (host != null) {
                        pendingConnect = host
                        _notices.tryEmit("Keyboard disconnected from ${nameOf(host)} \u2014 reconnecting\u2026")
                    }
                    _state.value = SinkState(SinkStatus.REGISTERING)
                    main.removeCallbacks(registrationTimeout)
                    main.postDelayed(registrationTimeout, REGISTRATION_TIMEOUT_MS)
                    main.postDelayed({ if (wanted && !this@BluetoothKeyboardSink.registered) register() }, REREGISTER_DELAY_MS)
                } else {
                    _state.value = SinkState(SinkStatus.FAILED, "Bluetooth keyboard was unregistered. Turn it on again.")
                }
            }
        }

        override fun onConnectionStateChanged(device: BluetoothDevice, state: Int) {
            when (state) {
                BluetoothProfile.STATE_CONNECTED -> {
                    connected = device
                    main.removeCallbacks(connectTimeout)
                    connectingTo = null
                    val name = nameOf(device.address)
                    if (reconnectTo != null) {
                        if (reconnectTo == device.address) _notices.tryEmit("Keyboard reconnected to $name.")
                        cancelReconnect()
                    }
                    remember(KnownHost(device.address, name, System.currentTimeMillis()))
                    if (_scan.value.pairing == device.address) _scan.value = _scan.value.copy(pairing = null)
                    _state.value = SinkState(SinkStatus.CONNECTED, host = name)
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    val dropped = connected?.address == device.address
                    if (dropped) connected = null
                    if (connected == null && profile != null) {
                        _state.value = SinkState(if (registered) SinkStatus.ADVERTISING else SinkStatus.IDLE)
                    }
                    // Switching computers: the old one is gone, connect the new one.
                    val next = pendingConnect
                    if (next != null) {
                        pendingConnect = null
                        connect(next)
                    } else if (dropped && wanted) {
                        // The computer dropped us (it slept, moved out of range, or let go).
                        hostLost(device.address)
                    } else if (device.address == reconnectTo && device.address == connectingTo) {
                        // A reconnect try was refused: wait and try again.
                        main.removeCallbacks(connectTimeout)
                        connectingTo = null
                        scheduleReconnect()
                    }
                }
                // CONNECTING / DISCONNECTING are transient; keep the current state.
            }
        }
    }

    private fun hasPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED

    override fun start() {
        val a = adapter
        if (a == null) {
            _state.value = SinkState(SinkStatus.UNAVAILABLE)
            return
        }
        if (!hasPermission()) {
            _state.value = SinkState(SinkStatus.FAILED, "Allow Nearby devices to use VoicePad as a keyboard.")
            return
        }
        if (!a.isEnabled) {
            _state.value = SinkState(SinkStatus.FAILED, "Turn on Bluetooth first.")
            return
        }
        if (profile != null) {
            // The proxy survived but the registration didn't: register again instead of
            // doing nothing (which used to leave keyboard mode dead until a restart).
            if (!registered && _state.value.status != SinkStatus.REGISTERING) {
                wanted = true
                registerSystemReceiver()
                _state.value = SinkState(SinkStatus.REGISTERING)
                main.removeCallbacks(registrationTimeout)
                main.postDelayed(registrationTimeout, REGISTRATION_TIMEOUT_MS)
                register()
            }
            return
        }
        wanted = true
        registerSystemReceiver()
        _state.value = SinkState(SinkStatus.REGISTERING)
        main.postDelayed(registrationTimeout, REGISTRATION_TIMEOUT_MS)
        val listener = object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profileId: Int, proxy: BluetoothProfile) {
                if (profileId != HID_DEVICE) return
                val hid = proxy as BluetoothHidDevice
                if (!wanted) {
                    try {
                        adapter?.closeProfileProxy(HID_DEVICE, hid)
                    } catch (_: SecurityException) {
                    }
                    return
                }
                profile = hid
                register()
            }

            override fun onServiceDisconnected(profileId: Int) {
                if (profileId != HID_DEVICE) return
                val host = connected?.address ?: reconnectTo
                profile = null
                registered = false
                connected = null
                cancelReconnect()
                // Bluetooth went off (or its service restarted): reconnect when it's back.
                if (wanted && host != null) {
                    pendingConnect = host
                    _notices.tryEmit("Keyboard disconnected from ${nameOf(host)}.")
                }
                if (_state.value.status != SinkStatus.FAILED) _state.value = SinkState(SinkStatus.IDLE)
            }
        }
        val ok = try {
            a.getProfileProxy(context, listener, HID_DEVICE)
        } catch (e: SecurityException) {
            false
        }
        if (!ok) {
            wanted = false
            _state.value = SinkState(SinkStatus.FAILED, "Bluetooth keyboard mode isn't supported on this phone.")
        }
    }

    private fun register() {
        val hid = profile ?: return
        val ok = try {
            hid.registerApp(SDP, null, null, context.mainExecutor, callback)
        } catch (e: SecurityException) {
            false
        }
        if (!ok) {
            wanted = false
            closeProxy(hid)
            _state.value = SinkState(SinkStatus.FAILED, "Couldn't register as a Bluetooth keyboard.")
        }
        // Otherwise onAppStatusChanged(registered = true) moves us to ADVERTISING.
    }

    override fun stop() {
        pendingConnect = null
        cancelReconnect()
        unregisterSystemReceiver()
        main.removeCallbacks(registrationTimeout)
        main.removeCallbacks(connectTimeout)
        connectingTo = null
        stopScan()
        unregisterBondReceiver()
        _scan.value = ScanState()
        wanted = false
        profile?.let { hid ->
            try {
                hid.unregisterApp()
            } catch (_: SecurityException) {
            }
            closeProxy(hid)
        }
        registered = false
        connected = null
        _state.value = SinkState(
            if (adapter == null) SinkStatus.UNAVAILABLE else SinkStatus.IDLE
        )
    }

    private fun closeProxy(hid: BluetoothHidDevice) {
        profile = null
        try {
            adapter?.closeProfileProxy(HID_DEVICE, hid)
        } catch (_: SecurityException) {
        }
    }

    private fun remember(host: KnownHost) {
        known = KnownHosts.upsert(known, host)
        prefs.edit { putString(KNOWN_HOSTS, KnownHosts.encode(known)) }
    }

    override fun forget(address: String) {
        known = KnownHosts.forget(known, address)
        prefs.edit { putString(KNOWN_HOSTS, KnownHosts.encode(known)) }
    }

    /**
     * The device's major class, or null when reading it isn't allowed (API 31+
     * needs BLUETOOTH_CONNECT; the user can refuse it).
     */
    private fun majorClassOf(device: BluetoothDevice): Int? = try {
        device.bluetoothClass?.majorDeviceClass
    } catch (_: SecurityException) {
        null
    }

    /** The device's Bluetooth name, else the name we remembered, else its address. */
    private fun nameOf(address: String): String {
        val device = try {
            adapter?.getRemoteDevice(address)
        } catch (_: IllegalArgumentException) {
            null
        }
        val name = try {
            device?.name
        } catch (_: SecurityException) {
            null
        }
        return name?.takeIf { it.isNotBlank() } ?: known.firstOrNull { it.address == address }?.name ?: address
    }

    private fun bondedAddresses(): Set<String> = try {
        adapter?.bondedDevices.orEmpty().map { it.address }.toSet()
    } catch (_: SecurityException) {
        emptySet()
    }

    /** Reconnects to the most recently used computer that's still paired. */
    private fun reconnectLastHost() {
        val bonded = bondedAddresses()
        known.firstOrNull { it.address in bonded }?.let { connect(it.address) }
    }

    override fun hosts(): List<KeyboardHost> {
        if (!hasPermission()) return emptyList()
        val bonded = try {
            adapter?.bondedDevices.orEmpty()
        } catch (_: SecurityException) {
            return emptyList()
        }
        val knownByAddress = known.associateBy { it.address }
        val last = known.firstOrNull()?.address
        val paired = bonded.map { d ->
            KeyboardHost(
                address = d.address,
                name = nameOf(d.address),
                isComputer = majorClassOf(d) == BluetoothClass.Device.Major.COMPUTER,
                isLast = d.address == last,
                isKnown = d.address in knownByAddress,
            )
        }
        // Remembered computers the phone has since unpaired: shown so they can be paired again.
        val unpaired = known.filter { k -> bonded.none { it.address == k.address } }.map { k ->
            KeyboardHost(k.address, k.name, isComputer = true, isLast = k.address == last, isKnown = true, isBonded = false)
        }
        val recency = known.withIndex().associate { (i, k) -> k.address to i }
        return (paired + unpaired).sortedWith(
            compareByDescending<KeyboardHost> { it.isKnown }
                .thenBy { recency[it.address] ?: Int.MAX_VALUE }
                .thenByDescending { it.isComputer }
                .thenBy { it.name.lowercase() },
        )
    }

    /**
     * Connects to [address] from the phone side. Works from any state: turns
     * keyboard mode on first if needed, and switches away from another
     * connected computer.
     */
    override fun connect(address: String): Boolean {
        // Picking another computer replaces any reconnect in progress.
        if (reconnectTo != null && reconnectTo != address) cancelReconnect()
        val hid = profile
        if (hid == null || !registered) {
            pendingConnect = address
            if (!wanted) start()
            return _state.value.status != SinkStatus.FAILED && _state.value.status != SinkStatus.UNAVAILABLE
        }
        val current = connected
        if (current != null) {
            if (current.address == address) return true
            pendingConnect = address
            return try {
                hid.disconnect(current)
            } catch (_: SecurityException) {
                pendingConnect = null
                false
            }
        }
        val device = try {
            adapter?.getRemoteDevice(address)
        } catch (_: IllegalArgumentException) {
            null
        } ?: return false
        val ok = try {
            hid.connect(device)
        } catch (_: SecurityException) {
            false
        }
        if (ok) {
            connectingTo = address
            main.removeCallbacks(connectTimeout)
            main.postDelayed(connectTimeout, CONNECT_TIMEOUT_MS)
        }
        return ok
    }

    // region Losing and regaining the computer

    /**
     * The computer at [address] dropped us, or stopped taking keystrokes: stop
     * showing it as connected, say so, and try to get it back.
     */
    private fun hostLost(address: String) {
        if (connected?.address == address) connected = null
        if (profile != null) {
            _state.value = SinkState(if (registered) SinkStatus.ADVERTISING else SinkStatus.IDLE)
        }
        if (!wanted) return
        _notices.tryEmit("Keyboard disconnected from ${nameOf(address)} \u2014 reconnecting\u2026")
        main.removeCallbacks(reconnectRunnable)
        reconnectTo = address
        reconnectAttempt = 0
        scheduleReconnect()
    }

    /** Waits [ReconnectPolicy]'s next delay, then tries again; gives up when it runs out. */
    private fun scheduleReconnect() {
        main.removeCallbacks(reconnectRunnable)
        val address = reconnectTo ?: return
        val wait = ReconnectPolicy.delayFor(reconnectAttempt)
        if (wait == null) {
            reconnectTo = null
            reconnectAttempt = 0
            _notices.tryEmit(
                "Couldn't reconnect to ${nameOf(address)}. Pick it in the keyboard menu, or connect " +
                    "VoicePad from its Bluetooth settings.",
            )
            return
        }
        reconnectAttempt++
        main.postDelayed(reconnectRunnable, wait)
    }

    private fun attemptReconnect() {
        val address = reconnectTo ?: return
        if (!wanted) return cancelReconnect()
        if (connected != null) return cancelReconnect()
        if (address !in bondedAddresses()) {
            // Unpaired on either side meanwhile: nothing to reconnect to.
            reconnectTo = null
            _notices.tryEmit("${nameOf(address)} is no longer paired. Pair it again from the keyboard menu.")
            return
        }
        // Not registered right now: connect() queues it for after registration.
        if (!connect(address)) scheduleReconnect()
        // Otherwise STATE_CONNECTED ends this; a refusal or the timeout schedules the next try.
    }

    private fun cancelReconnect() {
        main.removeCallbacks(reconnectRunnable)
        reconnectTo = null
        reconnectAttempt = 0
    }

    /**
     * Bluetooth-wide events the HID callback can miss: the link to the computer
     * dropping (ACL), and Bluetooth being turned off and back on.
     */
    private var systemReceiver: BroadcastReceiver? = null

    private fun registerSystemReceiver() {
        if (systemReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                when (intent.action) {
                    BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                        @Suppress("DEPRECATION")
                        val device: BluetoothDevice = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE) ?: return
                        val address = device.address
                        if (connected?.address != address) return
                        // The HID callback normally follows; if it doesn't, act on the link loss.
                        main.postDelayed({ if (connected?.address == address) hostLost(address) }, ACL_GRACE_MS)
                    }
                    BluetoothAdapter.ACTION_STATE_CHANGED -> {
                        val on = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                        if (on == BluetoothAdapter.STATE_ON && wanted && profile == null) {
                            // Bluetooth is back: register again (which reconnects the last computer).
                            main.postDelayed({ if (wanted && profile == null) start() }, REREGISTER_DELAY_MS)
                        }
                    }
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        systemReceiver = receiver
    }

    private fun unregisterSystemReceiver() {
        systemReceiver?.let { runCatching { context.unregisterReceiver(it) } }
        systemReceiver = null
    }

    // endregion

    // region Finding and pairing new computers

    private fun hasScanPermission(): Boolean {
        val needed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Manifest.permission.BLUETOOTH_SCAN
        } else {
            Manifest.permission.ACCESS_FINE_LOCATION // discovery on Android 11
        }
        return ContextCompat.checkSelfPermission(context, needed) == PackageManager.PERMISSION_GRANTED
    }

    private var scanReceiver: BroadcastReceiver? = null

    override fun startScan(): Boolean {
        val a = adapter ?: return false
        if (!hasPermission() || !hasScanPermission()) return false
        if (scanReceiver == null) {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(c: Context, intent: Intent) {
                    when (intent.action) {
                        BluetoothDevice.ACTION_FOUND -> onFound(intent)
                        BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> _scan.value = _scan.value.copy(scanning = false)
                    }
                }
            }
            val filter = IntentFilter().apply {
                addAction(BluetoothDevice.ACTION_FOUND)
                addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
            }
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            scanReceiver = receiver
        }
        _scan.value = _scan.value.copy(scanning = true, found = emptyList())
        val started = try {
            if (a.isDiscovering) a.cancelDiscovery()
            a.startDiscovery()
        } catch (_: SecurityException) {
            false
        }
        if (!started) _scan.value = _scan.value.copy(scanning = false)
        return started
    }

    private fun onFound(intent: Intent) {
        @Suppress("DEPRECATION")
        val device: BluetoothDevice = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE) ?: return
        val name = intent.getStringExtra(BluetoothDevice.EXTRA_NAME) ?: try {
            device.name
        } catch (_: SecurityException) {
            null
        }
        // Nameless results are mostly BLE beacons; nobody can pick those anyway.
        if (name.isNullOrBlank()) return
        if (device.address in bondedAddresses()) return
        @Suppress("DEPRECATION")
        val major = intent.getParcelableExtra<BluetoothClass>(BluetoothDevice.EXTRA_CLASS)?.majorDeviceClass
            ?: majorClassOf(device)
        val host = KeyboardHost(
            address = device.address,
            name = name,
            isComputer = major == BluetoothClass.Device.Major.COMPUTER,
            isLast = false,
            isKnown = known.any { it.address == device.address },
            isBonded = false,
        )
        val found = (_scan.value.found.filter { it.address != host.address } + host)
            .sortedWith(compareByDescending<KeyboardHost> { it.isComputer }.thenBy { it.name.lowercase() })
        _scan.value = _scan.value.copy(found = found)
    }

    override fun stopScan() {
        try {
            if (adapter?.isDiscovering == true) adapter.cancelDiscovery()
        } catch (_: SecurityException) {
        }
        scanReceiver?.let { runCatching { context.unregisterReceiver(it) } }
        scanReceiver = null
        _scan.value = _scan.value.copy(scanning = false)
    }

    private var bondReceiver: BroadcastReceiver? = null

    private fun unregisterBondReceiver() {
        main.removeCallbacks(pairingTimeout)
        bondReceiver?.let { runCatching { context.unregisterReceiver(it) } }
        bondReceiver = null
    }

    /**
     * Some hosts accept the pairing request and then never answer the user's
     * confirmation: without this the UI would sit on "pairing…" forever and the
     * bond receiver would stay registered for the life of the process.
     */
    private val pairingTimeout = Runnable {
        val address = _scan.value.pairing ?: return@Runnable
        unregisterBondReceiver()
        _scan.value = _scan.value.copy(pairing = null)
        _state.value = _state.value.copy(
            error = "Pairing with ${nameOf(address)} timed out. Start again from the computer's " +
                "Bluetooth settings, with VoicePad visible there.",
        )
    }

    override fun pair(address: String): Boolean {
        val a = adapter ?: return false
        val device = try {
            a.getRemoteDevice(address)
        } catch (_: IllegalArgumentException) {
            return false
        }
        // Discovery slows pairing down a lot (and some stacks fail outright).
        stopScan()
        if (address in bondedAddresses()) return connect(address)

        unregisterBondReceiver()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                @Suppress("DEPRECATION")
                val changed: BluetoothDevice = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE) ?: return
                if (changed.address != address) return
                val bond = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.BOND_NONE)
                val previous = intent.getIntExtra(BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE, BluetoothDevice.BOND_NONE)
                when {
                    bond == BluetoothDevice.BOND_BONDED -> {
                        unregisterBondReceiver()
                        // Keep "pairing" until the keyboard connection lands (or times out).
                        if (!connect(address)) _scan.value = _scan.value.copy(pairing = null)
                    }
                    bond == BluetoothDevice.BOND_NONE && previous == BluetoothDevice.BOND_BONDING -> {
                        unregisterBondReceiver()
                        _scan.value = _scan.value.copy(pairing = null)
                        _state.value = _state.value.copy(
                            error = "Pairing with ${nameOf(address)} failed or was declined. Try again with " +
                                "its Bluetooth settings open.",
                        )
                    }
                }
            }
        }
        ContextCompat.registerReceiver(
            context, receiver, IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        bondReceiver = receiver
        val started = try {
            device.createBond()
        } catch (_: SecurityException) {
            false
        }
        if (started) {
            _scan.value = _scan.value.copy(pairing = address)
            main.postDelayed(pairingTimeout, PAIR_TIMEOUT_MS)
        } else {
            unregisterBondReceiver()
        }
        return started
    }

    // endregion

    /** One send at a time: two interleaved streams would type garbage. */
    private val typing = Mutex()

    override suspend fun type(text: String): TypeResult {
        val hid = profile
        val device = connected
        if (hid == null || device == null) return TypeResult(TypeOutcome.UNAVAILABLE)
        // A second send while one is running is refused, not queued: the caller
        // shows "still typing" rather than typing two notes into each other.
        if (!typing.tryLock()) return TypeResult(TypeOutcome.BUSY)
        try {
            // Phones (an iPhone above all) drop keystrokes at computer speed: give them time.
            val plan = Typing.plan(text, Typing.paceFor(majorClassOf(device) == BluetoothClass.Device.Major.PHONE))
            if (plan.empty) {
                // Nothing to press. Either there was nothing to say, or the text is
                // outside the US layout (Chinese, emoji) and the caller must say so.
                return TypeResult(
                    if (plan.droppedCount > 0) TypeOutcome.NOTHING_TYPEABLE else TypeOutcome.TYPED,
                    typed = 0,
                    dropped = plan.droppedCount,
                )
            }
            var typed = 0
            try {
                for (stroke in plan.strokes) {
                    if (!send(hid, device, stroke)) {
                        reportFailed(hid, device)
                        return TypeResult(TypeOutcome.INTERRUPTED, typed, plan.droppedCount)
                    }
                    typed++
                    delay(plan.pace.downUpMs)
                    if (!send(hid, device, null)) {
                        reportFailed(hid, device)
                        return TypeResult(TypeOutcome.INTERRUPTED, typed, plan.droppedCount)
                    }
                    delay(plan.pace.keyGapMs)
                }
            } finally {
                // Never leave a key held down on the host (it would auto-repeat),
                // even when typing is cancelled between key-down and key-up.
                withContext(NonCancellable) { send(hid, device, null) }
            }
            return TypeResult(
                if (plan.droppedCount > 0) TypeOutcome.PARTLY_TYPEABLE else TypeOutcome.TYPED,
                typed,
                plan.droppedCount,
            )
        } finally {
            typing.unlock()
        }
    }

    /**
     * A keystroke didn't go through while we believed [device] was connected: the
     * computer has gone without telling us (no disconnect callback). Drop the stale
     * link so the keyboard stops showing as connected, then reconnect.
     */
    private fun reportFailed(hid: BluetoothHidDevice, device: BluetoothDevice) {
        if (connected != device) return // already handled as a disconnect
        main.post {
            if (connected != device) return@post
            try {
                hid.disconnect(device)
            } catch (_: SecurityException) {
            }
            hostLost(device.address)
        }
    }

    private fun send(hid: BluetoothHidDevice, device: BluetoothDevice, stroke: HidKeyMap.Stroke?): Boolean {
        if (connected != device) return false
        val report = if (stroke == null) {
            ByteArray(REPORT_LEN)
        } else {
            byteArrayOf(stroke.modifier.toByte(), 0, stroke.key.toByte(), 0, 0, 0, 0, 0)
        }
        return try {
            hid.sendReport(device, 0, report)
        } catch (_: SecurityException) {
            false
        }
    }

    companion object {
        /** BluetoothProfile.HID_DEVICE (19), kept as a literal for minSdk 26 builds. */
        private const val HID_DEVICE = 19
        private const val REPORT_LEN = 8
        private const val REGISTRATION_TIMEOUT_MS = 10_000L
        private const val KNOWN_HOSTS = "knownHosts"

        /** Set when registration proved this stack has no HID Device profile. */
        private const val NO_HID_PROFILE = "noHidProfile"
        private const val CONNECT_TIMEOUT_MS = 15_000L

        /** How long a pairing attempt may sit unanswered before it is called off. */
        private const val PAIR_TIMEOUT_MS = 60_000L

        /** Wait after a link drop for the HID callback before acting on the drop ourselves. */
        private const val ACL_GRACE_MS = 1_500L

        /** Pause before registering again after a reset (lets the stack settle). */
        private const val REREGISTER_DELAY_MS = 1_000L
        private const val MAX_REREGISTER_ATTEMPTS = 3

        /**
         * Standard boot-keyboard HID report descriptor: 8-byte input report
         * (1 modifier byte, 1 reserved byte, 6 keycode slots). Every host
         * accepts it without drivers.
         */
        private val SDP = BluetoothHidDeviceAppSdpSettings(
            "VoicePad",
            "VoicePad keyboard",
            "VoicePad",
            BluetoothHidDevice.SUBCLASS1_KEYBOARD,
            hexToBytes(
                "05010906a101050719e029e715002501750195088102" +
                    "9501750881019505750105081901290591029501750391" +
                    "0195067508150025650507190029658100c0",
            ),
        )

        private fun hexToBytes(hex: String): ByteArray {
            val clean = hex.filterNot { it.isWhitespace() }
            require(clean.length % 2 == 0) { "Odd-length hex string." }
            return ByteArray(clean.length / 2) { i ->
                clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
            }
        }
    }
}
