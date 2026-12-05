package com.tradepulseai.app

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.People
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import android.content.Intent
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

private val Navy = Color(0xFF101827)
private val Panel = Color(0xFF1B2638)
private val Accent = Color(0xFF38BDF8)
private val Green = Color(0xFF22C55E)
private val Red = Color(0xFFEF4444)
private val Amber = Color(0xFFF59E0B)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        createSignalChannel(this)
        setContent { TradePulseApp() }
    }
}

data class Creator(val id: String, val name: String, val priority: String, val channelUrl: String, val channelId: String = "")
data class ActiveLive(val creator: String, val title: String, val videoId: String, val videoUrl: String)
data class TradeSignal(
    val id: String, val creator: String, val direction: String,
    val entry: String, val stopLoss: String, val target: String,
    val priority: String, val confidence: String, val excerpt: String, val time: String
)

private object LocalStore {
    private const val PREFS = "tradepulse_local"
    fun loadCreators(context: Context): List<Creator> {
        val raw = context.getSharedPreferences(PREFS, 0).getString("creators", null)
        if (raw == null) return emptyList()
        return try {
            val a = JSONArray(raw)
            (0 until a.length()).map { i -> a.getJSONObject(i).let { Creator(it.getString("id"), it.getString("name"), it.getString("priority"), it.optString("channelUrl", ""), it.optString("channelId", "")) } }
        } catch (_: Exception) { emptyList() }
    }
    fun saveCreators(context: Context, list: List<Creator>) {
        val a = JSONArray(); list.forEach { a.put(JSONObject().put("id", it.id).put("name", it.name).put("priority", it.priority).put("channelUrl", it.channelUrl).put("channelId", it.channelId)) }
        context.getSharedPreferences(PREFS, 0).edit().putString("creators", a.toString()).apply()
    }
    fun loadSignals(context: Context): List<TradeSignal> {
        val raw = context.getSharedPreferences(PREFS, 0).getString("signals", "[]") ?: "[]"
        return try {
            val a = JSONArray(raw)
            (0 until a.length()).map { i -> a.getJSONObject(i).let { o ->
                TradeSignal(o.getString("id"), o.getString("creator"), o.getString("direction"), o.getString("entry"), o.getString("sl"), o.getString("target"), o.getString("priority"), o.getString("confidence"), o.getString("excerpt"), o.getString("time"))
            } }.reversed()
        } catch (_: Exception) { emptyList() }
    }
    fun saveSignals(context: Context, list: List<TradeSignal>) {
        val a = JSONArray(); list.take(200).forEach { s -> a.put(JSONObject().put("id", s.id).put("creator", s.creator).put("direction", s.direction).put("entry", s.entry).put("sl", s.stopLoss).put("target", s.target).put("priority", s.priority).put("confidence", s.confidence).put("excerpt", s.excerpt).put("time", s.time)) }
        context.getSharedPreferences(PREFS, 0).edit().putString("signals", a.toString()).apply()
    }
    fun apiKey(context: Context) = context.getSharedPreferences(PREFS, 0).getString("youtube_api_key", "").orEmpty()
    fun saveApiKey(context: Context, key: String) { context.getSharedPreferences(PREFS, 0).edit().putString("youtube_api_key", key.trim()).apply() }
    fun loadLives(context: Context): List<ActiveLive> {
        val raw = context.getSharedPreferences(PREFS, 0).getString("active_lives", "[]") ?: "[]"
        return try { val a = JSONArray(raw); (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { ActiveLive(it.optString("creator"), it.optString("title"), it.optString("videoId"), it.optString("videoUrl")) } } } catch (_: Exception) { emptyList() }
    }
}

private fun createSignalChannel(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val channel = NotificationChannel("signals", "Trade signals", NotificationManager.IMPORTANCE_DEFAULT).apply { description = "New transcript signals detected by TradePulse AI" }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }
}

private fun sendSignalNotification(context: Context, signal: TradeSignal) {
    if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
    val notification = NotificationCompat.Builder(context, "signals")
        .setSmallIcon(android.R.drawable.ic_dialog_info)
        .setContentTitle("TradePulse AI · ${signal.direction}")
        .setContentText("${signal.creator} | Entry ${signal.entry} | SL ${signal.stopLoss} | Target ${signal.target}")
        .setStyle(NotificationCompat.BigTextStyle().bigText("${signal.creator}\n${signal.direction}\nEntry: ${signal.entry}\nStop Loss: ${signal.stopLoss}\nTarget: ${signal.target}"))
        .setAutoCancel(true).build()
    (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(signal.id.hashCode(), notification)
}

private fun extractNumber(text: String, patterns: List<String>): String {
    for (p in patterns) {
        val m = Regex(p, RegexOption.IGNORE_CASE).find(text)
        if (m != null) return m.groupValues.lastOrNull()?.trim()?.trim(',', '.', ';') ?: "—"
    }
    return "—"
}

private fun analyzeTranscript(text: String, creator: Creator): TradeSignal {
    val lower = text.lowercase(Locale.ROOT)
    val buyWords = listOf("buy", "long", "bullish", "खरेदी", "बाय", "खरेदी करा")
    val sellWords = listOf("sell", "short", "bearish", "विक्री", "सेल", "विक्री करा")
    val waitWords = listOf("wait", "hold", "no trade", "stay out", "थांबा", "वाट पाहा", "ट्रेड घेऊ नका")
    val buy = buyWords.any { lower.contains(it) }
    val sell = sellWords.any { lower.contains(it) }
    val wait = waitWords.any { lower.contains(it) }
    val negativeBuy = listOf("don't buy", "do not buy", "dont buy", "buy करू नका", "बाय करू नका", "खरेदी करू नका").any { lower.contains(it) }
    val negativeSell = listOf("don't sell", "do not sell", "dont sell", "sell करू नका", "सेल करू नका", "विक्री करू नका").any { lower.contains(it) }
    val direction = when {
        wait || (buy && sell) || (negativeBuy && buy) || (negativeSell && sell) -> "WAIT"
        buy && !negativeBuy -> "BUY"
        sell && !negativeSell -> "SELL"
        else -> "WAIT"
    }
    val entry = extractNumber(text, listOf("(?:entry(?: price)?|buy(?: now)?|sell(?: now)?|खरेदी(?: करा)?|बाय|विक्री(?: करा)?|सेल|प्रवेश|एंट्री)\\s*(?:at\\s*)?[:=@-]?\\s*(\\d{3,5}(?:\\.\\d+)?)", "(?:gold|xauusd)\\s+(?:at|near)\\s+(\\d{3,5}(?:\\.\\d+)?)"))
    val sl = extractNumber(text, listOf("(?:stop\\s*loss|stoploss|\\bsl\\b|स्टॉप\\s*लॉस)\\s*[:=@-]?\\s*(\\d{3,5}(?:\\.\\d+)?)"))
    val target = extractNumber(text, listOf("(?:target|take\\s*profit|\\btp\\b|लक्ष्य)\\s*[:=@-]?\\s*(\\d{3,5}(?:\\.\\d+)?)"))
    val confidence = if (direction != "WAIT" && entry != "—" && sl != "—" && target != "—") "All fields found · not trade accuracy" else if (direction != "WAIT") "Direction found · incomplete fields" else "Unclear / conflicting wording"
    val time = SimpleDateFormat("dd MMM, HH:mm", Locale.getDefault()).format(Date())
    return TradeSignal(UUID.randomUUID().toString(), creator.name, direction, entry, sl, target, creator.priority, confidence, text.take(180), time)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TradePulseApp() {
    val context = LocalContext.current
    var creators by remember { mutableStateOf(LocalStore.loadCreators(context)) }
    var signals by remember { mutableStateOf(LocalStore.loadSignals(context)) }
    var tab by remember { mutableIntStateOf(0) }
    var creatorName by remember { mutableStateOf("") }
    var creatorPriority by remember { mutableStateOf("High") }
    var selectedCreator by remember { mutableStateOf(creators.firstOrNull()?.id ?: "") }
    var transcript by remember { mutableStateOf("") }
    var showAdd by remember { mutableStateOf(false) }
    var creatorUrl by remember { mutableStateOf("") }
    var apiKey by remember { mutableStateOf(LocalStore.apiKey(context)) }
    var activeLives by remember { mutableStateOf(LocalStore.loadLives(context)) }
    var monitoring by remember { mutableStateOf(context.getSharedPreferences("tradepulse_local", 0).getBoolean("monitor_enabled", false)) }
    var monitorStatus by remember { mutableStateOf(context.getSharedPreferences("tradepulse_local", 0).getString("monitor_status", "Not checked yet").orEmpty()) }
    var info by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            activeLives = LocalStore.loadLives(context)
            val p = context.getSharedPreferences("tradepulse_local", 0)
            monitoring = p.getBoolean("monitor_enabled", false)
            monitorStatus = p.getString("monitor_status", "Not checked yet").orEmpty()
        }
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    MaterialTheme(colorScheme = darkColorScheme(primary = Accent, background = Navy, surface = Panel)) {
        Scaffold(containerColor = Navy, topBar = {
            TopAppBar(title = { Column { Text("TradePulse AI", fontWeight = FontWeight.Bold); Text("XAUUSD · Transcript Analyzer", style = MaterialTheme.typography.labelSmall, color = Color.LightGray) } }, colors = TopAppBarDefaults.topAppBarColors(containerColor = Navy, titleContentColor = Color.White))
        }, bottomBar = {
            NavigationBar(containerColor = Panel) {
                NavigationBarItem(selected = tab == 0, onClick = { tab = 0 }, icon = { Icon(Icons.Default.Home, null) }, label = { Text("Home") })
                NavigationBarItem(selected = tab == 1, onClick = { tab = 1 }, icon = { Icon(Icons.Default.Analytics, null) }, label = { Text("Analyze") })
                NavigationBarItem(selected = tab == 2, onClick = { tab = 2 }, icon = { Icon(Icons.Default.People, null) }, label = { Text("Creators") })
                NavigationBarItem(selected = tab == 3, onClick = { tab = 3 }, icon = { Icon(Icons.Default.History, null) }, label = { Text("History") })
                NavigationBarItem(selected = tab == 4, onClick = { tab = 4; activeLives = LocalStore.loadLives(context) }, icon = { Icon(Icons.Default.Analytics, null) }, label = { Text("Live") })
            }
        }) { padding ->
            Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {
                if (info.isNotBlank()) { Text(info, color = Accent, modifier = Modifier.padding(vertical = 6.dp)) }
                when (tab) {
                    0 -> HomeScreen(creators, signals, apiKey, { apiKey = it; LocalStore.saveApiKey(context, it); info = "YouTube API key saved on this phone." }, { 
                        if (apiKey.isBlank()) info = "YouTube Data API key आधी enter करा."
                        else if (creators.isEmpty()) info = "आधी channel links add करा."
                        else { LiveMonitorScheduler.start(context); monitoring = true; info = "Live monitoring enabled. Android may delay background checks." }
                    }, { LiveMonitorScheduler.stop(context); monitoring = false; info = "Live monitoring stopped." }, monitoring, activeLives.size, monitorStatus, {
                        LiveMonitorScheduler.checkNow(context); info = "A one-time live check has been queued." 
                    })
                    1 -> AnalyzeScreen(creators, selectedCreator, { selectedCreator = it }, transcript, { transcript = it }, {
                        val creator = creators.firstOrNull { c -> c.id == selectedCreator }
                        if (creator == null) info = "पहिले Creators tab मध्ये creator add करा."
                        else if (transcript.isBlank()) info = "Transcript paste करा."
                        else {
                            val signal = analyzeTranscript(transcript, creator)
                            signals = listOf(signal) + signals
                            LocalStore.saveSignals(context, signals)
                            sendSignalNotification(context, signal)
                            info = "Analyzed: ${signal.direction} · ${signal.confidence}"
                            transcript = ""
                        }
                    })
                    2 -> CreatorsScreen(creators, { showAdd = true }, { updated -> creators = updated; LocalStore.saveCreators(context, creators); if (selectedCreator !in creators.map { it.id }) selectedCreator = creators.firstOrNull()?.id ?: "" }, { id ->
                        creators = creators.filterNot { it.id == id }; LocalStore.saveCreators(context, creators); if (selectedCreator == id) selectedCreator = creators.firstOrNull()?.id ?: ""
                    })
                    3 -> HistoryScreen(signals)
                    else -> LiveScreen(activeLives, { url -> context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }, { activeLives = LocalStore.loadLives(context) })
                }
            }
        }
        if (showAdd) AlertDialog(onDismissRequest = { showAdd = false }, title = { Text("Add YouTube creator") }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(value = creatorName, onValueChange = { creatorName = it }, label = { Text("Creator / channel name") }, singleLine = true)
                OutlinedTextField(value = creatorUrl, onValueChange = { creatorUrl = it }, label = { Text("YouTube channel URL") }, placeholder = { Text("https://youtube.com/@channel") }, singleLine = true)
                Text("Supported: youtube.com/@handle or youtube.com/channel/UC...", color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
                Text("Priority", color = Color.White)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf("High", "Medium", "Low").forEach { p -> FilterChip(selected = creatorPriority == p, onClick = { creatorPriority = p }, label = { Text(p) }) } }
            }
        }, confirmButton = { TextButton(onClick = {
            val supported = Regex("youtube\\.com/(@[A-Za-z0-9._-]+|channel/UC[A-Za-z0-9_-]+)", RegexOption.IGNORE_CASE).containsMatchIn(creatorUrl)
            if (creatorName.isNotBlank() && supported && creators.size < 10) {
                val c = Creator(UUID.randomUUID().toString(), creatorName.trim(), creatorPriority, creatorUrl.trim())
                creators = creators + c; LocalStore.saveCreators(context, creators); selectedCreator = c.id; creatorName = ""; creatorUrl = ""; showAdd = false
            } else info = when { creators.size >= 10 -> "Maximum 10 creators allowed."; creatorName.isBlank() -> "Enter creator name."; else -> "Paste a supported YouTube channel URL (@handle or /channel/UC...)." }
        }) { Text("Add") } }, dismissButton = { TextButton(onClick = { showAdd = false }) { Text("Cancel") } })
    }
}

@Composable
private fun HomeScreen(creators: List<Creator>, signals: List<TradeSignal>, apiKey: String, onApiKey: (String) -> Unit, onStart: () -> Unit, onStop: () -> Unit, monitoring: Boolean, activeCount: Int, monitorStatus: String, onCheck: () -> Unit) {
    val latest = signals.firstOrNull()
    val buy = signals.count { it.direction == "BUY" }; val sell = signals.count { it.direction == "SELL" }; val wait = signals.count { it.direction == "WAIT" }
    var keyText by remember(apiKey) { mutableStateOf(apiKey) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { StatCard("Channels", "${creators.size}/10", Accent, Modifier.weight(1f)); StatCard("Active lives", "$activeCount", Green, Modifier.weight(1f)) }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { StatCard("BUY", "$buy", Green, Modifier.weight(1f)); StatCard("SELL", "$sell", Red, Modifier.weight(1f)); StatCard("WAIT", "$wait", Amber, Modifier.weight(1f)) }
        SectionTitle("YouTube live monitoring")
        Text("Monitoring: ${if (monitoring) "Enabled" else "Stopped"} · $monitorStatus. Uses internet/mobile data; Android may delay background checks.", color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(value = keyText, onValueChange = { keyText = it }, label = { Text("YouTube Data API key") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
        Button(onClick = { onApiKey(keyText) }, modifier = Modifier.fillMaxWidth()) { Text("Save API key") }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onStart, modifier = Modifier.weight(1f), enabled = !monitoring) { Text("Start monitor") }
            OutlinedButton(onClick = onStop, modifier = Modifier.weight(1f), enabled = monitoring) { Text("Stop") }
        }
        OutlinedButton(onClick = onCheck, modifier = Modifier.fillMaxWidth()) { Text("Check live streams now") }
        Text("You need a Google Cloud project with YouTube Data API v3 enabled and an API key. Checks only detect live status/title; they do not listen to video audio or fetch creator speech captions.", color = Amber, style = MaterialTheme.typography.bodySmall)
        SectionTitle("Latest detected signal")
        if (latest == null) EmptyCard("No signals yet", "Paste an available transcript in Analyze.") else SignalCard(latest)
        SectionTitle("Weighted creator consensus")
        ConsensusCard(signals.take(20))
        Text("Consensus is a weighted summary of creator opinions, not a market forecast or probability of profit.", color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun LiveScreen(lives: List<ActiveLive>, onOpen: (String) -> Unit, onRefresh: () -> Unit) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Spacer(Modifier.height(8.dp)); Row(verticalAlignment = Alignment.CenterVertically) { SectionTitle("Active YouTube lives"); Spacer(Modifier.weight(1f)); TextButton(onClick = onRefresh) { Text("Refresh") } }
        Text("Detected from YouTube live metadata. Stream audio/captions are not automatically analyzed by this MVP.", color = Amber, style = MaterialTheme.typography.bodySmall)
        if (lives.isEmpty()) EmptyCard("No active streams detected", "Add channel URLs, save your YouTube API key, then start monitoring.")
        else LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
            items(lives, key = { it.videoId }) { live ->
                Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(14.dp)) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("LIVE", color = Green, fontWeight = FontWeight.Bold)
                        Text(live.creator, color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text(live.title, color = Color.LightGray)
                        Button(onClick = { onOpen(live.videoUrl) }, modifier = Modifier.fillMaxWidth()) { Text("Open on YouTube") }
                    }
                }
            }
        }
    }
}

@Composable
private fun AnalyzeScreen(creators: List<Creator>, selected: String, onSelect: (String) -> Unit, transcript: String, onTranscript: (String) -> Unit, onAnalyze: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Spacer(Modifier.height(4.dp)); SectionTitle("Analyze a transcript")
        Text("Paste captions or transcript from a YouTube Live stream. English and Marathi keywords are supported.", color = Color.LightGray, style = MaterialTheme.typography.bodyMedium)
        if (creators.isEmpty()) EmptyCard("No creators added", "Go to Creators and add a channel first.") else {
            var expanded by remember { mutableStateOf(false) }
            val current = creators.firstOrNull { it.id == selected } ?: creators.first()
            ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = !expanded }) {
                OutlinedTextField(value = "${current.name} · ${current.priority}", onValueChange = {}, readOnly = true, label = { Text("Transcript source") }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) }, modifier = Modifier.menuAnchor().fillMaxWidth())
                ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) { creators.forEach { c -> DropdownMenuItem(text = { Text("${c.name} · ${c.priority}") }, onClick = { onSelect(c.id); expanded = false }) } }
            }
        }
        OutlinedTextField(value = transcript, onValueChange = onTranscript, label = { Text("Paste transcript here") }, placeholder = { Text("Example: Gold buy now at 4200, stop loss 4195, target 4210...") }, modifier = Modifier.fillMaxWidth().height(220.dp), minLines = 7)
        Button(onClick = onAnalyze, modifier = Modifier.fillMaxWidth(), enabled = creators.isNotEmpty() && transcript.isNotBlank()) { Text("Analyze Transcript") }
        Text("Supported example: ‘Gold buy now at 4200. Stop loss 4195 and target 4210.’\nMarathi: ‘Gold खरेदी करा, स्टॉप लॉस 4195, लक्ष्य 4210.’", color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
        Text("This MVP uses keyword/rule matching. It does not understand every sentence or verify live prices.", color = Amber, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun CreatorsScreen(creators: List<Creator>, onAdd: () -> Unit, onUpdate: (List<Creator>) -> Unit, onDelete: (String) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Spacer(Modifier.height(8.dp)); Row(verticalAlignment = Alignment.CenterVertically) { SectionTitle("Your creators"); Spacer(Modifier.weight(1f)); Button(onClick = onAdd, enabled = creators.size < 10) { Icon(Icons.Default.Add, null); Text("Add") } }
        Text("Set importance for consensus weighting. Maximum 10 channels.", color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 12.dp)) {
            items(creators, key = { it.id }) { c ->
                Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(14.dp)) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) { Text(c.name, color = Color.White, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f)); TextButton(onClick = { onDelete(c.id) }) { Text("Remove", color = Red) } }
                        Text(c.channelUrl, color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf("High", "Medium", "Low").forEach { p -> FilterChip(selected = c.priority == p, onClick = { onUpdate(creators.map { if (it.id == c.id) it.copy(priority = p) else it }) }, label = { Text(p) }) } }
                    }
                }
            }
        }
        if (creators.isEmpty()) EmptyCard("No creators yet", "Tap Add to add your first YouTube channel.")
    }
}

@Composable
private fun HistoryScreen(signals: List<TradeSignal>) {
    Column(Modifier.fillMaxSize()) {
        Spacer(Modifier.height(8.dp)); SectionTitle("Signal history")
        if (signals.isEmpty()) EmptyCard("No history", "Analyzed signals will appear here.") else LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 12.dp)) { items(signals, key = { it.id }) { SignalCard(it) } }
    }
}

@Composable
private fun ConsensusCard(signals: List<TradeSignal>) {
    val buy = signals.filter { it.direction == "BUY" }.sumOf { weight(it.priority) }
    val sell = signals.filter { it.direction == "SELL" }.sumOf { weight(it.priority) }
    val wait = signals.filter { it.direction == "WAIT" }.sumOf { weight(it.priority) }
    val total = buy + sell + wait
    val verdict = when { total == 0 -> "No data"; buy > sell && buy > wait -> "BUY-leaning"; sell > buy && sell > wait -> "SELL-leaning"; else -> "WAIT / Mixed" }
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(14.dp)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(verdict, color = Color.White, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text("Weighted points · BUY $buy  |  SELL $sell  |  WAIT $wait", color = Color.LightGray)
            if (total > 0) LinearProgressIndicator(progress = { (maxOf(buy, sell, wait).toFloat() / total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
            Text("High = 5 · Medium = 3 · Low = 1 · Latest 20 signals", color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun weight(priority: String) = when (priority) { "High" -> 5; "Medium" -> 3; else -> 1 }

@Composable
private fun SignalCard(s: TradeSignal) {
    val color = when (s.direction) { "BUY" -> Green; "SELL" -> Red; else -> Amber }
    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(14.dp)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) { Text(s.direction, color = color, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge); Spacer(Modifier.weight(1f)); Text(s.time, color = Color.LightGray, style = MaterialTheme.typography.labelSmall) }
            Text(s.creator + " · " + s.priority + " priority", color = Color.White, fontWeight = FontWeight.Medium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { ValuePill("Entry", s.entry); ValuePill("SL", s.stopLoss); ValuePill("Target", s.target) }
            Text(s.confidence, color = Color.LightGray, style = MaterialTheme.typography.labelSmall)
            Text(s.excerpt, color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun ValuePill(label: String, value: String) { Surface(color = Navy, shape = RoundedCornerShape(8.dp)) { Column(Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) { Text(label, color = Color.LightGray, style = MaterialTheme.typography.labelSmall); Text(value, color = Color.White, fontWeight = FontWeight.Bold) } } }

@Composable
private fun StatCard(label: String, value: String, color: Color, modifier: Modifier = Modifier) { Card(modifier, colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(14.dp)) { Column(Modifier.padding(14.dp)) { Text(label, color = Color.LightGray, style = MaterialTheme.typography.labelMedium); Text(value, color = color, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold) } } }

@Composable
private fun SectionTitle(text: String) { Text(text, color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }

@Composable
private fun EmptyCard(title: String, subtitle: String) { Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(14.dp)) { Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { Text(title, color = Color.White, fontWeight = FontWeight.Bold); Text(subtitle, color = Color.LightGray) } } }
