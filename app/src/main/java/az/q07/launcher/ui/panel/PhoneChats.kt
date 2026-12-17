package az.q07.launcher.ui.panel

import android.speech.tts.TextToSpeech
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import az.q07.launcher.data.ChatLine
import az.q07.launcher.data.ChatThread
import az.q07.launcher.data.LineState
import az.q07.launcher.data.PhoneApps
import az.q07.launcher.data.PhoneLink
import az.q07.launcher.ui.ScaledAlertDialog
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val quick = listOf("Yoldayam", "Sonra zəng edərəm", "10 dəqiqəyə çatıram", "Oldu", "Bəli", "Xeyr")
private val shape = RoundedCornerShape(16.dp)

/** Maşının səs mühərriki varsa oxuyan, yoxdursa null */
@Composable
private fun rememberSpeaker(): ((String) -> Unit)? {
    val context = LocalContext.current
    var ready by remember { mutableStateOf<TextToSpeech?>(null) }
    DisposableEffect(Unit) {
        var t: TextToSpeech? = null
        t = runCatching {
            TextToSpeech(context.applicationContext) { status ->
                val e = t
                if (status == TextToSpeech.SUCCESS && e != null) {
                    // Azərbaycan səsi çox vaxt olmur — ən yaxını türkcədir
                    val l = listOf("az-AZ", "tr-TR").map(Locale::forLanguageTag).firstOrNull { runCatching { e.isLanguageAvailable(it) }.getOrDefault(-2) >= 0 }
                    if (l != null) { e.language = l; ready = e }
                }
            }
        }.getOrNull()
        onDispose { runCatching { t?.stop(); t?.shutdown() } }
    }
    return ready?.let { e -> { s: String -> e.speak(s, TextToSpeech.QUEUE_FLUSH, null, "q07-mesaj") } }
}

/** Telefona aid hər şey bu səhifədədir: əlaqə, gələn mesajlar və cavab */
@Composable
internal fun PhonePage(selected: String?, onThread: (String) -> Unit, onConnect: () -> Unit, onClose: () -> Unit) {
    val c = LocalPanel.current
    val list by PhoneApps.threads.collectAsState()
    val apps by PhoneApps.apps.collectAsState()
    val link by PhoneLink.state.collectAsState()
    val open = list.firstOrNull { it.key == selected }
    // açıq yazışmaya gələn mesaj oxunmuş sayılır
    LaunchedEffect(open?.key, open?.unread) { if (open != null) PhoneApps.read(open.key) }

    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(0.36f).fillMaxHeight().glass(c).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    PanelText("Telefon", 22.sp, weight = FontWeight.SemiBold)
                    PanelText(if (link.connected > 0) "Telefon qoşulub" else "Telefon qoşulu deyil", 15.sp, if (link.connected > 0) c.good else c.warn)
                }
                RoundButton(Icons.Filled.PhoneAndroid, "Telefonu qoş", 56.dp, onClick = onConnect)
                RoundButton(Icons.Filled.Close, "Bağla", 56.dp, onClick = onClose)
            }
            if (list.isEmpty()) PanelText("Yeni mesaj gələndə burada görünəcək. Köhnə yazışmalar telefonda qalır.", 18.sp, c.dim, lines = 4)
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(list, key = { it.key }) { t ->
                    Row(Modifier.fillMaxWidth().clip(shape).background(if (t.key == selected) c.accent.copy(alpha = 0.28f) else c.inner)
                        .clickable { onThread(t.key) }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        apps.firstOrNull { it.pkg == t.pkg }?.icon?.let { Image(it, null, Modifier.padding(end = 12.dp).size(40.dp).clip(RoundedCornerShape(10.dp))) }
                        Column(Modifier.weight(1f)) {
                            PanelText(t.title, 20.sp, weight = FontWeight.SemiBold)
                            PanelText(t.lines.lastOrNull()?.text.orEmpty(), 16.sp, c.dim)
                        }
                        if (t.unread > 0) Box(Modifier.size(30.dp).clip(CircleShape).background(c.accent), contentAlignment = Alignment.Center) {
                            PanelText("${t.unread}", 15.sp, c.onAccent, weight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
        Box(Modifier.weight(0.64f).fillMaxHeight().glass(c).padding(14.dp)) {
            if (open == null) PanelText(if (list.isEmpty()) "Mesaj yoxdur" else "Oxumaq üçün soldan adam seçin", 20.sp, c.dim, Modifier.align(Alignment.Center))
            else Conversation(open)
        }
    }
}

@Composable
private fun Conversation(t: ChatThread) {
    val c = LocalPanel.current
    val car = rememberCar()
    // Klaviatura yalnız dayanacaqda
    val parked = if (car.gear != null) car.gear == "P" else (car.speed ?: 0) == 0
    var writing by remember(t.key) { mutableStateOf(false) }
    val speak = rememberSpeaker()
    val state = rememberLazyListState()
    LaunchedEffect(t.key, t.lines.size) { if (t.lines.isNotEmpty()) state.scrollToItem(t.lines.size - 1) }
    LaunchedEffect(parked) { if (!parked) writing = false }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PanelText(t.title, 24.sp, modifier = Modifier.weight(1f), weight = FontWeight.SemiBold)
            if (speak != null) RoundButton(Icons.AutoMirrored.Filled.VolumeUp, "Səslə oxu", 56.dp) {
                t.lines.lastOrNull { it.state == LineState.RECEIVED }?.let { speak("${t.title}. ${it.text}") }
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state, verticalArrangement = Arrangement.spacedBy(8.dp)) { items(t.lines) { Bubble(it) } }
        if (!t.canReply) PanelText("Bu bildirişə maşından cavab vermək olmur.", 17.sp, c.dim)
        else Row(Modifier.fillMaxWidth().height(64.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                quick.forEach { q ->
                    Box(Modifier.height(64.dp).clip(shape).background(c.inner).clickable { PhoneApps.reply(t.key, q) }.padding(horizontal = 20.dp), contentAlignment = Alignment.Center) {
                        PanelText(q, 19.sp, weight = FontWeight.Medium)
                    }
                }
            }
            if (parked) RoundButton(Icons.Filled.Edit, "Cavab yaz", 64.dp, filled = true) { writing = true }
        }
    }

    if (writing) {
        var text by remember { mutableStateOf("") }
        ScaledAlertDialog(
            onDismissRequest = { writing = false },
            title = { Text("${t.title}: cavab") },
            text = {
                OutlinedTextField(text, { text = it.take(az.q07.link.LinkProtocol.MAX_REPLY) }, Modifier.fillMaxWidth(),
                    textStyle = TextStyle(fontSize = 21.sp), placeholder = { Text("Mesaj yazın", fontSize = 19.sp) }, maxLines = 4)
            },
            confirmButton = { TextButton(enabled = text.isNotBlank(), onClick = { PhoneApps.reply(t.key, text); writing = false }) { Text("Göndər", fontSize = 19.sp) } },
            dismissButton = { TextButton(onClick = { writing = false }) { Text("Ləğv et", fontSize = 19.sp) } }
        )
    }
}

@Composable
private fun Bubble(l: ChatLine) {
    val c = LocalPanel.current
    val mine = l.state != LineState.RECEIVED
    val time = remember(l.time) { SimpleDateFormat("HH:mm", Locale.ROOT).format(Date(l.time)) }
    Box(Modifier.fillMaxWidth(), contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
        Column(Modifier.widthIn(max = 620.dp).clip(shape).background(if (mine) c.accent.copy(alpha = 0.28f) else c.inner).padding(horizontal = 16.dp, vertical = 10.dp)) {
            PanelText(l.text, 21.sp, lines = 12)
            PanelText(when (l.state) {
                LineState.RECEIVED -> time
                LineState.SENDING -> "$time, göndərilir…"
                LineState.SENT -> "$time, telefon göndərdi"
                LineState.FAILED -> l.error
            }, 15.sp, if (l.state == LineState.FAILED) c.warn else c.dim, lines = 2)
        }
    }
}
