package com.genesis.app.agent

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.genesis.automation.ui.MediaKind
import com.genesis.automation.ui.ShareSpec
import java.io.File

/**
 * The phone's newest pictures, screenshots and videos (Android's media library, read-only), copied
 * into GENESIS's outbox so WhatsApp gets them through our FileProvider; and the official share
 * Intent that opens one WhatsApp chat with the files ready.
 */
object MediaFiles {

    /** WhatsApp's own limit for one file shared from another app. */
    const val MAX_BYTES = 100L * 1024 * 1024

    /** What Android asks the person for. Android 14+ also offers "selected photos only". */
    fun permissions(): Array<String> = when {
        Build.VERSION.SDK_INT >= 34 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
        else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    private fun granted(c: Context, p: String) = c.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    fun hasAccess(c: Context, kind: MediaKind): Boolean = when {
        Build.VERSION.SDK_INT >= 33 -> granted(c, if (kind == MediaKind.VIDEO) Manifest.permission.READ_MEDIA_VIDEO else Manifest.permission.READ_MEDIA_IMAGES) ||
            (Build.VERSION.SDK_INT >= 34 && granted(c, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED))
        else -> granted(c, Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    /** Only some photos allowed (Android 14+ "select photos"): the newest may be missing. */
    fun partialOnly(c: Context): Boolean = Build.VERSION.SDK_INT >= 34 &&
        !granted(c, Manifest.permission.READ_MEDIA_IMAGES) && granted(c, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)

    data class Found(val uri: Uri, val mime: String, val name: String, val size: Long)

    /**
     * The newest [count] items of [kind], newest first. A "photo" is first looked for in the camera
     * folder (DCIM); if there is none, any picture that is not a screenshot.
     */
    fun latest(c: Context, kind: MediaKind, count: Int): List<Found> {
        val video = kind == MediaKind.VIDEO
        val base = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val pathCol = if (Build.VERSION.SDK_INT >= 29) MediaStore.MediaColumns.RELATIVE_PATH else MediaStore.MediaColumns.DATA
        fun query(where: String?, args: Array<String>?): List<Found> {
            val out = mutableListOf<Found>()
            c.contentResolver.query(
                base,
                arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.MIME_TYPE, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.SIZE),
                where, args, "${MediaStore.MediaColumns.DATE_ADDED} DESC",
            )?.use { cur ->
                while (cur.moveToNext() && out.size < count) {
                    val id = cur.getLong(0)
                    val size = cur.getLong(3)
                    if (size <= 0L || size > MAX_BYTES) continue
                    out += Found(ContentUris.withAppendedId(base, id), cur.getString(1) ?: if (video) "video/mp4" else "image/jpeg",
                        cur.getString(2) ?: "file-$id", size)
                }
            }
            return out
        }
        val shot = "%Screenshot%"
        return when (kind) {
            MediaKind.SCREENSHOT -> query("$pathCol LIKE ?", arrayOf(shot))
            MediaKind.PHOTO -> query("$pathCol LIKE ? AND $pathCol NOT LIKE ?", arrayOf("%DCIM/%", shot))
                .ifEmpty { query("$pathCol NOT LIKE ?", arrayOf(shot)) }
            MediaKind.VIDEO -> query(null, null)
        }
    }

    private fun outbox(c: Context, clear: Boolean) = File(c.filesDir, "outbox").apply {
        mkdirs()
        if (clear) listFiles()?.forEach { it.delete() }
    }

    /** Copies [uri] into the outbox (cleared first when [clear]); null when it cannot be read. */
    fun copy(c: Context, uri: Uri, name: String, mime: String?, clear: Boolean): Agent.Attachment? {
        val cr = c.contentResolver
        val dir = outbox(c, clear)
        val safe = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(80).ifBlank { "file" }
        // Two files with the same name in one send must not overwrite each other.
        var out = File(dir, safe)
        var n = 1
        while (out.exists()) out = File(dir, "${n++}-$safe")
        val ok = runCatching { cr.openInputStream(uri)?.use { i -> out.outputStream().use { o -> i.copyTo(o) } } != null }.getOrDefault(false)
        if (!ok || out.length() == 0L || out.length() > MAX_BYTES) { out.delete(); return null }
        val shared = FileProvider.getUriForFile(c, "${c.packageName}.files", out)
        return Agent.Attachment(shared.toString(), mime ?: cr.getType(uri) ?: "application/octet-stream", out.name)
    }

    /** Saves bytes GENESIS made itself (a voice message) into the outbox, ready to share. */
    fun save(c: Context, bytes: ByteArray, name: String, mime: String): Agent.Attachment? {
        val out = File(outbox(c, clear = true), name)
        if (runCatching { out.writeBytes(bytes) }.isFailure || out.length() == 0L) return null
        val shared = FileProvider.getUriForFile(c, "${c.packageName}.files", out)
        return Agent.Attachment(shared.toString(), mime, out.name)
    }

    /** One type for several files: the exact type, else the shared family (image/any), else any type. */
    fun commonMime(mimes: List<String>): String {
        val d = mimes.distinct()
        if (d.size == 1) return d[0]
        val family = d.map { it.substringBefore('/') }.distinct()
        return if (family.size == 1) "${family[0]}/*" else "*/*"
    }

    /** Android's share to [pkg] with the file(s); for WhatsApp, the chat's number as "jid" opens that chat. */
    fun shareIntent(c: Context, pkg: String, s: ShareSpec): Intent {
        val uris = (listOf(s.uri) + s.more).map(Uri::parse)
        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).setType(s.mime).putExtra(Intent.EXTRA_STREAM, uris[0])
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).setType(s.mime).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        }
        intent.setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // Several files: the grant flag only covers the Intent's ClipData, so put them all there too.
        intent.clipData = android.content.ClipData.newRawUri("", uris[0]).apply { uris.drop(1).forEach { addItem(android.content.ClipData.Item(it)) } }
        s.jid?.let { intent.putExtra("jid", it) }
        s.caption?.takeIf { it.isNotBlank() }?.let { intent.putExtra(Intent.EXTRA_TEXT, it) }
        uris.forEach { runCatching { c.grantUriPermission(pkg, it, Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
        return intent
    }
}
