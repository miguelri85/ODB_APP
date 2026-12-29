package com.elmscanner.app.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private const val CSV = "text/csv"
private const val FOLDER = "ElmScanner"

/** A dónde se manda un registro con el menú "Enviar". */
enum class ShareTarget { WHATSAPP, EMAIL, OTHER }

/**
 * Abre la app elegida con el archivo adjunto. Nunca tira excepción: si no hay ninguna app que
 * pueda recibirlo (p. ej. WhatsApp no instalado o un equipo sin cliente de correo) devuelve el
 * mensaje a mostrar; si salió bien devuelve null.
 */
fun shareFile(ctx: Context, file: File, subject: String, body: String, target: ShareTarget = ShareTarget.OTHER): String? {
    val uri = try {
        FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
    } catch (e: Exception) {
        return "No se pudo preparar el archivo para enviarlo"
    }
    fun send() = Intent(Intent.ACTION_SEND).apply {
        type = CSV
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, subject)
        putExtra(Intent.EXTRA_TEXT, body)
        // ClipData hace que el permiso de lectura llegue también a través del selector
        clipData = ClipData.newRawUri(file.name, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    return when (target) {
        ShareTarget.WHATSAPP -> {
            val ok = listOf("com.whatsapp", "com.whatsapp.w4b").any { pkg ->
                startSafely(ctx, send().setPackage(pkg)) == null
            }
            if (ok) null else "WhatsApp no está instalado en este equipo"
        }
        ShareTarget.EMAIL -> {
            // El "selector" mailto: limita la lista a apps de correo (Gmail, Outlook…)
            val mail = send().apply { selector = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")) }
            startSafely(ctx, Intent.createChooser(mail, "Enviar por mail"))
                ?.let { "No hay ninguna app de correo configurada" }
        }
        ShareTarget.OTHER -> startSafely(ctx, Intent.createChooser(send(), "Enviar registro"))
    }
}

/** startActivity sin riesgo de cierre: devuelve el error a mostrar, o null si se abrió. */
fun startSafely(ctx: Context, intent: Intent): String? = try {
    if (ctx !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    ctx.startActivity(intent)
    null
} catch (e: ActivityNotFoundException) {
    "Este equipo no tiene ninguna app para hacer eso"
} catch (e: Exception) {
    "No se pudo abrir: ${e.message ?: e.javaClass.simpleName}"
}

/** Lanza un selector del sistema (crear documento, elegir carpeta) sin que un equipo sin él cierre la app. */
fun launchSafely(launch: () -> Unit): String? = try {
    launch()
    null
} catch (e: ActivityNotFoundException) {
    "Este equipo no tiene el selector de archivos de Android. Usa una de las memorias de la lista " +
        "o envía el archivo por WhatsApp o mail."
} catch (e: Exception) {
    "No se pudo abrir el selector de archivos: ${e.message ?: e.javaClass.simpleName}"
}

/** Copia el archivo al destino que eligió el usuario en el selector del sistema. */
suspend fun copyToUri(ctx: Context, file: File, dest: Uri): Boolean = withContext(Dispatchers.IO) {
    try {
        ctx.contentResolver.openOutputStream(dest, "w")?.use { out -> file.inputStream().use { it.copyTo(out) } } != null
    } catch (e: Exception) {
        false
    }
}

/** Copia varios archivos a una carpeta elegida con el selector (p. ej. la raíz de un pendrive). Devuelve cuántos copió. */
suspend fun copyToTree(ctx: Context, files: List<File>, tree: Uri): Int = withContext(Dispatchers.IO) {
    val parent = try {
        DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
    } catch (e: Exception) {
        return@withContext 0
    }
    files.count { f ->
        try {
            val doc = DocumentsContract.createDocument(ctx.contentResolver, parent, CSV, f.name) ?: return@count false
            ctx.contentResolver.openOutputStream(doc, "w")?.use { out -> f.inputStream().use { it.copyTo(out) } } != null
        } catch (e: Exception) {
            false
        }
    }
}

/**
 * Una memoria donde se puede guardar directo, sin pasar por el selector del sistema:
 * la memoria interna o una extraíble (pendrive USB, tarjeta SD).
 */
data class StorageTarget(
    val label: String,
    val removable: Boolean,
    /** Nombre del volumen en MediaStore (Android 10+). */
    val volume: String?,
    /** Carpeta propia de la app en ese volumen (Android 8–9, sin permisos). */
    val legacyDir: File?,
) {
    /** Dónde va a encontrar el archivo el usuario. */
    val folderHint: String
        get() = if (volume != null) "${Environment.DIRECTORY_DOWNLOADS}/$FOLDER" else "Android/data/…/files/$FOLDER"
}

/** Memorias montadas ahora mismo; las extraíbles (USB/SD) primero. */
fun storageTargets(ctx: Context): List<StorageTarget> = try {
    val sm = ctx.getSystemService(StorageManager::class.java)
    val list = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val names = MediaStore.getExternalVolumeNames(ctx)
        sm.storageVolumes.filter { it.state == Environment.MEDIA_MOUNTED }.mapNotNull { v ->
            val name = when {
                v.isPrimary -> MediaStore.VOLUME_EXTERNAL_PRIMARY
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> v.mediaStoreVolumeName
                else -> v.uuid?.lowercase()
            }
            if (name == null || name !in names) null
            else StorageTarget(describe(v.getDescription(ctx), v.isRemovable), v.isRemovable, name, null)
        }
    } else {
        // Android 8–9: sólo la carpeta de la app en cada memoria extraíble se puede escribir sin permisos
        ctx.getExternalFilesDirs(null).drop(1).filterNotNull().mapNotNull { dir ->
            val v = sm.getStorageVolume(dir) ?: return@mapNotNull null
            if (v.state != Environment.MEDIA_MOUNTED) null
            else StorageTarget(describe(v.getDescription(ctx), true), true, null, File(dir, FOLDER))
        }
    }
    list.sortedByDescending { it.removable }
} catch (e: Exception) {
    emptyList()
}

private fun describe(desc: String?, removable: Boolean): String = when {
    !removable -> "Memoria del teléfono"
    desc.isNullOrBlank() -> "Memoria USB / tarjeta SD"
    else -> desc
}

/** Guarda una copia de los archivos en la memoria indicada. Devuelve cuántos guardó. */
suspend fun saveToStorage(ctx: Context, files: List<File>, target: StorageTarget): Int = withContext(Dispatchers.IO) {
    files.count { f ->
        try {
            if (target.volume != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) saveMediaStore(ctx, f, target.volume)
            else target.legacyDir?.let { dir -> dir.mkdirs(); f.copyTo(File(dir, f.name), overwrite = true); true } ?: false
        } catch (e: Exception) {
            false
        }
    }
}

@androidx.annotation.RequiresApi(Build.VERSION_CODES.Q)
private fun saveMediaStore(ctx: Context, f: File, volume: String): Boolean {
    val resolver = ctx.contentResolver
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, f.name)
        put(MediaStore.MediaColumns.MIME_TYPE, CSV)
        put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$FOLDER")
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }
    val uri = resolver.insert(MediaStore.Downloads.getContentUri(volume), values) ?: return false
    return try {
        resolver.openOutputStream(uri, "w")?.use { out -> f.inputStream().use { it.copyTo(out) } } ?: error("sin salida")
        resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        true
    } catch (e: Exception) {
        resolver.delete(uri, null, null)
        false
    }
}

fun formatSize(bytes: Long): String = when {
    bytes >= 1_048_576 -> "%.1f MB".format(bytes / 1_048_576.0)
    bytes >= 1024 -> "%.0f KB".format(bytes / 1024.0)
    else -> "$bytes B"
}

fun formatDuration(seconds: Double): String {
    val s = seconds.toLong()
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, (s % 3600) / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}
