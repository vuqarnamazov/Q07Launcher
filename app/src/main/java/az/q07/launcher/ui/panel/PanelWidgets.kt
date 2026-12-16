package az.q07.launcher.ui.panel

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.media.MediaMetadata
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Work
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import az.q07.launcher.data.AppEntry
import az.q07.launcher.data.AppRepository
import az.q07.launcher.data.AppSettings
import az.q07.launcher.data.AppVisibility
import az.q07.launcher.data.ChatMessage
import az.q07.launcher.data.FactoryBridge
import az.q07.launcher.data.FactoryJob
import az.q07.launcher.data.LauncherPrefs
import az.q07.launcher.data.MediaRepo
import az.q07.launcher.data.MessagesRepo
import az.q07.launcher.data.ObdMonitor
import az.q07.launcher.data.PhoneApps
import az.q07.launcher.data.PhoneLink
import az.q07.launcher.data.QuickActions
import az.q07.launcher.data.RecentApps
import az.q07.launcher.data.VehicleControl
import az.q07.launcher.data.VehicleQuickControlHelper
import az.q07.launcher.data.VehicleTelemetryReader
import az.q07.launcher.data.WazeEmbed
import az.q07.launcher.data.WeatherRepo
import az.q07.launcher.modules.TripModule
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private val AZ = Locale.forLanguageTag("az-AZ")
private val innerShape = RoundedCornerShape(16.dp)

@Composable
internal fun PanelText(
    text: String, size: TextUnit, color: Color = LocalPanel.current.text, modifier: Modifier = Modifier,
    weight: FontWeight = FontWeight.Normal, lines: Int = 1
) = Text(text, modifier, color = color, fontSize = size, lineHeight = size * 1.22f, fontWeight = weight,
    maxLines = lines, overflow = TextOverflow.Ellipsis)

@Composable
internal fun RoundButton(
    icon: ImageVector, label: String, size: Dp = 60.dp, filled: Boolean = false, onClick: () -> Unit
) {
    val c = LocalPanel.current
    Box(
        Modifier.size(size).clip(CircleShape).background(if (filled) c.accent else c.inner).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Icon(icon, label, tint = if (filled) c.onAccent else c.text, modifier = Modifier.size(size * 0.5f)) }
}

/** Maşının göstəriciləri bir yerdə: baş qurğu, sonra OBD, sonra GPS */
internal data class CarNumbers(val speed: Int?, val gear: String?, val battery: Int?, val range: Int?, val outside: Int?)

@Composable
internal fun rememberCar(): CarNumbers {
    val t by VehicleTelemetryReader.state.collectAsState()
    val obd by ObdMonitor.state.collectAsState()
    val gps = if (TripModule.hasFix) TripModule.speedKmh else null
    return CarNumbers(
        speed = (t.speedKmh?.toDouble() ?: obd.values["speed"]?.takeIf { obd.connected } ?: gps)?.roundToInt(),
        gear = t.gear,
        battery = t.batteryPercent ?: obd.values["soc"]?.roundToInt(),
        range = t.rangeKm,
        outside = (t.outerTempC?.toDouble() ?: obd.values["ambient"])?.roundToInt()
    )
}

@Composable
internal fun WidgetBody(p: Placed, apps: List<AppEntry>?) = when (p.type) {
    PanelWidget.MAP -> MapWidget(p)
    PanelWidget.SPEED -> SpeedWidget()
    PanelWidget.MUSIC -> MusicWidget(p)
    PanelWidget.MESSAGES -> MessagesWidget(p)
    PanelWidget.CLOCK -> ClockWidget(p)
    PanelWidget.WEATHER -> WeatherWidget(p)
    PanelWidget.ROUTE -> RouteWidget(p)
    PanelWidget.TRIP -> TripWidget(p)
    PanelWidget.CONTROLS -> ControlsWidget()
    PanelWidget.TYRES -> TyresWidget(p)
    PanelWidget.CAR -> CarWidget()
    PanelWidget.APPS -> AppsWidget(p, apps)
    PanelWidget.ASSISTANT -> AssistantWidget()
}

// ───────────── Xəritə və marşrut ─────────────

@Composable
private fun MapWidget(p: Placed) {
    val context = LocalContext.current
    val c = LocalPanel.current
    val map = rememberMapState()
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) TripModule.start(context.applicationContext)
    }
    TripModule.Tracking()
    val activity = context as? android.app.Activity
    val waze = p.w >= 3 && activity != null
    val strip = 64.dp
    Column(Modifier.fillMaxSize()) {
    Box(Modifier.weight(1f).fillMaxWidth().onGloballyPositioned { c ->
        val b = c.boundsInWindow()
        val loc = IntArray(2)
        activity?.window?.decorView?.getLocationOnScreen(loc)
        if (waze && b.width > 0) WazeEmbed.area = android.graphics.Rect(b.left.toInt() + loc[0], b.top.toInt() + loc[1], b.right.toInt() + loc[0], b.bottom.toInt() + loc[1])
    }) {
        PanelMap(map, Modifier.fillMaxSize())
        Column(
            Modifier.align(Alignment.TopEnd).padding(12.dp).clip(RoundedCornerShape(30.dp)).background(c.glass).padding(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            RoundButton(Icons.Filled.Add, "Yaxınlaşdır", 52.dp) { map.zoomBy(1) }
            RoundButton(Icons.Filled.Remove, "Uzaqlaşdır", 52.dp) { map.zoomBy(-1) }
            RoundButton(Icons.Filled.MyLocation, "Mən haradayam", 52.dp, filled = map.follow) {
                map.follow = true
                if (!TripModule.hasPermission(context)) ask.launch(Manifest.permission.ACCESS_FINE_LOCATION)
                else if (TripModule.last == null) QuickActions.toast(context, "GPS siqnalı gözlənilir")
            }
        }
        if (p.w >= 3) Row(
            Modifier.align(Alignment.BottomEnd).padding(12.dp).height(56.dp).clip(RoundedCornerShape(28.dp))
                .background(c.accent).clickable { if (waze && WazeEmbed.installed(context)) WazeEmbed.want() else QuickActions.openNavigation(context) }.padding(horizontal = 24.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(Icons.Filled.Navigation, null, tint = c.onAccent, modifier = Modifier.size(24.dp))
            PanelText("Marşrut", 20.sp, c.onAccent, weight = FontWeight.SemiBold)
        }
    }
    // Waze açıq olanda vidjetin altında idarə zolağı qalır
    if (waze && WazeEmbed.wanted) Row(Modifier.fillMaxWidth().height(strip).padding(6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf<Pair<String, () -> Unit>>(
            "Waze-i bağla" to { WazeEmbed.close(activity!!) },
            "Tam ekran" to { WazeEmbed.fullScreen(activity!!) }
        ).forEach { (t, f) ->
            Box(Modifier.weight(1f).fillMaxHeight().clip(innerShape).background(c.inner).clickable(onClick = f), contentAlignment = Alignment.Center) {
                PanelText(t, 18.sp, weight = FontWeight.Medium)
            }
        }
    }
    }
}

/** Waze-də saxlanmış ünvana marşrut */
private fun routeTo(context: android.content.Context, favorite: String) {
    val i = Intent(Intent.ACTION_VIEW, Uri.parse("waze://?favorite=$favorite&navigate=yes"))
    if (!QuickActions.start(context, i)) QuickActions.openNavigation(context)
}

@Composable
private fun RouteWidget(p: Placed) {
    val context = LocalContext.current
    val c = LocalPanel.current
    val turn by MessagesRepo.turn.collectAsState()
    @Composable fun place(title: String, icon: ImageVector, fav: String, m: Modifier) = Row(
        m.clip(innerShape).background(c.inner).clickable { routeTo(context, fav) }.padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(icon, null, tint = c.accent, modifier = Modifier.size(30.dp))
        PanelText(title, 20.sp, weight = FontWeight.Medium)
    }
    val head: @Composable (Modifier) -> Unit = { m ->
        Row(m.clickable { QuickActions.openNavigation(context) }, verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Icon(Icons.Filled.Navigation, null, tint = c.accent, modifier = Modifier.size(44.dp))
            Column {
                PanelText(turn?.title ?: "Hara gedirik?", 26.sp, weight = FontWeight.SemiBold)
                PanelText(turn?.text?.ifBlank { null } ?: "Naviqasiyanı açmaq üçün toxunun", 16.sp, c.dim)
            }
        }
    }
    when {
        p.w >= 3 -> Row(Modifier.fillMaxSize().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            head(Modifier.weight(if (p.w == 4) 1.5f else 1f).fillMaxHeight())
            place("Ev", Icons.Filled.Home, "home", Modifier.weight(if (p.w == 4) 0.75f else 0.5f).fillMaxHeight())
            place("İş", Icons.Filled.Work, "work", Modifier.weight(if (p.w == 4) 0.75f else 0.5f).fillMaxHeight())
        }
        else -> Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (p.h > 1) head(Modifier.weight(1f).fillMaxWidth())
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                place("Ev", Icons.Filled.Home, "home", Modifier.weight(1f).fillMaxHeight())
                place("İş", Icons.Filled.Work, "work", Modifier.weight(1f).fillMaxHeight())
            }
        }
    }
}

// ───────────── Sürüş ─────────────

@Composable
private fun SpeedWidget() {
    val c = LocalPanel.current
    val car = rememberCar()
    TripModule.Tracking()
    Row(Modifier.fillMaxSize().padding(18.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
            val side = minOf(maxWidth, maxHeight)
            Box(Modifier.size(side), contentAlignment = Alignment.Center) {
                val f = ((car.speed ?: 0) / 180f).coerceIn(0f, 1f)
                Canvas(Modifier.fillMaxSize()) {
                    val sw = 14.dp.toPx()
                    val o = Offset(sw / 2, sw / 2)
                    val s = Size(size.width - sw, size.height - sw)
                    drawArc(c.inner, 140f, 260f, false, o, s, style = Stroke(sw, cap = StrokeCap.Round))
                    if (f > 0f) drawArc(c.accent, 140f, 260f * f, false, o, s, style = Stroke(sw, cap = StrokeCap.Round))
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    PanelText(car.speed?.toString() ?: "—", (side.value * 0.31f).coerceIn(44f, 96f).sp, weight = FontWeight.Light)
                    PanelText("km/saat", 17.sp, c.dim)
                }
            }
        }
        BoxWithConstraints(Modifier.width(88.dp).fillMaxHeight()) {
          val gearH = ((maxHeight - 108.dp) / 4).coerceIn(24.dp, 40.dp)
          Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
            Column(Modifier.fillMaxWidth().clip(innerShape).background(c.inner).padding(6.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                listOf("P", "R", "N", "D").forEach { g ->
                    val on = car.gear == g
                    Box(Modifier.fillMaxWidth().height(gearH).clip(RoundedCornerShape(11.dp))
                        .background(if (on) c.accent else Color.Transparent), contentAlignment = Alignment.Center) {
                        PanelText(g, 20.sp, if (on) c.onAccent else c.dim, weight = if (on) FontWeight.Bold else FontWeight.Medium)
                    }
                }
            }
            Column {
                PanelText(car.battery?.let { "$it%" } ?: "—", 26.sp, weight = FontWeight.SemiBold)
                LevelBar((car.battery ?: 0) / 100f, if ((car.battery ?: 100) < 20) c.warn else c.good)
                PanelText(car.range?.let { "$it km" } ?: "Batareya", 16.sp, c.dim, Modifier.padding(top = 6.dp))
            }
          }
        }
    }
}

@Composable
private fun LevelBar(f: Float, color: Color) {
    val c = LocalPanel.current
    Box(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(c.inner)) {
        Box(Modifier.fillMaxWidth(f.coerceIn(0f, 1f)).fillMaxHeight().clip(CircleShape).background(color))
    }
}

@Composable
private fun Figure(value: String, label: String, modifier: Modifier = Modifier) {
    val c = LocalPanel.current
    Column(modifier) {
        PanelText(value, 32.sp, weight = FontWeight.Light)
        PanelText(label, 15.sp, c.dim)
    }
}

@Composable
private fun TripWidget(p: Placed) {
    TripModule.Tracking()
    val now by produceState(System.currentTimeMillis()) { while (true) { delay(20_000); value = System.currentTimeMillis() } }
    val mins = ((now - TripModule.tripStart) / 60_000).coerceAtLeast(0)
    val km = TripModule.tripMeters / 1000
    Row(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Figure("%.1f".format(AZ, km), "km yol", Modifier.weight(1f))
        if (p.w > 1) {
            Figure("%d:%02d".format(mins / 60, mins % 60), "vaxt", Modifier.weight(1f))
            Figure(if (mins > 0) (km / (mins / 60.0)).roundToInt().toString() else "—", "orta sürət", Modifier.weight(1f))
        }
    }
}

@Composable
private fun CarWidget() {
    val c = LocalPanel.current
    val car = rememberCar()
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 10.dp), verticalArrangement = Arrangement.SpaceEvenly) {
        PanelText("Batareya", 16.sp, c.dim)
        PanelText(car.battery?.let { "$it%" } ?: "—", 34.sp, weight = FontWeight.Light)
        LevelBar((car.battery ?: 0) / 100f, if ((car.battery ?: 100) < 20) c.warn else c.good)
        PanelText(listOfNotNull(car.range?.let { "$it km" }, car.outside?.let { "çöldə $it°" }).joinToString(" · ").ifEmpty { "Məlumat yoxdur" }, 16.sp, c.dim)
    }
}

@Composable
private fun TyresWidget(p: Placed) {
    val context = LocalContext.current
    val c = LocalPanel.current
    val t by FactoryBridge.tyres.collectAsState()
    LaunchedEffect(Unit) {
        val a = context as? Activity
        if (a != null && FactoryBridge.tyres.value == null && VehicleQuickControlHelper.isServiceEnabled(a)) FactoryBridge.enqueue(a, FactoryJob.ReadHome)
    }
    @Composable fun cell(v: String?, label: String, m: Modifier) = Column(
        m.clip(innerShape).background(c.inner).padding(horizontal = 14.dp, vertical = 8.dp), verticalArrangement = Arrangement.Center
    ) {
        PanelText(v?.ifBlank { null } ?: "—", if (p.h > 1) 30.sp else 21.sp, weight = FontWeight.Medium)
        if (p.h > 1) PanelText(label, 15.sp, c.dim)
    }
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (p.h > 1) PanelText("Təkərlər" + (t?.unit?.takeIf { it.isNotBlank() }?.let { ", $it" } ?: ""), 18.sp, weight = FontWeight.Medium)
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            cell(t?.fl, "ön sol", Modifier.weight(1f).fillMaxHeight()); cell(t?.fr, "ön sağ", Modifier.weight(1f).fillMaxHeight())
        }
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            cell(t?.rl, "arxa sol", Modifier.weight(1f).fillMaxHeight()); cell(t?.rr, "arxa sağ", Modifier.weight(1f).fillMaxHeight())
        }
    }
}

@Composable
private fun ControlsWidget() {
    val context = LocalContext.current
    val activity = context as? Activity
    val c = LocalPanel.current
    val current by FactoryBridge.current.collectAsState()
    val labels by FactoryBridge.labels.collectAsState()
    val busy by FactoryBridge.busyControl.collectAsState()
    val working by FactoryBridge.working.collectAsState()
    LaunchedEffect(Unit) { if (activity != null && FactoryBridge.current.value.isEmpty()) VehicleQuickControlHelper.refresh(activity) }
    Column(Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        listOf(VehicleControl.DRIVE_MODE to "Sürüş", VehicleControl.ENERGY_MODE to "Enerji", VehicleControl.ENERGY_RECOVERY to "Enerji bərpası")
            .forEach { (control, title) ->
                val names = labels[control]?.takeIf { it.isNotEmpty() } ?: control.options
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    PanelText(if (busy == control) "$title…" else title, 18.sp, c.dim, Modifier.width(150.dp))
                    Row(Modifier.weight(1f).fillMaxHeight().clip(innerShape).background(c.inner).padding(5.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        names.forEachIndexed { i, n ->
                            val on = current[control] == i
                            Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(12.dp)).background(if (on) c.accent else Color.Transparent)
                                .clickable(enabled = activity != null && !working && !on) {
                                    if (!VehicleQuickControlHelper.execute(activity!!, control, i)) VehicleQuickControlHelper.openAccessibilitySettings(context)
                                }, contentAlignment = Alignment.Center) {
                                PanelText(n, 19.sp, if (on) c.onAccent else c.text, weight = if (on) FontWeight.SemiBold else FontWeight.Normal)
                            }
                        }
                    }
                }
            }
    }
}

// ───────────── Musiqi ─────────────

private fun clock(ms: Long): String = "%d:%02d".format(ms / 60_000, ms / 1000 % 60)

@Composable
private fun MusicWidget(p: Placed) {
    val context = LocalContext.current
    val c = LocalPanel.current
    DisposableEffect(Unit) { MediaRepo.acquire(context); onDispose { MediaRepo.release() } }
    val np by MediaRepo.state.collectAsState()
    val tc = np.controller?.transportControls
    val big = p.h > 1
    val open: () -> Unit = {
        when {
            !np.permission -> if (!QuickActions.start(context, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))) QuickActions.toast(context, "Maşında bu icazənin ekranı yoxdur. İcazə kompüterdən ADB ilə verilir")
            np.active -> QuickActions.launchPackage(context, np.packageName)
            else -> android.content.ComponentName.unflattenFromString(LauncherPrefs.dockSlots.getOrElse(1) { "" })?.let { QuickActions.launchPackage(context, it.packageName) }
        }
    }
    val art: @Composable (Modifier) -> Unit = { m ->
        Box(m.aspectRatio(1f, true).clip(innerShape).background(c.accent.copy(alpha = 0.22f)).clickable(onClick = open), contentAlignment = Alignment.Center) {
            np.art?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                ?: Icon(Icons.Filled.MusicNote, null, tint = c.accent, modifier = Modifier.fillMaxSize(0.46f))
        }
    }
    val words: @Composable (Modifier) -> Unit = { m ->
        Column(m.clickable(onClick = open), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            PanelText(when { !np.permission -> "İcazə lazımdır"; np.active -> np.title.ifBlank { np.appLabel }; else -> "Musiqi çalınmır" },
                if (big) 28.sp else 22.sp, weight = FontWeight.SemiBold, lines = if (big) 2 else 1)
            PanelText(when { !np.permission -> "Vermək üçün toxunun"; np.active -> np.artist.ifBlank { np.appLabel }; else -> "Pleyeri açmaq üçün toxunun" }, if (big) 19.sp else 16.sp, c.dim)
        }
    }
    val keys: @Composable () -> Unit = {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (big) 18.dp else 10.dp)) {
            RoundButton(Icons.Filled.SkipPrevious, "Əvvəlki", if (big) 64.dp else 56.dp) { tc?.skipToPrevious() }
            RoundButton(if (np.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, "Oynat / pauza", if (big) 84.dp else 68.dp, filled = true) {
                if (tc == null) open() else if (np.playing) tc.pause() else tc.play()
            }
            RoundButton(Icons.Filled.SkipNext, "Növbəti", if (big) 64.dp else 56.dp) { tc?.skipToNext() }
        }
    }
    if (!big) Row(Modifier.fillMaxSize().padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        art(Modifier.fillMaxHeight()); words(Modifier.weight(1f)); keys()
    } else Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            if (p.w > 2) art(Modifier.fillMaxHeight())
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(18.dp)) { words(Modifier); keys() }
        }
        val total = np.controller?.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        val pos by produceState(0L, np.controller, np.title, np.playing) {
            while (true) {
                if (AppVisibility.visible) np.controller?.playbackState?.let { s ->
                    val run = if (np.playing) ((android.os.SystemClock.elapsedRealtime() - s.lastPositionUpdateTime) * s.playbackSpeed).toLong() else 0L
                    value = (s.position + run).coerceIn(0L, if (total > 0) total else Long.MAX_VALUE)
                }
                delay(1000)
            }
        }
        if (total > 0) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PanelText(clock(pos), 15.sp, c.dim)
            Box(Modifier.weight(1f).height(32.dp).pointerInput(tc, total) {
                detectTapGestures { tc?.seekTo((it.x / size.width * total).toLong()) }
            }, contentAlignment = Alignment.CenterStart) { LevelBar(pos / total.toFloat(), c.accent) }
            PanelText(clock(total), 15.sp, c.dim)
        }
    }
}

// ───────────── Mesajlar ─────────────

@Composable
private fun MessagesWidget(p: Placed) {
    val context = LocalContext.current
    val c = LocalPanel.current
    val all by MessagesRepo.messages.collectAsState()
    val allowed = remember { MediaRepo.hasPermission(context) }
    val hide = AppSettings.panelPrivacy
    val phone by PhoneLink.state.collectAsState()
    fun open(m: ChatMessage) {
        // telefondan gələn mesajın proqramı maşında yoxdur — yazışma launcher-də açılır
        if (m.key.startsWith(PhoneLink.PREFIX)) {
            PhoneApps.openRequest.value = PhoneApps.threads.value.firstOrNull { PhoneLink.PREFIX + it.key == m.key }
            return
        }
        if (runCatching { m.open!!.send() }.isFailure) QuickActions.launchPackage(context, m.pkg)
    }
    Column(Modifier.fillMaxSize().padding(start = 18.dp, end = 10.dp, top = 4.dp, bottom = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PanelText(if (all.isEmpty()) "Mesajlar" else "Mesajlar, ${all.size} yeni", 18.sp, weight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Box(Modifier.size(48.dp, 40.dp).clip(CircleShape).clickable { AppSettings.update { panelPrivacy = !panelPrivacy } }, contentAlignment = Alignment.Center) {
                Icon(if (hide) Icons.Filled.VisibilityOff else Icons.Filled.Visibility, if (hide) "Mesajları göstər" else "Mesajları gizlət",
                    tint = if (hide) c.accent else c.dim, modifier = Modifier.size(24.dp))
            }
        }
        if (all.isEmpty()) PanelText(when {
            phone.connected > 0 -> "Telefon qoşulub, yeni mesaj yoxdur"
            allowed || phone.code != null -> "Yeni mesaj yoxdur"
            else -> "Dişli çarx → «Telefonu qoş»"
        }, 17.sp, c.dim, lines = 2)
        else Column(Modifier.padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            all.take(if (p.h > 1) 3 else 1).forEach { m ->
                Row(Modifier.fillMaxWidth().clip(innerShape).background(c.inner).clickable { open(m) }.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(44.dp).clip(CircleShape).background(c.accent.copy(alpha = 0.25f)), contentAlignment = Alignment.Center) {
                        PanelText((if (hide) m.app else m.sender.ifBlank { m.app }).take(1).uppercase(AZ), 20.sp, c.accent, weight = FontWeight.Bold)
                    }
                    Column(Modifier.weight(1f)) {
                        PanelText(if (hide) m.app else m.sender.ifBlank { m.app }, 18.sp, weight = FontWeight.SemiBold)
                        PanelText(if (hide) "Yeni mesaj" else m.text, 16.sp, c.dim)
                    }
                }
            }
        }
    }
}

// ───────────── Saat, hava, proqramlar ─────────────

@Composable
private fun ClockWidget(p: Placed) {
    val c = LocalPanel.current
    val now by produceState(System.currentTimeMillis()) {
        while (true) { value = System.currentTimeMillis(); delay(60_000L - value % 60_000L) }
    }
    val d = Date(now)
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp), verticalArrangement = Arrangement.Center) {
        PanelText(SimpleDateFormat("HH:mm", AZ).format(d), if (p.h > 1) 104.sp else if (p.w > 1) 68.sp else 56.sp, weight = FontWeight.Light)
        if (p.w > 1) PanelText(SimpleDateFormat("EEEE, d MMMM", AZ).format(d).replaceFirstChar { it.titlecase(AZ) }, 19.sp, c.dim)
        else PanelText(SimpleDateFormat("d MMMM", AZ).format(d), 17.sp, c.dim)
    }
}

@Composable
private fun WeatherWidget(p: Placed) {
    val context = LocalContext.current
    val c = LocalPanel.current
    DisposableEffect(Unit) { WeatherRepo.acquire(context); onDispose { WeatherRepo.release() } }
    val w by WeatherRepo.state.collectAsState()
    val dayName = remember { SimpleDateFormat("EEE", AZ) }
    val parse = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US) }
    val days: @Composable (Modifier) -> Unit = { m ->
        Row(m, horizontalArrangement = Arrangement.SpaceBetween) {
            w.days.drop(1).take(3).forEach { d ->
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    PanelText(runCatching { dayName.format(parse.parse(d.date)!!) }.getOrDefault("").replaceFirstChar { it.titlecase(AZ) }, 15.sp, c.dim)
                    PanelText(WeatherRepo.describe(d.code).first, 21.sp)
                    PanelText("${d.max.roundToInt()}° / ${d.min.roundToInt()}°", 15.sp)
                }
            }
        }
    }
    val current: @Composable (Modifier) -> Unit = { m ->
        Column(m, verticalArrangement = Arrangement.Center) {
            PanelText(if (w.ok) "${w.temp.roundToInt()}°" else "—", if (p.h > 1) 72.sp else 48.sp, weight = FontWeight.Light)
            PanelText(if (w.ok) WeatherRepo.describe(w.code).second else "İnternet yoxdur", 16.sp)
            PanelText(AppSettings.city.name, 16.sp, c.dim)
        }
    }
    when {
        p.w == 1 -> current(Modifier.fillMaxSize().padding(horizontal = 18.dp))
        p.h == 1 -> Row(Modifier.fillMaxSize().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) { current(Modifier.weight(0.8f)); days(Modifier.weight(1.4f)) }
        else -> Column(Modifier.fillMaxSize().padding(18.dp)) { current(Modifier.weight(1f)); days(Modifier.fillMaxWidth()) }
    }
}

@Composable
private fun AppsWidget(p: Placed, apps: List<AppEntry>?) {
    val context = LocalContext.current
    val c = LocalPanel.current
    LaunchedEffect(Unit) { RecentApps.load(context) }
    val cols = p.w + 1
    val shown = remember(apps, RecentApps.keys.toList(), p) {
        val by = apps.orEmpty().associateBy { it.key }
        (RecentApps.keys.mapNotNull { by[it] } + apps.orEmpty()).distinctBy { it.key }.filterNot { LauncherPrefs.isHidden(it.key) }.take(cols * p.h)
    }
    Column(Modifier.fillMaxSize().padding(12.dp)) {
        shown.chunked(cols).forEach { row ->
            Row(Modifier.weight(1f)) {
                row.forEach { a ->
                    Column(Modifier.weight(1f).fillMaxHeight().clip(innerShape).clickable { AppRepository.launch(context, a) }.padding(4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Image(a.icon, null, Modifier.size(64.dp).clip(RoundedCornerShape(16.dp)))
                        Spacer(Modifier.height(8.dp))
                        PanelText(LauncherPrefs.displayLabel(a.key, a.label), 15.sp, c.text)
                    }
                }
                repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun AssistantWidget() {
    val context = LocalContext.current
    val c = LocalPanel.current
    BoxWithConstraints { val dot = (maxHeight * 0.5f).coerceIn(48.dp, 72.dp)
    Column(Modifier.fillMaxSize().clickable { QuickActions.openGemini(context) }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(dot).clip(CircleShape).background(c.accent), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Mic, null, tint = c.onAccent, modifier = Modifier.size(dot * 0.52f))
        }
        Spacer(Modifier.height(10.dp))
        PanelText("Assistent", 18.sp, weight = FontWeight.Medium)
    } }
}
