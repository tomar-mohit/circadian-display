// Reflection code catches broad exceptions and spreads varargs deliberately.
@file:Suppress("TooGenericExceptionCaught", "SpreadOperator")

package com.circadiandisplay.system.nativemode

import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Resources
import android.os.Build
import android.provider.Settings
import android.util.Log
import com.circadiandisplay.core.curve.DisplayController
import com.circadiandisplay.core.curve.DisplayState
import dagger.hilt.android.qualifiers.ApplicationContext
import java.lang.reflect.InvocationTargetException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

/**
 * Applies warmth via Android's native night display (color temperature) system.
 *
 * Uses a layered strategy per [Decision 008] and [Decision 013]:
 * 1. **Primary**: [android.hardware.display.ColorDisplayManager] hidden APIs via reflection.
 * 2. **Fallback**: Direct writes to [Settings.Secure] night display keys — used when the
 *    reflection methods don't exist (older Android) OR when they are access-denied
 *    (missing `android.permission.CONTROL_DISPLAY_COLOR_TRANSFORMS` on Android 16+).
 *    Falling back to raw `Settings.Secure` writes requires only `WRITE_SECURE_SETTINGS`
 *    (granted via ADB). This fallback is only used when the device actually implements the
 *    night-display transform (`config_nightDisplayAvailable`), because on devices where it
 *    does not (e.g. some Samsung/OEM ROMs that report "Night display: Not available" in
 *    `dumpsys color_display`) those raw writes corrupt the display matrix and produce a fully
 *    black screen (issue #1).
 * 3. **Graceful degradation**: [isSupported] returns `false` below API 29, when
 *    `WRITE_SECURE_SETTINGS` is not granted, or when the night-display transform is
 *    unavailable (no safe path exists → the caller falls back to Overlay Mode).
 *
 * ## Requirements
 *
 * - API 29+ (Android 10+)
 * - `WRITE_SECURE_SETTINGS` granted via ADB:
 *   `adb shell pm grant com.circadiandisplay.app android.permission.WRITE_SECURE_SETTINGS`
 * - The device must expose the night-display transform. On Android 16+ the
 *   `ColorDisplayManager` reflection calls are access-denied because
 *   `CONTROL_DISPLAY_COLOR_TRANSFORMS` is signature-level; Native Mode then falls back to
 *   `Settings.Secure` writes, which are safe only where the transform is available.
 *
 * ## Color temperature mapping
 *
 * Warmth is mapped onto the device's supported night-display range, resolved at
 * runtime from the framework (`config_nightDisplayColorTemperatureMin/Max`,
 * typically 2596K–4082K):
 *
 * - Warmth 0.0 → device maximum (neutral — no visible warming).
 * - Warmth 1.0 → device minimum (deep amber — maximum warming).
 *
 * The temperature is always clamped to that range. Writing an out-of-range
 * value directly to [Settings.Secure] bypasses the system's own validation and
 * produces a broken color matrix (a fully black screen on some devices, e.g.
 * Samsung One UI).
 *
 * ## Limitations
 *
 * - Dimming is **not** applied in Native Mode. The native night display system
 *   controls only color temperature, not screen brightness or opacity.
 * - Hidden API access via reflection may break on future Android versions if
 *   Google further restricts non-SDK interfaces.
 * - Some manufacturer ROMs override or disable the night display system entirely.
 */
@Singleton
class NativeDisplayController
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : DisplayController {
        /**
         * Lazily resolved [android.hardware.display.ColorDisplayManager] instance.
         * `null` on API < 29 or when the service is unavailable on the device.
         */
        private val colorDisplayManager: Any? by lazy {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                try {
                    @Suppress("DEPRECATION")
                    context.getSystemService("color_display")
                } catch (e: Exception) {
                    Log.w(TAG, "ColorDisplayManager not available: ${e.message}")
                    null
                }
            } else {
                null
            }
        }

        /**
         * The device's supported night-display color temperature range in
         * Kelvin, resolved once from the framework config resources.
         */
        private val colorTemperatureRange: IntRange by lazy {
            val range = resolveColorTemperatureRange()
            Log.d(TAG, "Resolved native range: ${range.first}K to ${range.last}K")
            range
        }

        /**
         * Whether the device actually implements the night-display transform.
         *
         * Mirrors the hidden `ColorDisplayManager.isNightDisplayAvailable(context)`, which
         * simply reads the `config_nightDisplayAvailable` framework boolean. It is read from
         * resources directly so it works even where hidden-API access is restricted.
         *
         * When this is `false` the raw `Settings.Secure` fallback is unsafe: it corrupts the
         * display matrix and black-screens the device (issue #1, Samsung/Android 16).
         */
        private val isNightDisplayAvailable: Boolean by lazy {
            resolveNightDisplayAvailable()
        }

        // ── Reflection outcome ───────────────────────────────────────────────

        /**
         * Outcome of a reflective [ColorDisplayManager] invocation.
         *
         * - [Success]: the method exists and the call succeeded.
         * - [MethodNotFound]: none of the tried method names exist on this device →
         *   the Settings.Secure fallback is used.
         * - [AccessDenied]: the method exists but the call threw [SecurityException]
         *   (missing `android.permission.CONTROL_DISPLAY_COLOR_TRANSFORMS` on
         *   Android 16+) → the caller falls back to Settings.Secure writes. That is only
         *   safe because [isSupported] has already verified the night-display transform is
         *   available on this device.
         * - [CallFailed]: the method exists but the call failed for another reason →
         *   likewise attempts the Settings.Secure fallback.
         */
        private enum class ReflectionOutcome {
            Success,
            MethodNotFound,
            AccessDenied,
            CallFailed,
        }

        // ── DisplayController contract ────────────────────────────────────────

        /**
         * Whether the device runs Android 10+ (API 29+), the minimum version
         * required for the native night display system.
         *
         * Exposed separately from [isSupported] so callers can distinguish
         * "this device is too old" from "permission not granted".
         */
        fun isApiSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

        /**
         * Whether [PERMISSION_WRITE_SECURE_SETTINGS] has been granted via ADB.
         *
         * Exposed separately from [isSupported] for the same reason as
         * [isApiSupported].
         */
        fun isWriteSecureSettingsGranted(): Boolean =
            context.checkSelfPermission(PERMISSION_WRITE_SECURE_SETTINGS) ==
                PackageManager.PERMISSION_GRANTED

        override fun isSupported(): Boolean {
            if (!isApiSupported()) {
                Log.d(TAG, "Not supported: API ${Build.VERSION.SDK_INT} < 29")
                return false
            }
            if (!isWriteSecureSettingsGranted()) {
                Log.d(TAG, "Not supported: WRITE_SECURE_SETTINGS not granted")
                return false
            }
            // The night-display transform must actually exist. This is what stops the raw
            // Settings.Secure fallback from black-screening Samsung/OEM devices where
            // `dumpsys color_display` reports "Night display: Not available" (issue #1),
            // while still allowing the fallback on devices where the transform works even
            // though Android 16+ denies the ColorDisplayManager reflection setters (issue #11).
            if (!isNightDisplayAvailable) {
                Log.d(TAG, "Not supported: night-display transform unavailable on this device")
                return false
            }
            Log.d(
                TAG,
                "Supported: API ${Build.VERSION.SDK_INT}, WRITE_SECURE_SETTINGS granted, " +
                    "night display available",
            )
            return true
        }

        override fun apply(state: DisplayState) {
            if (!isSupported()) return

            val warmth = state.warmth.coerceIn(0f, 1f)

            // If warmth is effectively zero, deactivate native night display
            if (warmth <= 0.01f) {
                Log.d(TAG, "Warmth is 0% — deactivating night display")
                clear()
                return
            }

            val colorTemp = mapWarmthToColorTemperature(warmth)

            Log.d(
                TAG,
                "Applying: warmth=${"%.2f".format(warmth)} → ${colorTemp}K",
            )

            // 1. Disable auto mode so system schedule does not override our curve
            val autoMode = trySetNightDisplayAutoMode(false)
            when (autoMode) {
                ReflectionOutcome.MethodNotFound, ReflectionOutcome.AccessDenied ->
                    writeSecureAutoMode(false)
                ReflectionOutcome.CallFailed -> {
                    Log.w(TAG, "Cannot control auto mode via reflection; falling back to Settings.Secure")
                    writeSecureAutoMode(false)
                }
                ReflectionOutcome.Success -> { /* reflection path handled it */ }
            }

            // 2. Set the desired color temperature BEFORE activating to ensure the
            //    first frame isn't using a stale or driver-crashing default value.
            val temperature = trySetNightDisplayColorTemperature(colorTemp)
            when (temperature) {
                ReflectionOutcome.MethodNotFound, ReflectionOutcome.AccessDenied ->
                    writeSecureColorTemperature(colorTemp)
                ReflectionOutcome.CallFailed -> {
                    Log.w(TAG, "Cannot control temperature via reflection; falling back to Settings.Secure")
                    writeSecureColorTemperature(colorTemp)
                }
                ReflectionOutcome.Success -> { /* reflection path handled it */ }
            }

            // 3. Activate night display
            val activated = trySetNightDisplayActivated(true)
            when (activated) {
                ReflectionOutcome.MethodNotFound, ReflectionOutcome.AccessDenied ->
                    writeSecureActivated(true)
                ReflectionOutcome.CallFailed -> {
                    Log.w(TAG, "Cannot activate via reflection; falling back to Settings.Secure")
                    writeSecureActivated(true)
                }
                ReflectionOutcome.Success -> { /* reflection path handled it */ }
            }
        }

        override fun clear() {
            if (!isSupported()) return
            Log.d(TAG, "Clearing — deactivating night display")
            when (trySetNightDisplayActivated(false)) {
                ReflectionOutcome.MethodNotFound, ReflectionOutcome.AccessDenied ->
                    writeSecureActivated(false)
                ReflectionOutcome.CallFailed -> {
                    Log.w(TAG, "Cannot deactivate via reflection; falling back to Settings.Secure")
                    writeSecureActivated(false)
                }
                ReflectionOutcome.Success -> { /* reflection path handled it */ }
            }
        }

        // ── Color temperature mapping ─────────────────────────────────────────

        /**
         * Maps normalized warmth `[0.0 .. 1.0]` to a color temperature in Kelvin,
         * clamped to the device's supported night-display range.
         *
         * - 0.0 → device maximum temperature (neutral — no warming)
         * - 1.0 → device minimum temperature (deep amber — maximum warmth)
         */
        private fun mapWarmthToColorTemperature(warmth: Float): Int {
            val minTemp = colorTemperatureRange.first
            val maxTemp = colorTemperatureRange.last
            return (maxTemp - (maxTemp - minTemp) * warmth)
                .roundToInt()
                .coerceIn(minTemp, maxTemp)
        }

        /**
         * Resolves the night-display color temperature bounds from the framework
         * config resources, falling back to AOSP defaults when unavailable.
         */
        private fun resolveColorTemperatureRange(): IntRange {
            val res = context.resources
            var min =
                readFrameworkColorTemperature(
                    res,
                    FRAMEWORK_MIN_TEMP_RES,
                    DEFAULT_MIN_COLOR_TEMPERATURE,
                )
            var max =
                readFrameworkColorTemperature(
                    res,
                    FRAMEWORK_MAX_TEMP_RES,
                    DEFAULT_MAX_COLOR_TEMPERATURE,
                )

            // HARDENING: ensure the range is sane. Writing 0K to Settings.Secure
            // is known to crash the display matrix (black screen) on some Samsung
            // devices. AOSP default is 2596K; we use 1000K as an absolute floor.
            if (min < 1000) {
                Log.w(TAG, "Framework reported unsafe min temp ($min K), using default")
                min = DEFAULT_MIN_COLOR_TEMPERATURE
            }
            if (max <= min) {
                Log.w(TAG, "Framework reported invalid range ($min-$max K), using default")
                max = DEFAULT_MAX_COLOR_TEMPERATURE
            }

            return min..max
        }

        /**
         * Resolves whether the night-display transform is implemented on this device by
         * reading the `config_nightDisplayAvailable` framework boolean (the same value the
         * hidden `ColorDisplayManager.isNightDisplayAvailable()` uses). Defaults to `true`
         * when the resource cannot be resolved, which is the common case.
         */
        private fun resolveNightDisplayAvailable(): Boolean {
            val res = context.resources
            return try {
                val id = res.getIdentifier(FRAMEWORK_NIGHT_DISPLAY_AVAILABLE_RES, "bool", "android")
                if (id != 0) {
                    val available = res.getBoolean(id)
                    Log.d(TAG, "Night display available: $available")
                    available
                } else {
                    Log.w(TAG, "$FRAMEWORK_NIGHT_DISPLAY_AVAILABLE_RES not found; assuming available")
                    true
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to read $FRAMEWORK_NIGHT_DISPLAY_AVAILABLE_RES: ${e.message}")
                true
            }
        }

        private fun readFrameworkColorTemperature(
            res: Resources,
            name: String,
            fallback: Int,
        ): Int =
            try {
                val id = res.getIdentifier(name, "integer", "android")
                if (id != 0) res.getInteger(id) else fallback
            } catch (e: Exception) {
                fallback
            }

        // ── Night display controls ────────────────────────────────────────────

        private fun trySetNightDisplayAutoMode(enabled: Boolean): ReflectionOutcome {
            val autoMode = if (enabled) 1 else AUTO_MODE_DISABLED
            return tryReflection(
                listOf("setAutoMode", "setNightDisplayAutoMode"),
                arrayOf(Int::class.java),
                arrayOf(autoMode),
            )
        }

        private fun trySetNightDisplayActivated(activated: Boolean): ReflectionOutcome {
            return tryReflection(
                listOf("setActivated", "setNightDisplayActivated"),
                arrayOf(Boolean::class.java),
                arrayOf(activated),
            )
        }

        private fun trySetNightDisplayColorTemperature(colorTemp: Int): ReflectionOutcome {
            return tryReflection(
                listOf("setColorTemperature", "setNightDisplayColorTemperature"),
                arrayOf(Int::class.java),
                arrayOf(colorTemp),
            )
        }

        private fun writeSecureAutoMode(enabled: Boolean) {
            try {
                Settings.Secure.putInt(
                    context.contentResolver,
                    KEY_NIGHT_DISPLAY_AUTO_MODE,
                    if (enabled) 1 else 0,
                )
            } catch (e: Exception) {
                Log.w(TAG, "Settings.Secure write failed for auto mode: ${e.message}")
            }
        }

        private fun writeSecureActivated(activated: Boolean) {
            try {
                Settings.Secure.putInt(
                    context.contentResolver,
                    KEY_NIGHT_DISPLAY_ACTIVATED,
                    if (activated) 1 else 0,
                )
            } catch (e: Exception) {
                Log.w(TAG, "Settings.Secure write failed for activated: ${e.message}")
            }
        }

        private fun writeSecureColorTemperature(colorTemp: Int) {
            try {
                Settings.Secure.putInt(
                    context.contentResolver,
                    KEY_NIGHT_DISPLAY_COLOR_TEMPERATURE,
                    colorTemp,
                )
            } catch (e: Exception) {
                Log.w(TAG, "Settings.Secure write failed for temperature: ${e.message}")
            }
        }

        /**
         * Attempts to invoke a hidden method on [colorDisplayManager] via reflection.
         * Tries multiple [methodNames] to account for AOSP version changes (e.g.
         * 'setColorTemperature' vs 'setNightDisplayColorTemperature').
         *
         * Distinguishes between "method doesn't exist" ([MethodNotFound]) and "method exists
         * but can't be called" ([AccessDenied] / [CallFailed]). All non-success outcomes fall
         * back to `Settings.Secure` in [apply]/[clear]; the safety of that fallback is
         * guaranteed by [isSupported] requiring the night-display transform to be available.
         */
        private fun tryReflection(
            methodNames: List<String>,
            paramTypes: Array<Class<*>>,
            args: Array<Any>,
        ): ReflectionOutcome {
            val manager = colorDisplayManager
            if (manager == null) return ReflectionOutcome.MethodNotFound
            for (name in methodNames) {
                try {
                    val method = manager.javaClass.getMethod(name, *paramTypes)
                    method.invoke(manager, *args)
                    return ReflectionOutcome.Success
                } catch (e: NoSuchMethodException) {
                    // Continue to next name
                } catch (e: SecurityException) {
                    Log.d(TAG, "Reflection access denied for $name (CONTROL_DISPLAY_COLOR_TRANSFORMS required)")
                    return ReflectionOutcome.AccessDenied
                } catch (e: InvocationTargetException) {
                    if (e.cause is SecurityException) {
                        Log.d(TAG, "Reflection access denied for $name (CONTROL_DISPLAY_COLOR_TRANSFORMS required)")
                        return ReflectionOutcome.AccessDenied
                    }
                    Log.w(TAG, "Reflection call failed: $name", e)
                    return ReflectionOutcome.CallFailed
                } catch (e: Exception) {
                    Log.w(TAG, "Reflection call failed: $name", e)
                    return ReflectionOutcome.CallFailed
                }
            }
            return ReflectionOutcome.MethodNotFound
        }

        companion object {
            private const val TAG = "NativeDisplayCtrl"

            /** The signature-level permission required for native night display control. */
            private const val PERMISSION_WRITE_SECURE_SETTINGS = "android.permission.WRITE_SECURE_SETTINGS"

            // Settings.Secure keys for night display (undocumented but stable across AOSP).
            private const val KEY_NIGHT_DISPLAY_ACTIVATED = "night_display_activated"
            private const val KEY_NIGHT_DISPLAY_AUTO_MODE = "night_display_auto_mode"
            private const val KEY_NIGHT_DISPLAY_COLOR_TEMPERATURE = "night_display_color_temperature"

            /** Value that disables auto mode (0 = disabled, 1 = enabled). */
            private const val AUTO_MODE_DISABLED = 0

            /** Framework config resource names for the night-display temperature bounds. */
            private const val FRAMEWORK_MIN_TEMP_RES = "config_nightDisplayColorTemperatureMin"
            private const val FRAMEWORK_MAX_TEMP_RES = "config_nightDisplayColorTemperatureMax"

            /** Framework bool mirroring `ColorDisplayManager.isNightDisplayAvailable`. */
            private const val FRAMEWORK_NIGHT_DISPLAY_AVAILABLE_RES = "config_nightDisplayAvailable"

            /** AOSP default night-display range, in Kelvin. */
            private const val DEFAULT_MIN_COLOR_TEMPERATURE = 2596
            private const val DEFAULT_MAX_COLOR_TEMPERATURE = 4082
        }
    }
