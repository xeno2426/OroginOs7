package dev.orogin.lumenhome.controlcenter

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Resources
import android.database.ContentObserver
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.location.LocationManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager

enum class ToggleResult { OK, BUSY, FAILED }

data class ControlState(
    val wifiOn: Boolean = false,
    val mobileDataOn: Boolean = false,
    val airplaneOn: Boolean = false,
    val locationOn: Boolean = false,
    val bluetoothOn: Boolean = false,
    val bluetoothAvailable: Boolean = false,
    val ringerMode: Int = AudioManager.RINGER_MODE_NORMAL,
    val dndOn: Boolean = false,
    val torchOn: Boolean = false,
    val torchAvailable: Boolean = false,
    val autoRotateOn: Boolean = false,
    val volume: Int = 0,
    val maxVolume: Int = 15,
    val brightness: Int = 128,
    val brightnessMin: Int = 10,
    val brightnessMax: Int = ControlCenterMath.DEFAULT_BRIGHTNESS_MAX,
    val hasWriteSettings: Boolean = false,
    val hasDndAccess: Boolean = false,
    val hasNotificationAccess: Boolean = false,
    val batteryPercent: Int = 0,
    val isCharging: Boolean = false
)

/** Public Android 10 system control backend (no root, no Shizuku, no hidden APIs). */
class SystemControls(context: Context) {
    private val appContext = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private val audioManager = runCatching { appContext.getSystemService(AudioManager::class.java) }.getOrNull()
    private val notificationManager = runCatching { appContext.getSystemService(NotificationManager::class.java) }.getOrNull()
    private val cameraManager = runCatching { appContext.getSystemService(CameraManager::class.java) }.getOrNull()
    private val wifiManager = runCatching { appContext.getSystemService(WifiManager::class.java) }.getOrNull()
    private val connectivityManager = runCatching { appContext.getSystemService(ConnectivityManager::class.java) }.getOrNull()
    private val telephonyManager = runCatching { appContext.getSystemService(TelephonyManager::class.java) }.getOrNull()
    private val locationManager = runCatching { appContext.getSystemService(LocationManager::class.java) }.getOrNull()

    private val torchCameraId: String? = findTorchCameraId()
    private var torchOn = false
    private var torchCallbackRegistered = false
    private var onTorchChanged: ((Boolean) -> Unit)? = null

    private var radioListener: (() -> Unit)? = null
    private var radioReceiverRegistered = false
    private var networkCallbackRegistered = false
    private var dataObserverRegistered = false

    val brightnessMax: Int = readBrightnessConfig("config_screenBrightnessSettingMaximum")
        .let { ControlCenterMath.resolveBrightnessMax(it) }
    val brightnessMin: Int = ControlCenterMath.minVisibleBrightness(
        readBrightnessConfig("config_screenBrightnessSettingMinimum"),
        brightnessMax
    )

    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            if (cameraId == torchCameraId) {
                torchOn = enabled
                onTorchChanged?.invoke(enabled)
            }
        }

        override fun onTorchModeUnavailable(cameraId: String) {
            if (cameraId == torchCameraId) {
                torchOn = false
                onTorchChanged?.invoke(false)
            }
        }
    }

    private val radioReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            radioListener?.invoke()
        }
    }

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            handler.post { radioListener?.invoke() }
        }

        override fun onLost(network: Network) {
            handler.post { radioListener?.invoke() }
        }

        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            handler.post { radioListener?.invoke() }
        }
    }

    private val mobileDataObserver = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) {
            radioListener?.invoke()
        }
    }

    fun startTorchUpdates(listener: (Boolean) -> Unit) {
        onTorchChanged = listener
        if (torchCallbackRegistered || torchCameraId == null) return
        torchCallbackRegistered = runCatching {
            cameraManager?.registerTorchCallback(torchCallback, handler)
            true
        }.getOrDefault(false)
    }

    fun stopTorchUpdates() {
        onTorchChanged = null
        if (!torchCallbackRegistered) return
        runCatching { cameraManager?.unregisterTorchCallback(torchCallback) }
        torchCallbackRegistered = false
    }

    fun startRadioUpdates(listener: () -> Unit) {
        radioListener = listener
        if (!radioReceiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
                addAction(WifiManager.WIFI_STATE_CHANGED_ACTION)
                addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED)
            }
            radioReceiverRegistered = runCatching {
                appContext.registerReceiver(radioReceiver, filter)
                true
            }.getOrDefault(false)
        }
        if (!networkCallbackRegistered) {
            val req = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .build()
            networkCallbackRegistered = runCatching {
                connectivityManager?.registerNetworkCallback(req, networkCallback)
                true
            }.getOrDefault(false)
        }
        if (!dataObserverRegistered) {
            dataObserverRegistered = runCatching {
                val cr = appContext.contentResolver
                val subId = SubscriptionManager.getDefaultDataSubscriptionId()
                val baseUri = Settings.Global.getUriFor("mobile_data")
                if (baseUri != null) cr.registerContentObserver(baseUri, false, mobileDataObserver)
                if (subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                    val subUri = Settings.Global.getUriFor("mobile_data$subId")
                    if (subUri != null) cr.registerContentObserver(subUri, false, mobileDataObserver)
                }
                true
            }.getOrDefault(false)
        }
    }

    fun stopRadioUpdates() {
        radioListener = null
        if (radioReceiverRegistered) {
            runCatching { appContext.unregisterReceiver(radioReceiver) }
            radioReceiverRegistered = false
        }
        if (networkCallbackRegistered) {
            runCatching { connectivityManager?.unregisterNetworkCallback(networkCallback) }
            networkCallbackRegistered = false
        }
        if (dataObserverRegistered) {
            runCatching { appContext.contentResolver.unregisterContentObserver(mobileDataObserver) }
            dataObserverRegistered = false
        }
    }

    @Suppress("DEPRECATION")
    fun readState(): ControlState {
        val btAdapter = runCatching { BluetoothAdapter.getDefaultAdapter() }.getOrNull()
        val hasWrite = ControlCenterPrefs.hasWriteSettings(appContext)
        val hasDnd = ControlCenterPrefs.hasDndAccess(appContext)
        val hasNotif = ControlCenterPrefs.hasNotificationAccess(appContext)
        val maxVol = runCatching { audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 15 }.getOrDefault(15)
        val curVol = runCatching { audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0 }.getOrDefault(0)
        val curBrightness = runCatching {
            Settings.System.getInt(appContext.contentResolver, Settings.System.SCREEN_BRIGHTNESS, brightnessMax / 2)
        }.getOrDefault(brightnessMax / 2)
        val autoRotate = runCatching {
            Settings.System.getInt(appContext.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0) == 1
        }.getOrDefault(false)
        val filter = runCatching { notificationManager?.currentInterruptionFilter ?: NotificationManager.INTERRUPTION_FILTER_ALL }
            .getOrDefault(NotificationManager.INTERRUPTION_FILTER_ALL)
        val dndOn = filter != NotificationManager.INTERRUPTION_FILTER_ALL &&
            filter != NotificationManager.INTERRUPTION_FILTER_UNKNOWN
        val airplaneOn = readAirplaneOn()
        val (batteryPercent, isCharging) = readBattery()
        val btState = runCatching { btAdapter?.state ?: BluetoothAdapter.STATE_OFF }.getOrDefault(BluetoothAdapter.STATE_OFF)
        val btOn = btState == BluetoothAdapter.STATE_ON || btState == BluetoothAdapter.STATE_TURNING_ON
        return ControlState(
            wifiOn = readWifiOn(),
            mobileDataOn = readMobileData(airplaneOn),
            airplaneOn = airplaneOn,
            locationOn = runCatching { locationManager?.isLocationEnabled == true }.getOrDefault(false),
            bluetoothOn = btOn,
            bluetoothAvailable = btAdapter != null,
            ringerMode = runCatching { audioManager?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL }
                .getOrDefault(AudioManager.RINGER_MODE_NORMAL),
            dndOn = dndOn,
            torchOn = torchOn,
            torchAvailable = torchCameraId != null,
            autoRotateOn = autoRotate,
            volume = curVol,
            maxVolume = maxVol,
            brightness = curBrightness.coerceIn(brightnessMin, brightnessMax),
            brightnessMin = brightnessMin,
            brightnessMax = brightnessMax,
            hasWriteSettings = hasWrite,
            hasDndAccess = hasDnd,
            hasNotificationAccess = hasNotif,
            batteryPercent = batteryPercent,
            isCharging = isCharging
        )
    }

    private fun readWifiOn(): Boolean = runCatching {
        val wm = wifiManager ?: return@runCatching false
        when (wm.wifiState) {
            WifiManager.WIFI_STATE_ENABLED, WifiManager.WIFI_STATE_ENABLING -> true
            WifiManager.WIFI_STATE_DISABLED, WifiManager.WIFI_STATE_DISABLING -> false
            else -> wm.isWifiEnabled
        }
    }.getOrDefault(false)

    private fun readAirplaneOn(): Boolean = runCatching {
        Settings.Global.getInt(appContext.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1
    }.getOrDefault(false)

    @Suppress("DEPRECATION")
    private fun readMobileData(airplaneOn: Boolean): Boolean {
        val telephonyEnabled: Boolean? = runCatching {
            val tm = telephonyManager ?: return@runCatching null
            val subId = SubscriptionManager.getDefaultDataSubscriptionId()
            val subTm = if (subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                tm.createForSubscriptionId(subId)
            } else {
                tm
            }
            try {
                subTm.isDataEnabled
            } catch (_: SecurityException) {
                null
            }
        }.getOrNull()

        val globalSetting: Boolean? = runCatching {
            val cr = appContext.contentResolver
            val subId = SubscriptionManager.getDefaultDataSubscriptionId()
            val subVal = if (subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                Settings.Global.getInt(cr, "mobile_data$subId", -1)
            } else {
                -1
            }
            val value = if (subVal != -1) subVal else Settings.Global.getInt(cr, "mobile_data", -1)
            when (value) {
                1 -> true
                0 -> false
                else -> null
            }
        }.getOrNull()

        val hasCellular: Boolean = runCatching {
            val cm = connectivityManager ?: return@runCatching false
            cm.allNetworks.any { net ->
                cm.getNetworkCapabilities(net)?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
            }
        }.getOrDefault(false)

        return ControlCenterMath.resolveMobileDataEnabled(
            airplaneOn = airplaneOn,
            telephonyEnabled = telephonyEnabled,
            globalSetting = globalSetting,
            hasCellularNetwork = hasCellular
        )
    }

    private fun readBattery(): Pair<Int, Boolean> = runCatching {
        val intent = appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?: return@runCatching 0 to false
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        ControlCenterMath.batteryPercent(level, scale) to charging
    }.getOrDefault(0 to false)

    /** Direct Wi-Fi toggle (requires targetSdk 28 + CHANGE_WIFI_STATE). Returns false if refused. */
    @Suppress("DEPRECATION")
    fun toggleWifi(): Boolean {
        val wm = wifiManager ?: return false
        val next = !readWifiOn()
        return runCatching { wm.setWifiEnabled(next) }.getOrDefault(false)
    }

    /** Direct Bluetooth toggle on API 29 / targetSdk 28. Returns BUSY when mid-transition. */
    @Suppress("DEPRECATION")
    @SuppressLint("MissingPermission") // BLUETOOTH_CONNECT is API 31+; manifest declares BLUETOOTH/BLUETOOTH_ADMIN.
    fun toggleBluetooth(): ToggleResult {
        val adapter = runCatching { BluetoothAdapter.getDefaultAdapter() }.getOrNull() ?: return ToggleResult.FAILED
        return runCatching {
            when (adapter.state) {
                BluetoothAdapter.STATE_TURNING_ON, BluetoothAdapter.STATE_TURNING_OFF -> ToggleResult.BUSY
                BluetoothAdapter.STATE_ON -> if (adapter.disable()) ToggleResult.OK else ToggleResult.FAILED
                else -> if (adapter.enable()) ToggleResult.OK else ToggleResult.FAILED
            }
        }.getOrDefault(ToggleResult.FAILED)
    }

    /** Cycles Normal -> Vibrate -> Silent when DND access is granted; Normal <-> Vibrate otherwise. */
    fun cycleRingerMode(): Boolean {
        val am = audioManager ?: return false
        val hasDnd = ControlCenterPrefs.hasDndAccess(appContext)
        val next = ControlCenterMath.nextRingerMode(am.ringerMode, hasDnd)
        return runCatching {
            am.ringerMode = next
            true
        }.getOrDefault(false)
    }

    /** Returns false when DND access is missing or rejected. */
    fun toggleDnd(): Boolean {
        if (!ControlCenterPrefs.hasDndAccess(appContext)) return false
        val nm = notificationManager ?: return false
        return runCatching {
            val current = nm.currentInterruptionFilter
            val isOn = current != NotificationManager.INTERRUPTION_FILTER_ALL &&
                current != NotificationManager.INTERRUPTION_FILTER_UNKNOWN
            nm.setInterruptionFilter(
                if (isOn) NotificationManager.INTERRUPTION_FILTER_ALL
                else NotificationManager.INTERRUPTION_FILTER_PRIORITY
            )
            true
        }.getOrDefault(false)
    }

    /** Returns false if device has no flash or camera holds the torch. */
    fun toggleTorch(): Boolean {
        val cm = cameraManager ?: return false
        val id = torchCameraId ?: return false
        val next = !torchOn
        return runCatching {
            cm.setTorchMode(id, next)
            torchOn = next
            true
        }.getOrDefault(false)
    }

    /** Returns false when WRITE_SETTINGS is not granted. */
    fun toggleAutoRotate(): Boolean {
        if (!ControlCenterPrefs.hasWriteSettings(appContext)) return false
        val cr = appContext.contentResolver
        return runCatching {
            val cur = Settings.System.getInt(cr, Settings.System.ACCELEROMETER_ROTATION, 0)
            Settings.System.putInt(cr, Settings.System.ACCELEROMETER_ROTATION, if (cur == 1) 0 else 1)
            true
        }.getOrDefault(false)
    }

    fun maxMusicVolume(): Int =
        runCatching { audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 15 }.getOrDefault(15)

    fun setVolume(volume: Int) {
        val am = audioManager ?: return
        runCatching {
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            am.setStreamVolume(AudioManager.STREAM_MUSIC, volume.coerceIn(0, max), 0)
        }
    }

    /** Returns false when WRITE_SETTINGS is not granted. */
    fun setBrightness(value: Int): Boolean {
        if (!ControlCenterPrefs.hasWriteSettings(appContext)) return false
        val cr = appContext.contentResolver
        return runCatching {
            Settings.System.putInt(
                cr,
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
            )
            Settings.System.putInt(
                cr,
                Settings.System.SCREEN_BRIGHTNESS,
                value.coerceIn(brightnessMin, brightnessMax)
            )
            true
        }.getOrDefault(false)
    }

    private fun findTorchCameraId(): String? = runCatching {
        val cm = cameraManager ?: return@runCatching null
        cm.cameraIdList.firstOrNull { id ->
            val chars = cm.getCameraCharacteristics(id)
            val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            val backFacing = chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
            hasFlash && backFacing
        } ?: cm.cameraIdList.firstOrNull { id ->
            cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        }
    }.getOrNull()

    private fun readBrightnessConfig(name: String): Int = runCatching {
        val sysRes = Resources.getSystem()
        val id = sysRes.getIdentifier(name, "integer", "android")
        if (id > 0) sysRes.getInteger(id) else -1
    }.getOrDefault(-1)

    companion object {
        fun wifiIntents(): Array<Intent> = arrayOf(
            Intent(Settings.Panel.ACTION_WIFI),
            Intent(Settings.ACTION_WIFI_SETTINGS)
        )

        fun mobileDataIntents(): Array<Intent> = arrayOf(
            Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY),
            Intent(Settings.ACTION_DATA_ROAMING_SETTINGS),
            Intent(Settings.ACTION_NETWORK_OPERATOR_SETTINGS),
            Intent(Settings.ACTION_WIRELESS_SETTINGS)
        )

        fun hotspotIntents(): Array<Intent> = arrayOf(
            Intent("android.settings.TETHER_SETTINGS"),
            Intent().setComponent(ComponentName("com.android.settings", "com.android.settings.TetherSettings")),
            Intent(Settings.ACTION_WIRELESS_SETTINGS)
        )

        fun airplaneIntents(): Array<Intent> = arrayOf(
            Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS),
            Intent(Settings.ACTION_WIRELESS_SETTINGS)
        )

        fun bluetoothIntents(): Array<Intent> = arrayOf(
            Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
        )

        fun locationIntents(): Array<Intent> = arrayOf(
            Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
        )

        fun volumePanelIntents(): Array<Intent> = arrayOf(
            Intent(Settings.Panel.ACTION_VOLUME),
            Intent(Settings.ACTION_SOUND_SETTINGS)
        )

        fun writeSettingsIntents(pkg: String): Array<Intent> = arrayOf(
            Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$pkg")),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))
        )

        fun dndAccessIntents(pkg: String): Array<Intent> = arrayOf(
            Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))
        )

        fun notificationAccessIntents(pkg: String): Array<Intent> = arrayOf(
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))
        )

        fun settingsIntents(): Array<Intent> = arrayOf(
            Intent(Settings.ACTION_SETTINGS)
        )

        fun displayIntents(): Array<Intent> = arrayOf(
            Intent(Settings.ACTION_DISPLAY_SETTINGS),
            Intent(Settings.ACTION_SETTINGS)
        )

        fun cameraIntents(): Array<Intent> = arrayOf(
            Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
            Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE)
        )

        fun calculatorIntents(context: Context): Array<Intent> {
            val list = mutableListOf<Intent>()
            runCatching {
                list.add(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALCULATOR))
            }
            val pm = context.packageManager
            for (pkg in arrayOf("com.miui.calculator", "com.google.android.calculator", "com.android.calculator2")) {
                runCatching { pm.getLaunchIntentForPackage(pkg) }.getOrNull()?.let { list.add(it) }
            }
            return list.toTypedArray()
        }

        fun alarmIntents(context: Context): Array<Intent> {
            val list = mutableListOf<Intent>()
            list.add(Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS))
            val pm = context.packageManager
            for (pkg in arrayOf("com.android.deskclock", "com.google.android.deskclock", "com.miui.clock")) {
                runCatching { pm.getLaunchIntentForPackage(pkg) }.getOrNull()?.let { list.add(it) }
            }
            return list.toTypedArray()
        }

        fun batterySaverIntents(): Array<Intent> = arrayOf(
            Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS),
            Intent(Intent.ACTION_POWER_USAGE_SUMMARY),
            Intent().setComponent(ComponentName("com.miui.securitycenter", "com.miui.powercenter.PowerSettings")),
            Intent(Settings.ACTION_SETTINGS)
        )
    }
}
