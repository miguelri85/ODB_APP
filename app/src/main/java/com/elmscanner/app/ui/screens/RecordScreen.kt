package com.elmscanner.app.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.clickable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.elmscanner.app.ConnState
import com.elmscanner.app.LiveState
import com.elmscanner.app.MainViewModel
import com.elmscanner.app.RecordState
import com.elmscanner.app.log.RecordingInfo
import com.elmscanner.app.obd.Pids
import com.elmscanner.app.ui.Bad
import com.elmscanner.app.ui.SectionTitle
import com.elmscanner.app.ui.ShareTarget
import com.elmscanner.app.ui.StorageTarget
import com.elmscanner.app.ui.copyToTree
import com.elmscanner.app.ui.copyToUri
import com.elmscanner.app.ui.formatDuration
import com.elmscanner.app.ui.formatSize
import com.elmscanner.app.ui.launchSafely
import com.elmscanner.app.ui.saveToStorage
import com.elmscanner.app.ui.shareFile
import com.elmscanner.app.ui.storageTargets
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun RecordScreen(vm: MainViewModel) {
    val ctx = LocalContext.current
    val conn by vm.conn.collectAsStateWithLifecycle()
    val rec by vm.rec.collectAsStateWithLifecycle()
    val live by vm.live.collectAsStateWithLifecycle()
    val recordings by vm.recordings.collectAsStateWithLifecycle()
    val supported by vm.supported.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    var note by rememberSaveable { mutableStateOf("") }
    var showPicker by remember { mutableStateOf(false) }
    var toDelete by remember { mutableStateOf<RecordingInfo?>(null) }
    var info by remember { mutableStateOf<String?>(null) }
    var sendFor by remember { mutableStateOf<RecordingInfo?>(null) }
    // Rutas de los archivos a guardar: sobreviven si Android recrea la pantalla mientras está abierto el selector
    var saveDialog by rememberSaveable { mutableStateOf<List<String>?>(null) }
    var pending by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }

    // El permiso de notificaciones sólo hace visible el aviso "Grabando"; se graba igual si se niega
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        vm.startRecording(note)
    }
    val createDoc = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        val f = pending.firstOrNull()?.let(::File)
        if (uri != null && f != null) scope.launch {
            info = if (copyToUri(ctx, f, uri)) "Archivo guardado: ${f.name}" else "No se pudo guardar el archivo"
        }
    }
    val openTree = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        val files = pending.map(::File)
        if (tree != null && files.isNotEmpty()) scope.launch {
            val n = copyToTree(ctx, files, tree)
            info = if (n == files.size) "Se guardaron $n archivos en la carpeta elegida"
            else "Se guardaron $n de ${files.size} archivos (revisa que la memoria tenga espacio y no esté protegida)"
        }
    }

    LaunchedEffect(Unit) { vm.refreshRecordings() }

    fun start() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        else vm.startRecording(note)
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
        when {
            rec.active -> RecordingPanel(rec, live, onMark = { vm.markEvent() }, onStop = { vm.stopRecording(); note = "" })
            conn is ConnState.Connected -> NewRecording(
                rec = rec,
                supported = supported,
                note = note,
                onNote = { note = it },
                onPreset = { vm.setRecordPids(it) },
                onPick = { showPicker = true },
                onStart = { start() },
            )
            else -> Card(Modifier.fillMaxWidth()) {
                Text(
                    "Conéctate al adaptador en la pestaña \"Conexión\" para iniciar una grabación. " +
                        "Tus grabaciones guardadas están aquí abajo.",
                    Modifier.padding(16.dp),
                )
            }
        }

        rec.message?.let {
            Spacer(Modifier.height(8.dp))
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        }
        info?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionTitle("Grabaciones guardadas (${recordings.size})", Modifier.weight(1f))
            val saveable = recordings.filterNot { rec.active && rec.file == it.file }
            if (saveable.size > 1) {
                TextButton(onClick = { saveDialog = saveable.map { it.file.path } }) {
                    Icon(Icons.Default.Download, null); Spacer(Modifier.width(4.dp)); Text("Guardar todas")
                }
            }
        }
        if (recordings.isEmpty()) {
            Text("Todavía no hay grabaciones.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        recordings.forEach { r ->
            RecordingCard(
                r = r,
                busy = rec.active && rec.file == r.file,
                onShare = { sendFor = r },
                onSave = { saveDialog = listOf(r.file.path) },
                onDelete = { toDelete = r },
            )
        }
        Spacer(Modifier.height(24.dp))
    }

    if (showPicker) PidPicker(
        title = "Parámetros a grabar",
        supported = supported,
        selected = rec.pids,
        onDismiss = { showPicker = false },
        onApply = { vm.setRecordPids(it); showPicker = false },
    )

    sendFor?.let { r ->
        SendDialog(
            onDismiss = { sendFor = null },
            onPick = { target ->
                sendFor = null
                info = shareFile(
                    ctx, r.file,
                    subject = "Registro de diagnóstico OBD - ${r.title}",
                    body = "Registro de datos del vehículo grabado con ELM Scanner (archivo CSV: se abre con Excel, " +
                        "Google Sheets o LibreOffice)." + (r.note?.let { "\nNota: $it" } ?: "") +
                        (r.durationS?.let { "\nDuración: ${formatDuration(it)}" } ?: ""),
                    target = target,
                )
            },
        )
    }

    saveDialog?.let { paths ->
        val files = paths.map(::File).filter { it.exists() }
        SaveDialog(
            count = files.size,
            onDismiss = { saveDialog = null },
            onStorage = { target ->
                saveDialog = null
                scope.launch {
                    val n = saveToStorage(ctx, files, target)
                    info = when {
                        n == 0 -> "No se pudo guardar en ${target.label}. Revisa que la memoria esté conectada, " +
                            "tenga espacio y no esté protegida contra escritura."
                        n < files.size -> "Se guardaron $n de ${files.size} archivos en ${target.label} › ${target.folderHint}"
                        files.size == 1 -> "Guardado en ${target.label} › ${target.folderHint}/${files[0].name}"
                        else -> "Se guardaron $n archivos en ${target.label} › ${target.folderHint}"
                    }
                }
            },
            onChooser = {
                saveDialog = null
                pending = files.map { it.path }
                info = if (files.size == 1) launchSafely { createDoc.launch(files[0].name) }
                else launchSafely { openTree.launch(null) }
            },
        )
    }

    toDelete?.let { r ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("¿Eliminar grabación?") },
            text = { Text("Se borrará \"${r.title}\" de forma permanente.") },
            confirmButton = {
                TextButton(onClick = { vm.deleteRecording(r.file); toDelete = null }) { Text("Eliminar", color = Bad) }
            },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Cancelar") } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NewRecording(
    rec: RecordState,
    supported: Set<Int>,
    note: String,
    onNote: (String) -> Unit,
    onPreset: (List<Int>) -> Unit,
    onPick: () -> Unit,
    onStart: () -> Unit,
) {
    fun ok(p: Int) = (supported.isEmpty() || p in supported) && Pids.byId[p]?.numeric == true
    val basic = Pids.basicRecording.filter(::ok)
    val engine = Pids.defaultRecording.filter(::ok)
    val all = Pids.all.map { it.pid }.filter(::ok)
    val current = rec.pids.filter(::ok)

    Text("Nueva grabación", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    Text(
        "Graba un tramo de manejo para analizarlo después o enviárselo a tu mecánico. Inicia la grabación, " +
            "maneja reproduciendo la falla y detenla al terminar. Se guarda como CSV (Excel / Google Sheets).",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(8.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(current.toSet() == basic.toSet(), { onPreset(basic) }, { Text("Básico (${basic.size})") })
        FilterChip(current.toSet() == engine.toSet(), { onPreset(engine) }, { Text("Motor (${engine.size})") })
        FilterChip(current.toSet() == all.toSet(), { onPreset(all) }, { Text("Todos (${all.size})") })
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            current.mapNotNull { Pids.byId[it]?.shortName }.joinToString(", ").ifEmpty { "Ningún parámetro elegido" },
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            maxLines = 3,
        )
        TextButton(onClick = onPick) { Icon(Icons.Default.Tune, null); Spacer(Modifier.width(4.dp)); Text("Elegir") }
    }
    if (current.size > 12) {
        Text(
            "Con muchos parámetros cada lectura tarda más: hay menos muestras por segundo.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    OutlinedTextField(
        value = note,
        onValueChange = onNote,
        modifier = Modifier.fillMaxWidth(),
        label = { Text("Nota (opcional)") },
        placeholder = { Text("Ej.: tirón al acelerar en 3ª") },
        singleLine = true,
    )
    Spacer(Modifier.height(12.dp))
    Button(
        onClick = onStart,
        enabled = current.isNotEmpty(),
        modifier = Modifier.fillMaxWidth().height(52.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Bad),
    ) {
        Icon(Icons.Default.FiberManualRecord, null)
        Spacer(Modifier.width(8.dp))
        Text("Iniciar grabación", fontSize = 16.sp)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecordingPanel(rec: RecordState, live: LiveState, onMark: () -> Unit, onStop: () -> Unit) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(500) } }
    val blink by rememberInfiniteTransition(label = "rec").animateFloat(
        1f, 0.2f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "blink",
    )
    val elapsed = (now - rec.startedAt).coerceAtLeast(0) / 1000.0

    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Bad.copy(alpha = 0.12f))) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(14.dp).alpha(blink).background(Bad, CircleShape))
                Spacer(Modifier.width(8.dp))
                Text("GRABANDO", color = Bad, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                Spacer(Modifier.weight(1f))
                Text(formatDuration(elapsed), fontSize = 32.sp, fontWeight = FontWeight.Light, fontFamily = FontFamily.Monospace)
            }
            Text(
                "${rec.rows} lecturas · ${rec.pids.size} parámetros" +
                    if (live.periodMs > 0) " · cada %.2f s".format(live.periodMs / 1000) else "",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                rec.pids.mapNotNull { Pids.byId[it] }.forEach { d ->
                    val v = live.values[d.pid]
                    Column(Modifier.width(96.dp)) {
                        Text(d.shortName, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        Text((v?.let { d.format(it) } ?: "--") + " " + d.unit, fontWeight = FontWeight.Medium, maxLines = 1)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onMark, modifier = Modifier.weight(1f).height(52.dp)) {
                    Icon(Icons.Default.Flag, null); Spacer(Modifier.width(6.dp))
                    Text(if (rec.marks == 0) "Marcar evento" else "Marcar (${rec.marks})")
                }
                Button(
                    onClick = onStop,
                    modifier = Modifier.weight(1f).height(52.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Bad),
                ) {
                    Icon(Icons.Default.Stop, null); Spacer(Modifier.width(6.dp)); Text("Detener")
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "Puedes apagar la pantalla o cambiar de pestaña: la grabación sigue. Toca \"Marcar evento\" justo cuando " +
                    "notes la falla (tirón, ruido, pérdida de potencia) para encontrar ese momento en el archivo.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun RecordingCard(r: RecordingInfo, busy: Boolean, onShare: () -> Unit, onSave: () -> Unit, onDelete: () -> Unit) {
    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Column(Modifier.padding(start = 14.dp, top = 12.dp, end = 6.dp, bottom = 4.dp)) {
            Text(r.title, fontWeight = FontWeight.Bold)
            Text(
                listOfNotNull(r.durationS?.let { "Duración ${formatDuration(it)}" }, formatSize(r.sizeBytes)).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            r.note?.let { Text(it, style = MaterialTheme.typography.bodySmall, fontStyle = FontStyle.Italic) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onShare, enabled = !busy) {
                    Icon(Icons.AutoMirrored.Filled.Send, null); Spacer(Modifier.width(4.dp)); Text("Enviar")
                }
                TextButton(onClick = onSave, enabled = !busy) {
                    Icon(Icons.Default.Download, null); Spacer(Modifier.width(4.dp)); Text("Guardar")
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onDelete, enabled = !busy) { Icon(Icons.Default.Delete, "Eliminar") }
            }
        }
    }
}

@Composable
private fun Option(icon: ImageVector, title: String, subtitle: String?, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title, fontWeight = FontWeight.Medium) },
        supportingContent = subtitle?.let { { Text(it, style = MaterialTheme.typography.bodySmall) } },
        leadingContent = { Icon(icon, null, tint = MaterialTheme.colorScheme.primary) },
        colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    )
}

@Composable
private fun SendDialog(onDismiss: () -> Unit, onPick: (ShareTarget) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Enviar registro") },
        text = {
            Column {
                Option(Icons.AutoMirrored.Filled.Chat, "WhatsApp", "Se adjunta el archivo CSV") { onPick(ShareTarget.WHATSAPP) }
                Option(Icons.Default.Email, "Mail", "Gmail, Outlook u otra app de correo") { onPick(ShareTarget.EMAIL) }
                Option(Icons.AutoMirrored.Filled.Send, "Otras apps", "Drive, Telegram, Bluetooth…") { onPick(ShareTarget.OTHER) }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

@Composable
private fun SaveDialog(count: Int, onDismiss: () -> Unit, onStorage: (StorageTarget) -> Unit, onChooser: () -> Unit) {
    val ctx = LocalContext.current
    // Se vuelve a buscar cada 2 s: si conectas el pendrive con el diálogo abierto, aparece solo
    var targets by remember { mutableStateOf(storageTargets(ctx)) }
    LaunchedEffect(Unit) { while (true) { delay(2000); targets = storageTargets(ctx) } }
    val removable = targets.filter { it.removable }
    val internal = targets.filterNot { it.removable }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (count == 1) "Guardar registro" else "Guardar $count registros") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                removable.forEach { t ->
                    Option(Icons.Default.Usb, t.label, "Carpeta ${t.folderHint}") { onStorage(t) }
                }
                if (removable.isEmpty()) {
                    Text(
                        "No se detecta ninguna memoria USB. Conéctala (en el teléfono, con un adaptador OTG) y " +
                            "aparecerá aquí. Si no aparece, usa \"Elegir ubicación\": ahí también se ven los pendrives.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
                internal.forEach { t ->
                    Option(Icons.Default.PhoneAndroid, t.label, "Carpeta ${t.folderHint}") { onStorage(t) }
                }
                Option(
                    Icons.Default.FolderOpen,
                    "Elegir ubicación…",
                    if (count == 1) "Pendrive, teléfono, Drive u otra carpeta" else "Elige la carpeta (p. ej. el pendrive)",
                    onChooser,
                )
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}
