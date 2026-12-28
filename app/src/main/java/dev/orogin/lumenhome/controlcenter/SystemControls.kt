package dev.orogin.lumenhome.controlcenter

import android.app.NotificationManager
import android.bluetooth.BluetoothAdapter
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.location.LocationManager
import android.media.AudioManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings

data class ControlState(
    val wifiOn: Boolean = false,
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
    private val locationManager = runCatching { appContext.getSystemService(LocationManager::class.java) }.getOrNull()

    private val torchCameraId: String? = findTorchCameraId()
    private var torchOn = false
    private var torchCallbackRegistered = false
    private var onTorchChanged: ((Boolean) -> Unit)? = null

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
        val (batteryPercent, isCharging) = readBattery()
        return ControlState(
            wifiOn = runCatching { wifiManager?.isWifiEnabled == true }.getOrDefault(false),
            locationOn = runCatching { locationManager?.isLocationEnabled == true }.getOrDefault(false),
            bluetoothOn = runCatching { btAdapter?.isEnabled == true }.getOrDefault(false),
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

    private fun readBattery(): Pair<Int, Boolean> = runCatching {
        val intent = appContext.registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?: return@runCatching 0 to false
        val level = intent.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100)
        val status = intent.getIntExtra(android.os.BatteryManager.EXTRA_STATUS, -1)
        val charging = status == android.os.BatteryManager.BATTERY_STATUS_CHARGING ||
            status == android.os.BatteryManager.BATTERY_STATUS_FULL
        ControlCenterMath.batteryPercent(level, scale) to charging
    }.getOrDefault(0 to false)

    /** Returns true if toggled directly via API 29 BluetoothAdapter; false means open Bluetooth settings. */
    @Suppress("DEPRECATION")
    @android.annotation.SuppressLint("MissingPermission") // BLUETOOTH_CONNECT is API 31+; manifest declares BLUETOOTH/BLUETOOTH_ADMIN for targetSdk 29.
    fun toggleBluetooth(): Boolean {
        val adapter = runCatching { BluetoothAdapter.getDefaultAdapter() }.getOrNull() ?: return false
        return runCatching {
            if (adapter.isEnabled) adapter.disable() else adapter.enable()
        }.getOrDefault(false)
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
    }
}
