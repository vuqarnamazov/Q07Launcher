package az.q07.launcher.ui.panel

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import az.q07.launcher.data.AppEntry
import az.q07.launcher.data.AppRepository
import az.q07.launcher.data.AppSettings
import az.q07.launcher.data.LauncherPrefs
import az.q07.launcher.data.PhoneApp
import az.q07.launcher.data.PhoneApps
import az.q07.launcher.data.QuickActions
import az.q07.launcher.data.WazeEmbed
import az.q07.launcher.data.rememberHomeController
import az.q07.launcher.ui.AppPickerDialog
import az.q07.launcher.ui.AppsPanel
import az.q07.launcher.ui.MacroActivity
import az.q07.launcher.ui.ModulesPanel
import az.q07.launcher.ui.ScaledAlertDialog
import az.q07.launcher.ui.SettingsScreen
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

internal enum class PanelPage { HOME, APPS, MODULES, PHONE }

private val screenNames = listOf("Yol", "Sürüş", "Media")

/** «Panel» əsas ekranı: 3 sürüşən vidjet ekranı və alt zolaq */
@Composable
fun PanelHome(apps: List<AppEntry>?, startScreen: Int = 0, startEditing: Boolean = false) {
    val context = LocalContext.current
    remember { PanelStore.init(context); true }
    val dark = rememberPanelDark()
    val colors = panelColors(dark)
    val scope = rememberCoroutineScope()
    val pager = rememberPagerState(startScreen) { PanelGrid.SCREENS }
    var page by remember { mutableStateOf(PanelPage.HOME) }
    var editing by remember { mutableStateOf(startEditing) }
    var selected by remember { mutableStateOf<Placed?>(if (startEditing) PanelStore.screens[startScreen].firstOrNull() else null) }
    var menu by remember { mutableStateOf(false) }
    var settings by remember { mutableStateOf(false) }
    var catalog by remember { mutableStateOf(false) }
    var phone by remember { mutableStateOf(false) }
    var pickSlot by remember { mutableStateOf<Int?>(null) }
    var phonePkg by remember { mutableStateOf("") }
    var phoneThread by remember { mutableStateOf<String?>(null) }
    val phoneApps by PhoneApps.apps.collectAsState()
    val request = PhoneApps.openRequest.value
    LaunchedEffect(request) {
        if (request != null) { phonePkg = request.pkg; phoneThread = request.key; editing = false; page = PanelPage.PHONE; PhoneApps.openRequest.value = null }
    }

    CompositionLocalProvider(LocalPanel provides colors) {
        // Redaktə yalnız dayanacaqda: yola düşəndə özü bağlanır
        val moving = (rememberCar().speed ?: 0) > 5
        val startEdit: () -> Unit = {
            if (moving) QuickActions.toast(context, "Ekranı dayanacaqda redaktə edin")
            else { page = PanelPage.HOME; selected = null; editing = true }
        }
        LaunchedEffect(moving) { if (moving) { editing = false; catalog = false } }
        LaunchedEffect(pager.currentPage) { if (!startEditing) selected = null }
        // Waze xəritə vidjetinin yerində: menyu, dialoq və başqa səhifə açılanda launcher önə keçir
        val activity = context as? android.app.Activity
        val covered = menu || settings || catalog || phone || pickSlot != null || editing || page != PanelPage.HOME ||
            pager.isScrollInProgress || PanelStore.screens[pager.currentPage].none { it.type == PanelWidget.MAP && it.w >= 3 }
        var resumes by remember { mutableIntStateOf(0) }
        val owner = activity as? androidx.lifecycle.LifecycleOwner
        androidx.compose.runtime.DisposableEffect(owner) {
            val o = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) resumes++ }
            owner?.lifecycle?.addObserver(o)
            onDispose { owner?.lifecycle?.removeObserver(o) }
        }
        LaunchedEffect(WazeEmbed.wanted, covered, resumes) {
            if (activity != null && WazeEmbed.wanted) { kotlinx.coroutines.delay(250); WazeEmbed.sync(activity, covered) }
        }
        BackHandler(enabled = editing || page != PanelPage.HOME) { if (editing) editing = false else page = PanelPage.HOME }

        Column(
            Modifier.fillMaxSize().panelScene(dark).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (page) {
                    PanelPage.HOME -> HorizontalPager(pager, Modifier.fillMaxSize(), pageSpacing = 14.dp, userScrollEnabled = !editing) { i ->
                        WidgetGrid(i, apps, editing, selected, onSelect = { selected = it }, onLongPress = startEdit)
                    }
                    PanelPage.APPS -> AppsPanel(apps, columns = AppSettings.gridColumns + 2, Modifier.fillMaxSize())
                    PanelPage.MODULES -> ModulesPanel(Modifier.fillMaxSize())
                    PanelPage.PHONE -> PhoneChats(phonePkg, phoneThread, onThread = { phoneThread = it }, onClose = { page = PanelPage.HOME })
                }
            }
            if (editing) EditBar(pager.currentPage, selected, onSelect = { selected = it }, onAdd = { catalog = true },
                onDone = { editing = false; selected = null })
            else Dock(
                apps, page, pager.currentPage,
                onHome = { page = PanelPage.HOME; scope.launch { pager.animateScrollToPage(0) } },
                onApps = { page = if (page == PanelPage.APPS) PanelPage.HOME else PanelPage.APPS },
                onScreens = {
                    if (page != PanelPage.HOME) page = PanelPage.HOME
                    else scope.launch { pager.animateScrollToPage((pager.currentPage + 1) % PanelGrid.SCREENS) }
                },
                onMenu = { menu = true }, onPick = { pickSlot = it },
                phoneApps = phoneApps, phonePkg = phonePkg,
                onWaze = {
                    val i = PanelStore.screens.indexOfFirst { s -> s.any { it.type == PanelWidget.MAP && it.w >= 3 } }
                    if (i >= 0) { page = PanelPage.HOME; scope.launch { pager.scrollToPage(i); WazeEmbed.want() } }
                    i >= 0
                },
                onPhoneApp = { p ->
                    if (page == PanelPage.PHONE && phonePkg == p) page = PanelPage.HOME
                    else { phonePkg = p; phoneThread = null; page = PanelPage.PHONE }
                }
            )
        }
    }

    if (menu) PanelMenu(
        onClose = { menu = false }, onEdit = {
            menu = false
            page = PanelPage.HOME; selected = null; editing = true
        },
        onModules = { menu = false; page = PanelPage.MODULES }, onSettings = { menu = false; settings = true },
        onPhone = { menu = false; phone = true }
    )
    if (phone) PhoneLinkDialog(onClose = { phone = false })
    if (settings) SettingsScreen(onClose = { settings = false })
    if (catalog) {
        val i = pager.currentPage
        ScaledAlertDialog(
            onDismissRequest = { catalog = false },
            title = { Text("Vidjet əlavə et") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    PanelWidget.entries.forEach { t ->
                        val next = PanelGrid.add(PanelStore.screens[i], t)
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(enabled = next != null) {
                            PanelStore.set(i, next!!); selected = next.last(); catalog = false
                        }.padding(horizontal = 12.dp, vertical = 10.dp)) {
                            Text(t.title, fontSize = 19.sp)
                            Text(if (next == null) "Bu ekranda boş yer yoxdur" else t.hint, fontSize = 15.sp, color = az.q07.launcher.ui.theme.CarColors.TextSecondary)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { catalog = false }) { Text("Bağla") } }
        )
    }
    pickSlot?.let { s ->
        AppPickerDialog("${LauncherPrefs.slotNames[s]} üçün proqram seçin", apps.orEmpty().filterNot { LauncherPrefs.isHidden(it.key) },
            onPick = { LauncherPrefs.setDockSlot(s, it.component); pickSlot = null },
            onClear = { LauncherPrefs.setDockSlot(s, null); pickSlot = null }, onDismiss = { pickSlot = null },
            phoneApps = phoneApps, onPickPhone = { LauncherPrefs.setDockPhone(s, it.pkg); pickSlot = null })
    }
}

@Composable
private fun WidgetGrid(
    screen: Int, apps: List<AppEntry>?, editing: Boolean, selected: Placed?,
    onSelect: (Placed?) -> Unit, onLongPress: () -> Unit
) {
    val c = LocalPanel.current
    val context = LocalContext.current
    val density = LocalDensity.current
    val list = PanelStore.screens[screen]
    BoxWithConstraints(Modifier.fillMaxSize().pointerInput(editing) { if (!editing) detectTapGestures(onLongPress = { onLongPress() }) }) {
        val gap = 12.dp
        val cw = (maxWidth - gap * (PanelGrid.COLS - 1)) / PanelGrid.COLS
        val ch = (maxHeight - gap * (PanelGrid.ROWS - 1)) / PanelGrid.ROWS
        if (editing) for (y in 0 until PanelGrid.ROWS) for (x in 0 until PanelGrid.COLS)
            Box(Modifier.offset((cw + gap) * x, (ch + gap) * y).size(cw, ch).border(1.dp, c.line, RoundedCornerShape(22.dp)))
        list.forEach { p ->
            androidx.compose.runtime.key(p) {
                var drag by remember { mutableStateOf(Offset.Zero) }
                val isSel = editing && p == selected
                Box(
                    Modifier
                        .offset((cw + gap) * p.x, (ch + gap) * p.y)
                        .offset { IntOffset(drag.x.roundToInt(), drag.y.roundToInt()) }
                        .zIndex(if (isSel) 1f else 0f)
                        .size(cw * p.w + gap * (p.w - 1), ch * p.h + gap * (p.h - 1))
                        .glass(c)
                        .then(if (isSel) Modifier.border(4.dp, c.accent, RoundedCornerShape(22.dp)) else Modifier)
                ) {
                    WidgetBody(p, apps)
                    // redaktədə vidjetin öz düymələri işləmir: toxunuş seçir, sürüşdürmə köçürür
                    if (editing) Box(Modifier.fillMaxSize().background(if (isSel) Color.Transparent else c.glass.copy(alpha = 0.35f))
                        .pointerInput(p) { detectTapGestures { onSelect(p) } }
                        .pointerInput(p, cw, ch) {
                            val sx = with(density) { (cw + gap).toPx() }
                            val sy = with(density) { (ch + gap).toPx() }
                            detectDragGestures(
                                onDragStart = { onSelect(p) },
                                onDragCancel = { drag = Offset.Zero },
                                onDragEnd = {
                                    val x = (p.x + (drag.x / sx).roundToInt()).coerceIn(0, PanelGrid.COLS - p.w)
                                    val y = (p.y + (drag.y / sy).roundToInt()).coerceIn(0, PanelGrid.ROWS - p.h)
                                    drag = Offset.Zero
                                    val next = PanelGrid.move(list, p, x, y)
                                    if (next == null) QuickActions.toast(context, "Orada yer yoxdur")
                                    else { PanelStore.set(screen, next); onSelect(p.copy(x = x, y = y)) }
                                }
                            ) { ch2, d -> ch2.consume(); drag += d }
                        })
                }
            }
        }
        if (list.isEmpty() && !editing) PanelText("Boş ekran — vidjet əlavə etmək üçün uzun basın", 20.sp, modifier = Modifier.align(Alignment.Center))
    }
}

// ───────────── Alt zolaq ─────────────

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RowScope.DockItem(label: String, active: Boolean = false, onLong: (() -> Unit)? = null, onClick: () -> Unit, icon: @Composable () -> Unit) {
    val c = LocalPanel.current
    Column(
        Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(16.dp)).background(if (active) c.inner else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLong),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
    ) {
        icon()
        Spacer(Modifier.height(4.dp))
        PanelText(label, 15.sp, if (active) c.text else c.dim, weight = if (active) FontWeight.SemiBold else FontWeight.Normal)
    }
}

@Composable
private fun Dock(
    apps: List<AppEntry>?, page: PanelPage, screen: Int,
    onHome: () -> Unit, onApps: () -> Unit, onScreens: () -> Unit, onMenu: () -> Unit, onPick: (Int) -> Unit,
    phoneApps: List<PhoneApp>, phonePkg: String, onPhoneApp: (String) -> Unit, onWaze: () -> Boolean
) {
    val c = LocalPanel.current
    val threads by PhoneApps.threads.collectAsState()
    val context = LocalContext.current
    val byKey = remember(apps) { apps.orEmpty().associateBy { it.key } }
    Row(Modifier.fillMaxWidth().height(96.dp).glass(c).padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        DockItem("Əsas", page == PanelPage.HOME, onClick = onHome) { Icon(Icons.Filled.Home, null, tint = if (page == PanelPage.HOME) c.accent else c.text, modifier = Modifier.size(38.dp)) }
        repeat(AppSettings.dockSlotCount.coerceIn(3, LauncherPrefs.DOCK_SLOTS)) { i ->
            val slot = LauncherPrefs.dockSlots.getOrElse(i) { "" }
            val pkg = PhoneApps.pkgOf(slot)
            if (pkg != null) {
                val a = phoneApps.firstOrNull { it.pkg == pkg }
                val unread = threads.filter { it.pkg == pkg }.sumOf { it.unread }
                DockItem(a?.label ?: LauncherPrefs.slotNames[i], page == PanelPage.PHONE && phonePkg == pkg, onLong = { onPick(i) }, onClick = { onPhoneApp(pkg) }) {
                    Box {
                        if (a?.icon != null) Image(a.icon, null, Modifier.size(42.dp).clip(RoundedCornerShape(11.dp)))
                        else Icon(Icons.Filled.PhoneAndroid, null, tint = c.dim, modifier = Modifier.size(38.dp))
                        if (unread > 0) Box(Modifier.align(Alignment.TopEnd).offset(12.dp, (-6).dp).size(26.dp).clip(CircleShape).background(Color(0xFFD32F2F)), contentAlignment = Alignment.Center) {
                            PanelText(if (unread > 9) "9+" else "$unread", 14.sp, Color.White, weight = FontWeight.Bold)
                        }
                    }
                }
                return@repeat
            }
            val app = byKey[slot]
            DockItem(app?.let { LauncherPrefs.displayLabel(it.key, it.label) } ?: LauncherPrefs.slotNames[i],
                onLong = { onPick(i) }, onClick = {
                    if (app == null) onPick(i)
                    else if (app.packageName != WazeEmbed.WAZE || !onWaze()) AppRepository.launch(context, app)
                }) {
                if (app != null) Image(app.icon, null, Modifier.size(42.dp).clip(RoundedCornerShape(11.dp)))
                else Icon(Icons.Filled.Add, null, tint = c.dim, modifier = Modifier.size(38.dp))
            }
        }
        DockItem("Proqramlar", page == PanelPage.APPS, onClick = onApps) { Icon(Icons.Filled.Apps, null, tint = if (page == PanelPage.APPS) c.accent else c.text, modifier = Modifier.size(38.dp)) }
        Column(Modifier.width(124.dp).fillMaxHeight().clip(RoundedCornerShape(16.dp)).background(c.inner).clickable(onClick = onScreens),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            PanelText(screenNames[screen], 19.sp, weight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(PanelGrid.SCREENS) { i ->
                    Box(Modifier.size(if (i == screen) 24.dp else 8.dp, 8.dp).clip(CircleShape).background(if (i == screen) c.accent else c.dim.copy(alpha = 0.5f)))
                }
            }
        }
        RoundButton(Icons.Filled.Settings, "Menyu", 68.dp, onClick = onMenu)
    }
}

@Composable
private fun EditBar(screen: Int, sel: Placed?, onSelect: (Placed?) -> Unit, onAdd: () -> Unit, onDone: () -> Unit) {
    val c = LocalPanel.current
    val context = LocalContext.current
    val list = PanelStore.screens[screen]
    @Composable fun button(text: String, filled: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) = Box(
        Modifier.fillMaxHeight().clip(RoundedCornerShape(16.dp)).background(if (filled) c.accent else c.inner)
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 22.dp), contentAlignment = Alignment.Center
    ) { PanelText(text, 19.sp, if (filled) c.onAccent else if (enabled) c.text else c.dim.copy(alpha = 0.55f), weight = FontWeight.Medium) }
    Row(Modifier.fillMaxWidth().height(96.dp).glass(c).padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            PanelText(sel?.type?.title ?: "Vidjet seçin", 21.sp, weight = FontWeight.SemiBold)
            PanelText(if (sel != null) "Köçürmək üçün barmaqla sürüşdürün" else "Toxunun və ya barmaqla sürüşdürün", 15.sp, c.dim)
        }
        button("Ölçü", enabled = sel != null) {
            val next = PanelGrid.resize(list, sel!!)
            if (next == null) QuickActions.toast(context, "Başqa ölçü üçün yer yoxdur")
            else { PanelStore.set(screen, next); onSelect(next[list.indexOf(sel)]) }
        }
        button("Sil", enabled = sel != null) { PanelStore.set(screen, list - sel!!); onSelect(null) }
        button("Əlavə et", onClick = onAdd)
        button("Standart") { PanelStore.set(screen, PanelGrid.defaults[screen]); onSelect(null) }
        button("Hazırdır", filled = true, onClick = onDone)
    }
}

/** Dişli çarx menyusu */
@Composable
private fun PanelMenu(onClose: () -> Unit, onEdit: () -> Unit, onModules: () -> Unit, onSettings: () -> Unit, onPhone: () -> Unit) {
    val context = LocalContext.current
    val speed = rememberCar().speed ?: 0
    val home = rememberHomeController()
    @Composable fun item(text: String, onClick: () -> Unit) = TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) { Text(text, fontSize = 20.sp, color = az.q07.launcher.ui.theme.CarColors.TextPrimary, modifier = Modifier.fillMaxWidth()) }
    ScaledAlertDialog(
        onDismissRequest = onClose,
        title = { Text("Menyu") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (speed <= 5) item("Vidjetləri redaktə et", onEdit)
                item("Telefonu qoş (mesajlar)", onPhone)
                item("Modullar", onModules)
                item("Sürətli makrolar") { onClose(); context.startActivity(Intent(context, MacroActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                val modes = listOf("auto" to "avto", "dark" to "tünd", "light" to "açıq")
                val m = modes.indexOfFirst { it.first == AppSettings.panelMode }.coerceAtLeast(0)
                item("Rəng: ${modes[m].second}") { AppSettings.update { panelMode = modes[(m + 1) % 3].first } }
                item("Zavod ekranını aç") {
                    onClose()
                    QuickActions.findOtherHomes(context).firstOrNull()?.let { QuickActions.launchHome(context, it) } ?: QuickActions.openHomeSettings(context)
                }
                item(if (home.isDefault) "Defoltu zavoda qaytar" else "Q07-ni defolt et") { onClose(); home.toggle() }
                item("Əvvəlki görünüşə qayıt (Kokpit)") { onClose(); AppSettings.update { homeStyle = "cockpit" } }
                item("Bütün ayarlar", onSettings)
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Bağla") } }
    )
}

/** Telefondakı «Q07 Telefon» köməkçisi üçün kod və vəziyyət */
@Composable
internal fun PhoneLinkDialog(onClose: () -> Unit) {
    val s by az.q07.launcher.data.PhoneLink.state.collectAsState()
    LaunchedEffect(Unit) { if (az.q07.launcher.data.PhoneLink.state.value.code == null) az.q07.launcher.data.PhoneLink.newCode() }
    val dim = az.q07.launcher.ui.theme.CarColors.TextSecondary
    ScaledAlertDialog(
        onDismissRequest = onClose,
        title = { Text("Telefonu qoş") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Bu kodu telefondakı «Q07 Telefon» proqramına yazın:", fontSize = 19.sp)
                Text(s.code ?: "…", fontSize = 40.sp, fontWeight = FontWeight.Bold, color = az.q07.launcher.ui.theme.CarColors.Accent)
                Text("Telefon: " + when {
                    s.connected > 0 -> "qoşulub"
                    s.wrongCode -> "kod səhv yazılıb"
                    s.lastAt > 0 -> "əvvəl qoşulub, indi gözlənilir"
                    else -> "hələ qoşulmayıb"
                }, fontSize = 19.sp)
                Text("Maşının Bluetooth-u: ${s.bluetooth}", fontSize = 17.sp, color = dim)
                Text("Kodu başqasına göstərməyin. Yeni kod yaradanda əvvəlki telefon ayrılır.", fontSize = 15.sp, color = dim)
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Bağla") } },
        dismissButton = {
            Row {
                TextButton(onClick = { az.q07.launcher.data.PhoneLink.forget(); onClose() }) { Text("Telefonu ayır") }
                TextButton(onClick = { az.q07.launcher.data.PhoneLink.newCode() }) { Text("Yeni kod") }
            }
        }
    )
}
