package com.example.dotnotes

import android.Manifest
import android.app.*
import android.content.*
import android.os.Build
import android.os.Bundle
import android.util.Base64
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.core.view.WindowCompat
import java.io.*
import java.text.SimpleDateFormat
import java.util.*

val Red = Color(0xFFD71921)
val Dot = FontFamily(Font(R.font.doto))
val Cols = listOf(Red, Color(0xFFF2F2F2), Color(0xFF2B2B2B), Color(0xFFF5C400))
val Inks = listOf(Color.White, Color.Black, Color.White, Color.Black)
data class P(val dark: Boolean, val bg: Color, val fg: Color, val dim: Color, val card: Color)
val DarkP = P(true, Color.Black, Color.White, Color(0xFF8A8A8A), Color(0xFF111111))
val LightP = P(false, Color(0xFFF2F2F2), Color(0xFF111111), Color(0xFF777777), Color.White)

data class Blk(val t: String = "p", val s: String = "", val d: Boolean = false) : Serializable
data class Note(val id: Int, val title: String = "", val nb: String = "", val tags: String = "", val bl: List<Blk> = listOf(Blk())) : Serializable
data class Task(val id: Int, val s: String, val due: Long = 0, val d: Boolean = false) : Serializable
data class Q(val id: Int, val s: String = "", val c: Int = 0) : Serializable
data class Db(val notes: List<Note> = listOf(), val tasks: List<Task> = listOf(), val qs: List<Q> = listOf()) : Serializable

fun nid() = (System.currentTimeMillis() % 2000000000L).toInt()
fun enc(d: Db): String { val o = ByteArrayOutputStream(); ObjectOutputStream(o).use { it.writeObject(d) }; return Base64.encodeToString(o.toByteArray(), 0) }
fun dec(s: String?): Db = try { ObjectInputStream(ByteArrayInputStream(Base64.decode(s, 0))).readObject() as Db } catch (e: Exception) { Db() }

class Rem : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val id = i.getIntExtra("id", 0)
        val t = dec(c.getSharedPreferences("n", 0).getString("db", null)).tasks.find { it.id == id }
        if (t == null || t.d) return
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("t", "Tasks", NotificationManager.IMPORTANCE_HIGH))
        nm.notify(id, Notification.Builder(c, "t").setSmallIcon(android.R.drawable.ic_popup_reminder).setContentTitle("TASK DUE").setContentText(t.s).build())
    }
}
fun remind(c: Context, t: Task) {
    val pi = PendingIntent.getBroadcast(c, t.id, Intent(c, Rem::class.java).putExtra("id", t.id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    c.getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t.due, pi)
}
fun pick(ctx: Context, done: (Long) -> Unit) {
    val c = Calendar.getInstance()
    DatePickerDialog(ctx, { _, y, mo, d ->
        TimePickerDialog(ctx, { _, h, mi -> c.set(y, mo, d, h, mi, 0); done(c.timeInMillis) }, c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), true).show()
    }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).show()
}

fun Modifier.pill(c: Color, bg: Color = Color.Transparent) = this.clip(CircleShape).background(bg).border(1.dp, c, CircleShape)
@Composable fun T(s: String, c: Color, sz: Int = 14, m: Modifier = Modifier) =
    Text(s, m, c, sz.sp, fontFamily = Dot, maxLines = 2, overflow = TextOverflow.Ellipsis)
@Composable fun F(v: String, h: String, p: P, m: Modifier = Modifier, sz: Int = 16, on: (String) -> Unit) {
    Box(m) {
        if (v.isEmpty()) Text(h, color = p.dim, fontSize = sz.sp, fontFamily = Dot, maxLines = 1)
        BasicTextField(v, on, Modifier.fillMaxWidth(), textStyle = TextStyle(color = p.fg, fontSize = sz.sp, fontFamily = FontFamily.Monospace), cursorBrush = SolidColor(Red))
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val sp = getSharedPreferences("p", 0)
        setContent {
            var dark by remember { mutableStateOf(sp.getBoolean("dark", true)) }
            val v = LocalView.current
            SideEffect {
                window.statusBarColor = 0; window.navigationBarColor = 0
                WindowCompat.getInsetsController(window, v).apply { isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark }
            }
            App(if (dark) DarkP else LightP) { dark = !dark; sp.edit().putBoolean("dark", dark).apply() }
        }
    }
}

@Composable
fun App(p: P, flip: () -> Unit) {
    val ctx = LocalContext.current
    val sp = remember { ctx.getSharedPreferences("n", 0) }
    var db by remember { mutableStateOf(dec(sp.getString("db", null))) }
    fun save(d: Db) { db = d; sp.edit().putString("db", enc(d)).apply() }
    var tab by remember { mutableStateOf(0) }
    var open by remember { mutableStateOf<Int?>(null) }
    var q by remember { mutableStateOf("") }
    var nb by remember { mutableStateOf("") }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) { if (Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS) }
    BackHandler(open != null) { open = null }

    Column(Modifier.fillMaxSize().background(p.bg).statusBarsPadding().navigationBarsPadding().imePadding().padding(16.dp)) {
        val cur = db.notes.find { it.id == open }
        if (cur != null) {
            Editor(cur, p, { n -> save(db.copy(notes = db.notes.map { if (it.id == n.id) n else it })) }, { save(db.copy(notes = db.notes - cur)); open = null }, { open = null })
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                T("DOT.NOTES", p.fg, 24, Modifier.weight(1f))
                if (tab != 1) T("+", Red, 30, Modifier.clickable {
                    if (tab == 0) { val n = Note(nid()); save(db.copy(notes = listOf(n) + db.notes)); open = n.id }
                    else save(db.copy(qs = listOf(Q(nid())) + db.qs))
                }.padding(horizontal = 12.dp))
                T(if (p.dark) "● DARK" else "○ LIGHT", p.fg, 12, Modifier.pill(p.dim).clickable(onClick = flip).padding(12.dp, 6.dp))
            }
            Spacer(Modifier.height(16.dp))
            Row {
                listOf("NOTES", "TASKS", "QUICK").forEachIndexed { i, l ->
                    val s = i == tab
                    T(l, if (s) Color.White else p.fg, 12, Modifier.padding(end = 8.dp).pill(if (s) Red else p.dim, if (s) Red else Color.Transparent).clickable { tab = i }.padding(12.dp, 6.dp))
                }
            }
            Spacer(Modifier.height(12.dp))
            when (tab) {
                0 -> {
                    F(q, "SEARCH", p, Modifier.pill(p.dim).padding(14.dp, 10.dp)) { q = it }
                    Row(Modifier.padding(vertical = 10.dp).horizontalScroll(rememberScrollState())) {
                        (listOf("") + db.notes.map { it.nb }.filter { it != "" }.distinct()).forEach { b ->
                            val s = b == nb
                            T(if (b == "") "ALL" else b.uppercase(), if (s) Color.White else p.fg, 12, Modifier.padding(end = 8.dp).pill(if (s) Red else p.dim, if (s) Red else Color.Transparent).clickable { nb = b }.padding(12.dp, 6.dp))
                        }
                    }
                    val k = q.lowercase()
                    LazyColumn {
                        items(db.notes.filter { (nb == "" || it.nb == nb) && (k == "" || (it.title + it.nb + it.tags + it.bl.joinToString(" ") { b -> b.s }).lowercase().contains(k)) }) { n ->
                            Column(Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(16.dp)).background(p.card).clickable { open = n.id }.padding(14.dp)) {
                                Text(n.title.ifEmpty { "Untitled" }, color = p.fg, fontSize = 17.sp, fontFamily = FontFamily.Monospace, maxLines = 1)
                                Text(n.bl.firstOrNull { it.s != "" }?.s ?: "", color = p.dim, fontSize = 13.sp, fontFamily = FontFamily.Monospace, maxLines = 2)
                                Row { n.tags.split(" ", ",").filter { it != "" }.forEach { t -> T("#$t", Red, 12, Modifier.padding(end = 8.dp, top = 6.dp).clickable { q = t }) } }
                            }
                        }
                    }
                }
                1 -> {
                    var tx by remember { mutableStateOf("") }
                    var due by remember { mutableStateOf(0L) }
                    val fmt = SimpleDateFormat("d MMM HH:mm", Locale.getDefault())
                    Row(Modifier.fillMaxWidth().pill(p.dim).padding(14.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        F(tx, "NEW TASK", p, Modifier.weight(1f)) { tx = it }
                        T(if (due == 0L) "DUE" else fmt.format(due), if (due == 0L) p.dim else Red, 12, Modifier.clickable { pick(ctx) { due = it } }.padding(8.dp))
                        T("+", Red, 26, Modifier.clickable {
                            if (tx.isNotBlank()) {
                                val t = Task(nid(), tx.trim(), due); save(db.copy(tasks = db.tasks + t))
                                if (due > System.currentTimeMillis()) remind(ctx, t)
                                tx = ""; due = 0
                            }
                        }.padding(start = 8.dp))
                    }
                    Spacer(Modifier.height(10.dp))
                    LazyColumn {
                        items(db.tasks.sortedWith(compareBy({ it.d }, { if (it.due == 0L) Long.MAX_VALUE else it.due }))) { t ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(22.dp).border(1.5.dp, if (t.d) Red else p.dim, CircleShape).background(if (t.d) Red else Color.Transparent, CircleShape)
                                    .clickable { save(db.copy(tasks = db.tasks.map { if (it.id == t.id) it.copy(d = !t.d) else it })) })
                                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                    Text(t.s, color = if (t.d) p.dim else p.fg, fontSize = 16.sp, fontFamily = FontFamily.Monospace, textDecoration = if (t.d) TextDecoration.LineThrough else null)
                                    if (t.due > 0) T(fmt.format(t.due), if (!t.d && t.due < System.currentTimeMillis()) Red else p.dim, 11)
                                }
                                T("×", p.dim, 22, Modifier.clickable { save(db.copy(tasks = db.tasks - t)) }.padding(8.dp))
                            }
                        }
                    }
                }
                else -> LazyVerticalGrid(GridCells.Fixed(2), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(db.qs) { s ->
                        val ink = Inks[s.c]
                        Column(Modifier.clip(RoundedCornerShape(16.dp)).background(Cols[s.c]).padding(14.dp)) {
                            F(s.s, "…", p.copy(fg = ink, dim = ink.copy(alpha = .5f)), Modifier.heightIn(min = 90.dp)) { v -> save(db.copy(qs = db.qs.map { if (it.id == s.id) it.copy(s = v) else it })) }
                            Row {
                                T("●", ink, 18, Modifier.clickable { save(db.copy(qs = db.qs.map { if (it.id == s.id) it.copy(c = (s.c + 1) % 4) else it })) })
                                Spacer(Modifier.weight(1f))
                                T("×", ink, 18, Modifier.clickable { save(db.copy(qs = db.qs - s)) })
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun Editor(n: Note, p: P, up: (Note) -> Unit, del: () -> Unit, back: () -> Unit) {
    val ty = listOf("p", "h", "c", "q", "l")
    val ic = mapOf("p" to "¶", "h" to "H", "c" to "☐", "q" to "❝", "l" to "•")
    fun ub(i: Int, b: Blk) = up(n.copy(bl = n.bl.mapIndexed { j, x -> if (j == i) b else x }))
    Row(verticalAlignment = Alignment.CenterVertically) {
        T("‹", p.fg, 30, Modifier.clickable(onClick = back).padding(end = 16.dp))
        Spacer(Modifier.weight(1f))
        T("DELETE", Red, 12, Modifier.pill(Red).clickable(onClick = del).padding(12.dp, 6.dp))
    }
    F(n.title, "TITLE", p, Modifier.padding(top = 12.dp), 24) { up(n.copy(title = it)) }
    F(n.nb, "NOTEBOOK", p, Modifier.padding(top = 8.dp), 13) { up(n.copy(nb = it)) }
    F(n.tags, "TAGS (SPACE SEPARATED)", p, Modifier.padding(vertical = 8.dp), 13) { up(n.copy(tags = it)) }
    LazyColumn {
        itemsIndexed(n.bl) { i, b ->
            Row(Modifier.padding(vertical = 6.dp)) {
                T(ic[b.t]!!, p.dim, 20, Modifier.clickable { ub(i, b.copy(t = ty[(ty.indexOf(b.t) + 1) % 5])) }.width(30.dp))
                if (b.t == "c") T(if (b.d) "☑" else "☐", Red, 20, Modifier.clickable { ub(i, b.copy(d = !b.d)) }.padding(end = 6.dp))
                F(b.s, if (b.t == "h") "Heading" else "Write…", p.copy(fg = if (b.d) p.dim else p.fg), Modifier.weight(1f), if (b.t == "h") 22 else 16) { ub(i, b.copy(s = it)) }
                T("×", p.dim, 18, Modifier.clickable { if (n.bl.size > 1) up(n.copy(bl = n.bl.filterIndexed { j, _ -> j != i })) }.padding(start = 6.dp))
            }
        }
        item { T("+ BLOCK", Red, 13, Modifier.clickable { up(n.copy(bl = n.bl + Blk())) }.padding(vertical = 12.dp)) }
    }
}
