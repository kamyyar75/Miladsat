package com.example.ui.screens

import android.app.Activity
import android.view.WindowManager
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.SatelliteAlt
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.CityLocation
import com.example.data.model.ConnectionStatus
import com.example.data.model.DishAlignmentAngles
import com.example.data.model.SatelliteCatalog
import com.example.data.model.SatelliteInfo
import com.example.data.model.SignalTelemetry
import com.example.data.model.TransponderItem
import com.example.hardware.CompassReading
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.MidnightBorder
import com.example.ui.theme.MidnightCanvas
import com.example.ui.theme.MidnightCard
import com.example.ui.theme.MidnightCardElevated
import com.example.ui.theme.MidnightSurface
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalCrimson
import com.example.ui.theme.SignalCyan
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun SignalMeterScreen(
    connectionStatus: ConnectionStatus,
    telemetry: SignalTelemetry,
    history: List<SignalTelemetry>,
    signalErrorFa: String?,
    diagnosticNote: String = "",
    isRunningDiagnostics: Boolean = false,
    beeperEnabled: Boolean,
    rooftopMode: Boolean,
    selectedSatellite: SatelliteInfo,
    transponders: List<TransponderItem>,
    selectedCity: CityLocation,
    targetAngles: DishAlignmentAngles,
    compassReading: CompassReading,
    onStartPolling: () -> Unit,
    onStopPolling: () -> Unit,
    onToggleBeeper: (Boolean) -> Unit,
    onToggleRooftopMode: (Boolean) -> Unit,
    onSelectSatellite: (String) -> Unit,
    onTuneTransponder: (TransponderItem) -> Unit,
    onAddCustomTransponder: (satId: String, freq: Int, pol: String, sr: Int, note: String) -> Unit,
    onDeleteCustomTransponder: (TransponderItem) -> Unit,
    onSelectCity: (String) -> Unit,
    onRunDiagnostics: () -> Unit = {},
    onOpenQuickConnect: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    // Keep screen awake & start live receiver signal polling while on Signal Meter
    DisposableEffect(Unit) {
        val window = (context as? Activity)?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onStartPolling()
        onDispose {
            onStopPolling()
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    var selectedTp by remember(transponders) { mutableStateOf(transponders.firstOrNull()) }
    var showAddTpDialog by remember { mutableStateOf(false) }

    val qualityColor by animateColorAsState(
        targetValue = when {
            telemetry.qualityPercent >= 65 -> SignalEmerald
            telemetry.qualityPercent >= 35 -> SignalAmber
            else -> SignalCrimson
        },
        label = "quality_color"
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Control Strip: Lock Status + Beeper + Rooftop High-Contrast Toggle
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp),
                color = if (telemetry.isLocked) SignalEmerald.copy(alpha = 0.16f) else MidnightCard,
                border = BorderStroke(
                    1.dp,
                    if (telemetry.isLocked) SignalEmerald else MidnightBorder
                )
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = if (telemetry.isLocked) Icons.Default.CheckCircle else Icons.Default.Sensors,
                        contentDescription = null,
                        tint = if (telemetry.isLocked) SignalEmerald else TextMuted,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = when {
                            connectionStatus !is ConnectionStatus.Connected -> "رسیور متصل نیست"
                            telemetry.isLocked -> "LOCKED • سیگنال قفل شد"
                            else -> "NO LOCK • در جستجوی سیگنال"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = if (telemetry.isLocked) SignalEmerald else TextSecondary,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Beeper Toggle
            Surface(
                modifier = Modifier
                    .height(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onToggleBeeper(!beeperEnabled) }
                    .testTag("signal_beeper_toggle"),
                color = if (beeperEnabled) SignalCyan.copy(alpha = 0.2f) else MidnightCard,
                border = BorderStroke(1.dp, if (beeperEnabled) SignalCyan else MidnightBorder)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = if (beeperEnabled) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                        contentDescription = "بوق تنظیم دیش",
                        tint = if (beeperEnabled) SignalCyan else TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "بوق",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (beeperEnabled) SignalCyan else TextSecondary
                    )
                }
            }

            // Rooftop High-Contrast Toggle
            Surface(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onToggleRooftopMode(!rooftopMode) }
                    .testTag("rooftop_mode_toggle"),
                color = if (rooftopMode) SignalAmber.copy(alpha = 0.22f) else MidnightCard,
                border = BorderStroke(1.dp, if (rooftopMode) SignalAmber else MidnightBorder)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.WbSunny,
                        contentDescription = "حالت آفتاب پشت‌بام",
                        tint = if (rooftopMode) SignalAmber else TextSecondary
                    )
                }
            }
        }

        if (connectionStatus !is ConnectionStatus.Connected) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .clickable { onOpenQuickConnect() },
                color = MidnightCard,
                border = BorderStroke(1.dp, SignalCyan.copy(alpha = 0.45f))
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "برای نمایش زنده سیگنال رسیور متصل شوید",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary
                        )
                        Text(
                            text = "قطب‌نما و محاسبه زاویه دیش در پایین بدون اتصال نیز فعال است.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Button(
                        onClick = onOpenQuickConnect,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = SignalCyan,
                            contentColor = MidnightCanvas
                        )
                    ) {
                        Text("اتصال", fontWeight = FontWeight.Bold)
                    }
                }
            }
        } else if (signalErrorFa != null) {
            Surface(
                color = SignalAmber.copy(alpha = 0.14f),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, SignalAmber.copy(alpha = 0.4f))
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.WarningAmber, contentDescription = null, tint = SignalAmber)
                        Text(
                            text = signalErrorFa,
                            style = MaterialTheme.typography.bodyMedium,
                            color = SignalAmber,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = onRunDiagnostics,
                            enabled = !isRunningDiagnostics
                        ) {
                            Text(
                                text = if (isRunningDiagnostics) "در حال تست…" else "تست پاسخ",
                                color = SignalCyan,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    if (diagnosticNote.isNotBlank()) {
                        Text(
                            text = diagnosticNote,
                            fontFamily = JetBrainsMonoFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                }
            }
        }

        // Main Signal Gauges (Standard vs Rooftop High-Visibility Mode)
        if (rooftopMode) {
            RooftopLargeReadout(telemetry = telemetry, qualityColor = qualityColor)
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                SignalArcGaugeCard(
                    titleFa = "قدرت سیگنال",
                    subtitleMono = "${telemetry.agcDbm} dBm",
                    percent = telemetry.strengthPercent,
                    accentColor = SignalCyan,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("signal_strength_gauge")
                )
                SignalArcGaugeCard(
                    titleFa = "کیفیت (SNR)",
                    subtitleMono = String.format(Locale.US, "%.1f dB", telemetry.snrDb),
                    percent = telemetry.qualityPercent,
                    accentColor = qualityColor,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("signal_quality_gauge")
                )
            }
        }

        // Active Receiver Channel/TP Metadata Pill
        if (telemetry.activeChannelName.isNotBlank() || telemetry.activeTransponder.isNotBlank()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MidnightCard,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MidnightBorder)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = telemetry.activeChannelName.ifBlank { "تیونر فعال" },
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary
                    )
                    Text(
                        text = listOf(telemetry.activeSatellite, telemetry.activeTransponder)
                            .filter { it.isNotBlank() }
                            .joinToString(" • "),
                        fontFamily = JetBrainsMonoFamily,
                        style = MaterialTheme.typography.labelMedium,
                        color = SignalCyan
                    )
                }
            }
        }

        // Real-Time Signal History Waveform Chart
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MidnightCard,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, MidnightBorder)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "نمودار زنده نوسان سیگنال",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        LegendDot("قدرت", SignalCyan)
                        LegendDot("کیفیت", SignalEmerald)
                    }
                }
                Spacer(Modifier.height(10.dp))
                SignalWaveformChart(
                    history = history,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(110.dp)
                )
            }
        }

        // Satellite & Transponder Tuner Card
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MidnightCard,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, MidnightBorder)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.SatelliteAlt, contentDescription = null, tint = SignalCyan)
                        Text("انتخاب ماهواره و فرکانس مرجع", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    }
                    OutlinedButton(
                        onClick = { showAddTpDialog = true },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        border = BorderStroke(1.dp, SignalCyan.copy(alpha = 0.5f))
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, tint = SignalCyan, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("فرکانس جدید", color = SignalCyan, style = MaterialTheme.typography.labelLarge)
                    }
                }

                // Satellite Selector Chips
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(SatelliteCatalog.satellites) { sat ->
                        FilterChip(
                            selected = sat.id == selectedSatellite.id,
                            onClick = { onSelectSatellite(sat.id) },
                            label = { Text(sat.nameFa) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = SignalCyan.copy(alpha = 0.2f),
                                selectedLabelColor = SignalCyan
                            )
                        )
                    }
                }

                // Transponder Cards
                transponders.forEach { tp ->
                    val isSel = selectedTp?.formatted == tp.formatted
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { selectedTp = tp },
                        color = if (isSel) MidnightCardElevated else MidnightSurface,
                        border = BorderStroke(1.dp, if (isSel) SignalCyan else MidnightBorder)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${tp.formatted} • FEC ${tp.fec}",
                                    fontFamily = JetBrainsMonoFamily,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isSel) SignalCyan else TextPrimary
                                )
                                if (tp.noteFa.isNotBlank()) {
                                    Text(
                                        text = tp.noteFa,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = TextSecondary
                                    )
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (tp.isCustom) {
                                    IconButton(onClick = { onDeleteCustomTransponder(tp) }) {
                                        Icon(Icons.Default.Delete, contentDescription = "حذف فرکانس", tint = SignalCrimson)
                                    }
                                }
                                Button(
                                    onClick = {
                                        selectedTp = tp
                                        onTuneTransponder(tp)
                                    },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = SignalCyan,
                                        contentColor = MidnightCanvas
                                    )
                                ) {
                                    Text("ارسال", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Dish Alignment Compass & Angle Calculator (Real Android Sensors)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MidnightCard,
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, MidnightBorder)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.Explore, contentDescription = null, tint = SignalEmerald)
                    Text(
                        text = "قطب‌نما و زوایای تنظیم دیش (${selectedSatellite.nameFa})",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary
                    )
                }

                // City selector
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(SatelliteCatalog.cities) { city ->
                        FilterChip(
                            selected = city.nameFa == selectedCity.nameFa,
                            onClick = { onSelectCity(city.nameFa) },
                            label = { Text(city.nameFa) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = SignalEmerald.copy(alpha = 0.2f),
                                selectedLabelColor = SignalEmerald
                            )
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Live Compass Dial
                    DishCompassDial(
                        phoneAzimuthDeg = compassReading.azimuthDeg,
                        targetAzimuthDeg = targetAngles.azimuthTrueDeg.toFloat(),
                        modifier = Modifier.size(132.dp)
                    )

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        AngleStatRow(
                            label = "سمت هدف (Azimuth)",
                            value = String.format(Locale.US, "%.1f°", targetAngles.azimuthTrueDeg),
                            color = SignalCyan
                        )
                        AngleStatRow(
                            label = "ارتفاع (Elevation)",
                            value = String.format(Locale.US, "%.1f°", targetAngles.elevationDeg),
                            color = SignalEmerald
                        )
                        AngleStatRow(
                            label = "ساعت ال‌ان‌بی (Skew)",
                            value = String.format(Locale.US, "%+.1f°", targetAngles.lnbSkewDeg),
                            color = SignalAmber
                        )
                        AngleStatRow(
                            label = if (compassReading.hasSensors) "زاویه فعلی گوشی" else "سنسور قطب‌نما موجود نیست",
                            value = if (compassReading.hasSensors) {
                                String.format(Locale.US, "%.0f°", compassReading.azimuthDeg)
                            } else "--",
                            color = TextPrimary
                        )
                    }
                }
            }
        }
    }

    if (showAddTpDialog) {
        AddCustomTransponderDialog(
            satelliteName = selectedSatellite.nameFa,
            onDismiss = { showAddTpDialog = false },
            onSave = { freq, pol, sr, note ->
                onAddCustomTransponder(selectedSatellite.id, freq, pol, sr, note)
                showAddTpDialog = false
            }
        )
    }
}

@Composable
private fun SignalArcGaugeCard(
    titleFa: String,
    subtitleMono: String,
    percent: Int,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val animatedSweep by animateFloatAsState(
        targetValue = (percent.coerceIn(0, 100) / 100f) * 240f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "arc_sweep"
    )

    Surface(
        modifier = modifier,
        color = MidnightCard,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, MidnightBorder)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = titleFa,
                style = MaterialTheme.typography.titleMedium,
                color = TextSecondary
            )
            Spacer(Modifier.height(8.dp))
            Box(
                modifier = Modifier.size(128.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val strokeWidth = 14.dp.toPx()
                    val pad = strokeWidth / 2f
                    val arcSize = Size(size.width - strokeWidth, size.height - strokeWidth)
                    val topLeft = Offset(pad, pad)

                    // Background track
                    drawArc(
                        color = MidnightSurface,
                        startAngle = 150f,
                        sweepAngle = 240f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                    )

                    // Active signal arc
                    if (animatedSweep > 0.5f) {
                        drawArc(
                            color = accentColor,
                            startAngle = 150f,
                            sweepAngle = animatedSweep,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                        )
                    }
                }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "$percent%",
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 28.sp,
                        color = TextPrimary
                    )
                    Text(
                        text = subtitleMono,
                        fontFamily = JetBrainsMonoFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = accentColor
                    )
                }
            }
        }
    }
}

@Composable
private fun RooftopLargeReadout(
    telemetry: SignalTelemetry,
    qualityColor: Color
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MidnightCardElevated,
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(2.dp, qualityColor)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("کیفیت (SNR)", style = MaterialTheme.typography.titleLarge, color = TextSecondary)
                    Text(
                        text = String.format(Locale.US, "%.1f dB", telemetry.snrDb),
                        fontFamily = JetBrainsMonoFamily,
                        style = MaterialTheme.typography.titleMedium,
                        color = qualityColor
                    )
                }
                Text(
                    text = "${telemetry.qualityPercent}%",
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 54.sp,
                    color = qualityColor
                )
            }
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MidnightCard,
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(2.dp, SignalCyan)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("قدرت (STR)", style = MaterialTheme.typography.titleLarge, color = TextSecondary)
                    Text(
                        text = "${telemetry.agcDbm} dBm",
                        fontFamily = JetBrainsMonoFamily,
                        style = MaterialTheme.typography.titleMedium,
                        color = SignalCyan
                    )
                }
                Text(
                    text = "${telemetry.strengthPercent}%",
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 48.sp,
                    color = SignalCyan
                )
            }
        }
    }
}

@Composable
private fun SignalWaveformChart(
    history: List<SignalTelemetry>,
    modifier: Modifier = Modifier
) {
    Canvas(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(MidnightSurface)
    ) {
        // Horizontal grid lines (25%, 50%, 75%)
        listOf(0.25f, 0.5f, 0.75f).forEach { frac ->
            val y = size.height * (1f - frac)
            drawLine(
                color = MidnightBorder,
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = 1.dp.toPx()
            )
        }

        if (history.size < 2) return@Canvas

        val maxPoints = 60
        val stepX = size.width / (maxPoints - 1).toFloat()
        val startOffset = (maxPoints - history.size).coerceAtLeast(0)

        val strengthPath = Path()
        val qualityPath = Path()

        history.forEachIndexed { idx, sample ->
            val x = (startOffset + idx) * stepX
            val yStr = size.height - (sample.strengthPercent.coerceIn(0, 100) / 100f) * size.height
            val yQual = size.height - (sample.qualityPercent.coerceIn(0, 100) / 100f) * size.height

            if (idx == 0) {
                strengthPath.moveTo(x, yStr)
                qualityPath.moveTo(x, yQual)
            } else {
                strengthPath.lineTo(x, yStr)
                qualityPath.lineTo(x, yQual)
            }
        }

        drawPath(
            path = strengthPath,
            color = SignalCyan,
            style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
        )
        drawPath(
            path = qualityPath,
            color = SignalEmerald,
            style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
        )
    }
}

@Composable
private fun DishCompassDial(
    phoneAzimuthDeg: Float,
    targetAzimuthDeg: Float,
    modifier: Modifier = Modifier
) {
    var diff = targetAzimuthDeg - phoneAzimuthDeg
    if (diff > 180f) diff -= 360f
    if (diff < -180f) diff += 360f
    val isAligned = abs(diff) <= 5f

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val radius = size.minDimension / 2f - 8.dp.toPx()
            val center = Offset(size.width / 2f, size.height / 2f)

            drawCircle(
                color = MidnightSurface,
                radius = radius,
                center = center
            )
            drawCircle(
                color = if (isAligned) SignalEmerald else MidnightBorder,
                radius = radius,
                center = center,
                style = Stroke(width = 2.dp.toPx())
            )

            // Target satellite marker relative to phone heading
            val relRad = Math.toRadians((diff - 90f).toDouble())
            val satPos = Offset(
                center.x + (radius - 10.dp.toPx()) * cos(relRad).toFloat(),
                center.y + (radius - 10.dp.toPx()) * sin(relRad).toFloat()
            )
            drawLine(
                color = if (isAligned) SignalEmerald else SignalCyan,
                start = center,
                end = satPos,
                strokeWidth = 3.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawCircle(
                color = if (isAligned) SignalEmerald else SignalCyan,
                radius = 7.dp.toPx(),
                center = satPos
            )
            drawCircle(
                color = TextPrimary,
                radius = 4.dp.toPx(),
                center = center
            )
        }
    }
}

@Composable
private fun LegendDot(label: String, color: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(label, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
    }
}

@Composable
private fun AngleStatRow(label: String, value: String, color: Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
        Text(
            text = value,
            fontFamily = JetBrainsMonoFamily,
            fontWeight = FontWeight.Bold,
            color = color
        )
    }
}

@Composable
private fun AddCustomTransponderDialog(
    satelliteName: String,
    onDismiss: () -> Unit,
    onSave: (freq: Int, pol: String, sr: Int, note: String) -> Unit
) {
    var freqText by remember { mutableStateOf("11881") }
    var pol by remember { mutableStateOf("V") }
    var srText by remember { mutableStateOf("27500") }
    var note by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MidnightCard,
        title = { Text("افزودن فرکانس به $satelliteName", color = TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = freqText,
                    onValueChange = { freqText = it.filter(Char::isDigit) },
                    label = { Text("فرکانس (MHz)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = pol == "V",
                        onClick = { pol = "V" },
                        label = { Text("عمودی (V)") }
                    )
                    FilterChip(
                        selected = pol == "H",
                        onClick = { pol = "H" },
                        label = { Text("افقی (H)") }
                    )
                }
                OutlinedTextField(
                    value = srText,
                    onValueChange = { srText = it.filter(Char::isDigit) },
                    label = { Text("سیمبل‌ریت (Symbol Rate)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("توضیح (اختیاری)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val f = freqText.toIntOrNull() ?: return@Button
                    val sr = srText.toIntOrNull() ?: return@Button
                    onSave(f, pol, sr, note)
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = SignalCyan,
                    contentColor = MidnightCanvas
                )
            ) {
                Text("ذخیره", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("انصراف", color = TextSecondary)
            }
        }
    )
}
