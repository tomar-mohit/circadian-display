package com.circadiandisplay.app.ui.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.circadiandisplay.app.data.settings.ThemeMode
import com.circadiandisplay.core.curve.DisplayMode

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onNavigateBack: () -> Unit,
    onNavigateToExclusions: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is SettingsEvent.ShowToast -> {
                    Toast.makeText(context, event.message, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    // Re-read system permission state whenever the screen resumes, so the
    // status rows stay in sync after the user returns from system settings.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    viewModel.refreshPermissions()
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                        )
                    }
                },
                colors =
                    TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ),
            )
        },
        modifier = modifier,
    ) { innerPadding ->
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SectionHeader("Display Mode")

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
            ) {
                Column(modifier = Modifier.padding(8.dp)) {
                    ModeOption(
                        label = "Native (Hardware)",
                        description =
                            "True hardware color temperature via Android Night Light. " +
                                "Crisp contrast, zero overlay lag. Dimming is not applied in " +
                                "Native Mode. (Android 10+; requires WRITE_SECURE_SETTINGS " +
                                "via ADB.)",
                        selected = state.displayMode == DisplayMode.NATIVE,
                        enabled = true,
                        onClick = { viewModel.setDisplayMode(DisplayMode.NATIVE) },
                    )
                    ModeOption(
                        label = "Overlay (Software)",
                        description =
                            "Full-screen tint layer. Works everywhere without ADB, " +
                                "supports independent dimming.",
                        selected = state.displayMode == DisplayMode.OVERLAY,
                        enabled = true,
                        onClick = { viewModel.setDisplayMode(DisplayMode.OVERLAY) },
                    )
                }
            }

            if (!state.nativeSupported && state.displayMode == DisplayMode.NATIVE) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors =
                        androidx.compose.material3.CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                        ),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        if (!state.nativeApiSupported) {
                            Text(
                                text = "Native Mode requires Android 10+",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text =
                                    "Native (Hardware) mode uses Android's Night Light color " +
                                        "system, which is only available on Android 10 (API 29) " +
                                        "and newer. Your device runs an older version of Android, " +
                                        "so please use Overlay (Software) mode instead.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        } else {
                            Text(
                                text = "Native Mode requires ADB setup",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text =
                                    "Native Mode requires Android 10+ (API 29+) and the " +
                                        "WRITE_SECURE_SETTINGS permission. Run this command " +
                                        "from your computer:\n" +
                                        "adb shell pm grant com.circadiandisplay.app " +
                                        "android.permission.WRITE_SECURE_SETTINGS\n\n" +
                                        "Note: On Xiaomi/Realme/Oppo/OnePlus devices, enable " +
                                        "'Disable permission monitoring' or 'USB debugging (Security settings)' " +
                                        "in Developer Options first.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                    }
                }
            }

            SectionHeader("Appearance")

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
            ) {
                Column(modifier = Modifier.padding(8.dp)) {
                    ModeOption(
                        label = "System default",
                        description = "Match your device's dark mode setting",
                        selected = state.themeMode == ThemeMode.SYSTEM,
                        enabled = true,
                        onClick = { viewModel.setThemeMode(ThemeMode.SYSTEM) },
                    )
                    ModeOption(
                        label = "Light",
                        description = "Always light, whatever the device is set to",
                        selected = state.themeMode == ThemeMode.LIGHT,
                        enabled = true,
                        onClick = { viewModel.setThemeMode(ThemeMode.LIGHT) },
                    )
                    ModeOption(
                        label = "Dark",
                        description = "Always dark, whatever the device is set to",
                        selected = state.themeMode == ThemeMode.DARK,
                        enabled = true,
                        onClick = { viewModel.setThemeMode(ThemeMode.DARK) },
                    )
                }
            }

            SectionHeader("Permissions")

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    PermissionRow(
                        title = "Draw over other apps",
                        granted = state.overlayPermissionGranted,
                        grantedText = "Granted",
                        deniedText = "Required for Overlay Mode",
                    )
                    if (!state.overlayPermissionGranted) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Button(
                            onClick = { openOverlayPermissionSettings(context) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Grant overlay permission")
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    PermissionRow(
                        title = "Battery optimization",
                        granted = state.batteryOptimizationIgnored,
                        grantedText = "Unrestricted",
                        deniedText = "Optional for strict ROMs",
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text =
                            "Exact alarms keep curve updates on schedule. Unrestricted " +
                                "battery is optional for devices that still delay background work.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (!state.batteryOptimizationIgnored) {
                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = { openBatteryOptimizationSettings(context) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Open battery settings")
                        }
                    }

                    if (state.exactAlarmRowVisible) {
                        Spacer(modifier = Modifier.height(16.dp))

                        PermissionRow(
                            title = "Alarms & reminders",
                            granted = state.exactAlarmAllowed,
                            grantedText = "Allowed",
                            deniedText = "Updates may be delayed by hours",
                        )
                        if (!state.exactAlarmAllowed) {
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = { requestExactAlarmPermission(context) },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Allow exact alarms")
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text =
                                    "Lets the app switch warmth at the exact minute your " +
                                        "curve changes, even in deep sleep.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            SectionHeader("App Exclusions")

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
            ) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onNavigateToExclusions)
                            .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Manage excluded apps",
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "Pause adjustments while specific apps are open",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            SectionHeader("About")

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Version ${appVersionName(context)}",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Privacy Policy",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier =
                            Modifier
                                .clickable { openUrl(context, PRIVACY_POLICY_URL) },
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text =
                            "Native Mode uses Android's night display system (Android 10+ / " +
                                "API 29), which only adjusts color temperature — dimming is " +
                                "not applied in Native Mode. It requires the " +
                                "WRITE_SECURE_SETTINGS permission, granted via ADB:\n" +
                                "adb shell pm grant com.circadiandisplay.app " +
                                "android.permission.WRITE_SECURE_SETTINGS",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun ModeOption(
    label: String,
    description: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(enabled = enabled, onClick = onClick)
                .padding(horizontal = 8.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(
            selected = selected,
            onClick = null,
            enabled = enabled,
        )
        Column(modifier = Modifier.padding(start = 8.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color =
                    if (enabled) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.error
                    },
            )
        }
    }
}

@Composable
private fun PermissionRow(
    title: String,
    granted: Boolean,
    grantedText: String,
    deniedText: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
        )
        Text(
            text = if (granted) grantedText else deniedText,
            style = MaterialTheme.typography.bodyMedium,
            color =
                if (granted) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.error
                },
        )
    }
}

private fun openOverlayPermissionSettings(context: Context) {
    val intent =
        Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}"),
        )
    context.startActivity(intent)
}

private fun openBatteryOptimizationSettings(context: Context) {
    val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
    runCatching { context.startActivity(intent) }
}

private fun requestExactAlarmPermission(context: Context) {
    val intent =
        Intent(
            Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
            Uri.parse("package:${context.packageName}"),
        )
    context.startActivity(intent)
}

private fun appVersionName(context: Context): String =
    runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull() ?: "unknown"

private fun openUrl(
    context: Context,
    url: String,
) {
    val intent =
        Intent(
            Intent.ACTION_VIEW,
            Uri.parse(url),
        )
    runCatching {
        context.startActivity(intent)
    }
}

/**
 * Hosted privacy-policy URL. Google Play requires an active, publicly accessible,
 * non-geofenced, non-PDF, non-editable page; this public GitHub blob currently
 * meets those conditions. Move it to GitHub Pages if review rejects the URL.
 * The policy source lives in `PRIVACY_POLICY.md` at the repository root.
 */
private const val PRIVACY_POLICY_URL =
    "https://github.com/tomar-mohit/circadian-display/blob/main/PRIVACY_POLICY.md"
