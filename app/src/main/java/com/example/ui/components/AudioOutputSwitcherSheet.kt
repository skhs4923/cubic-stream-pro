package com.example.ui.components

import android.content.Context
import android.content.Intent
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaRouter
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.SpeakerGroup
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import kotlin.math.roundToInt

data class AudioOutputRouteItem(
    val id: String,
    val name: String,
    val subtitle: String,
    val deviceType: Int,
    val isActive: Boolean,
)

/**
 * Enumerates active & connected audio output routes using zero-permission Android
 * [AudioManager] and [MediaRouter] APIs.
 */
fun queryAudioOutputRoutes(context: Context): Pair<String, List<AudioOutputRouteItem>> {
    val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    val mediaRouter = runCatching {
        context.getSystemService(Context.MEDIA_ROUTER_SERVICE) as? MediaRouter
    }.getOrNull()

    val selectedRouteName = runCatching {
        mediaRouter?.getSelectedRoute(MediaRouter.ROUTE_TYPE_LIVE_AUDIO)?.getName(context)?.toString()
    }.getOrNull()?.takeIf { it.isNotBlank() }

    val devices = runCatching {
        audioManager?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.toList().orEmpty()
    }.getOrDefault(emptyList())

    val activeExternalTypes = setOf(
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
        AudioDeviceInfo.TYPE_BLE_HEADSET,
        AudioDeviceInfo.TYPE_BLE_SPEAKER,
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        AudioDeviceInfo.TYPE_USB_HEADSET,
        AudioDeviceInfo.TYPE_USB_DEVICE,
        AudioDeviceInfo.TYPE_HDMI,
        AudioDeviceInfo.TYPE_HDMI_ARC,
    )

    val hasExternalConnected = devices.any { it.type in activeExternalTypes }
    val seenKeys = mutableSetOf<String>()
    val routes = mutableListOf<AudioOutputRouteItem>()

    devices.forEach { dev ->
        val friendly = mapAudioDevice(dev) ?: return@forEach
        val key = "${dev.type}:${friendly.first}"
        if (!seenKeys.add(key)) return@forEach

        val isSpeaker = dev.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
        val isActive = when {
            selectedRouteName != null && friendly.first.equals(selectedRouteName, ignoreCase = true) -> true
            !hasExternalConnected && isSpeaker -> true
            hasExternalConnected && dev.type in activeExternalTypes && routes.none { it.isActive } -> true
            else -> false
        }

        routes.add(
            AudioOutputRouteItem(
                id = "audio_dev_${dev.id}_${dev.type}",
                name = friendly.first,
                subtitle = friendly.second,
                deviceType = dev.type,
                isActive = isActive,
            ),
        )
    }

    if (routes.isEmpty()) {
        routes.add(
            AudioOutputRouteItem(
                id = "this_phone_speaker",
                name = selectedRouteName ?: "This Phone",
                subtitle = "Built-in Speaker",
                deviceType = AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
                isActive = true,
            ),
        )
    } else if (routes.none { it.isActive }) {
        val first = routes[0]
        routes[0] = first.copy(isActive = true)
    }

    val activeLabel = routes.firstOrNull { it.isActive }?.name ?: selectedRouteName ?: "This Phone"
    return activeLabel to routes.sortedByDescending { it.isActive }
}

private fun mapAudioDevice(device: AudioDeviceInfo): Pair<String, String>? {
    val rawName = device.productName?.toString()?.trim().orEmpty()
    val modelName = rawName.takeIf { it.isNotBlank() && !it.equals(Build.MODEL, ignoreCase = true) }
    return when (device.type) {
        AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "This Phone" to "Built-in Speaker"
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> (modelName ?: "Bluetooth Audio") to "Bluetooth A2DP"
        AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> (modelName ?: "Bluetooth Headset") to "Bluetooth Hands-Free"
        AudioDeviceInfo.TYPE_BLE_HEADSET,
        AudioDeviceInfo.TYPE_BLE_SPEAKER,
        -> (modelName ?: "Bluetooth LE Audio") to "BLE Audio Output"
        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        -> (modelName ?: "Wired Headphones") to "3.5mm Audio Jack"
        AudioDeviceInfo.TYPE_USB_HEADSET,
        AudioDeviceInfo.TYPE_USB_DEVICE,
        -> (modelName ?: "USB DAC / Audio") to "USB Audio Output"
        AudioDeviceInfo.TYPE_HDMI,
        AudioDeviceInfo.TYPE_HDMI_ARC,
        -> (modelName ?: "HDMI / TV Display") to "HDMI Output"
        else -> null
    }
}

private fun iconForDeviceType(type: Int): ImageVector = when (type) {
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
    AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
    AudioDeviceInfo.TYPE_BLE_HEADSET,
    AudioDeviceInfo.TYPE_BLE_SPEAKER,
    -> Icons.Rounded.BluetoothAudio
    AudioDeviceInfo.TYPE_WIRED_HEADSET,
    AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
    -> Icons.Rounded.Headphones
    AudioDeviceInfo.TYPE_USB_HEADSET,
    AudioDeviceInfo.TYPE_USB_DEVICE,
    -> Icons.Rounded.Usb
    AudioDeviceInfo.TYPE_HDMI,
    AudioDeviceInfo.TYPE_HDMI_ARC,
    -> Icons.Rounded.Tv
    else -> Icons.Rounded.Speaker
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioOutputSwitcherSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
) {
    if (!visible) return

    val context = LocalContext.current
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager }
    var refreshTick by remember { mutableIntStateOf(0) }
    var activeDeviceLabel by remember { mutableStateOf("This Phone") }
    var routes by remember { mutableStateOf<List<AudioOutputRouteItem>>(emptyList()) }
    var statusNote by remember { mutableStateOf<String?>(null) }

    val maxVol = remember { (audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 15).coerceAtLeast(1) }
    var currentVolFraction by remember {
        mutableFloatStateOf(
            ((audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: maxVol / 2).toFloat() / maxVol.toFloat())
                .coerceIn(0f, 1f),
        )
    }

    LaunchedEffect(visible, refreshTick) {
        val (label, discovered) = queryAudioOutputRoutes(context)
        activeDeviceLabel = label
        routes = discovered
        val vol = audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: (maxVol / 2)
        currentVolFraction = (vol.toFloat() / maxVol.toFloat()).coerceIn(0f, 1f)
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xFF181818),
        modifier = Modifier.testTag("audio_output_switcher_sheet"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SpeakerGroup,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    Column {
                        Text(
                            text = stringResource(R.string.output_switcher_title),
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = Color.White,
                        )
                        Text(
                            text = "Listening on $activeDeviceLabel",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                IconButton(
                    onClick = { refreshTick++ },
                    modifier = Modifier.testTag("output_switcher_refresh_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Refresh output devices",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Connected Audio Routes List
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                routes.forEach { route ->
                    Surface(
                        color = if (route.isActive) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                        } else {
                            Color(0xFF282828)
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable {
                                // Open Android system media output panel / Bluetooth picker when tapping a route
                                val opened = openSystemMediaOutputPicker(context)
                                if (!opened) {
                                    statusNote = "Use Bluetooth or Cast settings below to switch system route."
                                }
                                refreshTick++
                            }
                            .testTag("audio_output_route_${route.deviceType}"),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(
                                imageVector = iconForDeviceType(route.deviceType),
                                contentDescription = null,
                                tint = if (route.isActive) MaterialTheme.colorScheme.primary else Color.White,
                                modifier = Modifier.size(24.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = route.name,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (route.isActive) MaterialTheme.colorScheme.primary else Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = route.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (route.isActive) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = "Active output",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }

            statusNote?.let { msg ->
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))

            // Live Media Volume Slider
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                            contentDescription = "Media volume",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = "Device Volume",
                            style = MaterialTheme.typography.labelLarge,
                            color = Color.White,
                        )
                    }
                    Text(
                        text = "${(currentVolFraction * 100f).roundToInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Slider(
                    value = currentVolFraction,
                    onValueChange = { fraction ->
                        currentVolFraction = fraction
                        val target = (fraction * maxVol).roundToInt().coerceIn(0, maxVol)
                        runCatching {
                            audioManager?.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
                        }
                    },
                    colors = SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.primary,
                        activeTrackColor = MaterialTheme.colorScheme.primary,
                        inactiveTrackColor = Color.White.copy(alpha = 0.2f),
                    ),
                    modifier = Modifier.testTag("output_switcher_volume_slider"),
                )
            }

            // Quick Launchers for Bluetooth & Cast / Wireless Display Settings
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    },
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("output_switcher_bluetooth_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.BluetoothAudio,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.output_open_bluetooth),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                OutlinedButton(
                    onClick = {
                        val castOpened = runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_CAST_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                            true
                        }.getOrDefault(false)
                        if (!castOpened) {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_SOUND_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }
                        }
                    },
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("output_switcher_cast_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Cast,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.output_open_cast),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(Modifier.height(6.dp))
        }
    }
}

private fun openSystemMediaOutputPicker(context: Context): Boolean {
    // Android 10+ System Media Output Switcher panel (falls back cleanly if OEM doesn't expose it)
    val panelIntent = Intent("com.android.settings.panel.action.VOLUME").apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    return runCatching {
        context.startActivity(panelIntent)
        true
    }.getOrDefault(false)
}
