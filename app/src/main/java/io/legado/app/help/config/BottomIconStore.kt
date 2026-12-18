package io.legado.app.help.config

import android.content.Context
import android.graphics.*
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.StateListDrawable
import android.net.Uri
import android.util.AtomicFile
import android.util.LruCache
import io.legado.app.utils.SvgUtils
import java.io.*
import java.util.UUID
import java.util.zip.*
import org.json.JSONObject

internal object BottomIconStore {
    val home = listOf("home", "bookshelf", "discovery", "rss", "my")
    private val keys = home.flatMap { listOf(it + "_normal", it + "_selected") } +
        ReadBottomTool.entries.map { "read_" + it.key }
    private val cache = LruCache<String, Bitmap>(40)
    private val missing = LruCache<String, Boolean>(96)
    private fun prefs(c: Context) = c.getSharedPreferences("bottom_icons", Context.MODE_PRIVATE)
    fun active(c: Context) = prefs(c).getString("active", null) ?: "default"
    fun packs(c: Context): Map<String, String> = mapOf("default" to "我的图标") +
        prefs(c).all.filterKeys { it.startsWith("pack_") }.mapKeys { it.key.removePrefix("pack_") }
            .mapValues { it.value.toString() }
    fun select(c: Context, id: String) {
        require(id in packs(c))
        prefs(c).edit().putString("active", id).apply()
    }

    private fun dir(c: Context, id: String): File {
        require(id == "default" || id == UUID.fromString(id).toString())
        return File(c.filesDir, "bottom-icons/$id")
    }

    fun delete(c: Context, id: String) {
        require(id != "default" && id in packs(c))
        val editor = prefs(c).edit().remove("pack_$id")
        if (active(c) == id) editor.remove("active")
        check(editor.commit())
        dir(c, id).deleteRecursively()
        cache.evictAll()
        missing.evictAll()
    }

    fun slot(night: Boolean, key: String) = (if (night) "night/" else "day/") + key + ".png"
    private val slots = keys.flatMap { listOf(slot(false, it), slot(true, it)) }.toSet()
    fun bitmap(c: Context, slot: String): Bitmap? {
        val f = File(dir(c, active(c)), slot)
        cache.get(f.path)?.let { return it }
        if (missing.get(f.path) == true) return null
        if (!f.exists() && !File(f.path + ".bak").exists()) {
            missing.put(f.path, true)
            return null
        }
        return runCatching { AtomicFile(f).openRead().use { BitmapFactory.decodeStream(it) } }
            .getOrNull()?.also { cache.put(f.path, it) }
    }

    fun navigation(c: Context, key: String, night: Boolean, fallback: () -> Drawable?): Drawable? {
        val normal = bitmap(c, slot(night, key + "_normal"))
        val selected = bitmap(c, slot(night, key + "_selected")) ?: normal ?: return null
        val on = BitmapDrawable(c.resources, selected)
        val off = normal?.let { BitmapDrawable(c.resources, it) } ?: fallback() ?: on
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_checked), on)
            addState(intArrayOf(android.R.attr.state_selected), on)
            addState(intArrayOf(), off)
        }
    }

    private fun readBounded(input: InputStream, max: Int): ByteArray {
        val buf = ByteArray(8192)
        val out = ByteArrayOutputStream()
        while (true) {
            val count = input.read(buf)
            if (count < 0) break
            require(out.size() + count <= max) { "图标或图标包过大" }
            out.write(buf, 0, count)
        }
        return out.toByteArray()
    }

    private fun convert(bytes: ByteArray): Bitmap {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        val bitmap = if (opts.outWidth > 0 && opts.outHeight > 0) {
            opts.inJustDecodeBounds = false
            while (maxOf(opts.outWidth, opts.outHeight) / opts.inSampleSize.coerceAtLeast(1) > 384)
                opts.inSampleSize = opts.inSampleSize.coerceAtLeast(1) * 2
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        } else {
            require(bytes.size <= 1024 * 1024 && String(bytes, Charsets.UTF_8).contains("<svg", true)) { "无法识别图标" }
            SvgUtils.createBitmap(bytes.inputStream(), 192, 192)
        }
        requireNotNull(bitmap) { "图标解码失败" }
        val output = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888)
        val matrix = Matrix()
        matrix.setRectToRect(RectF(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat()),
            RectF(0f, 0f, 192f, 192f), Matrix.ScaleToFit.CENTER)
        Canvas(output).drawBitmap(bitmap, matrix, Paint(Paint.FILTER_BITMAP_FLAG))
        return output
    }

    private fun write(c: Context, id: String, slot: String, bytes: ByteArray?) {
        require(slot in slots)
        val file = File(dir(c, id), slot)
        val atomic = AtomicFile(file)
        if (bytes == null) atomic.delete() else {
            val image = convert(bytes)
            file.parentFile?.mkdirs()
            val stream = atomic.startWrite()
            try {
                check(image.compress(Bitmap.CompressFormat.PNG, 100, stream))
                atomic.finishWrite(stream)
            } catch (e: Throwable) {
                atomic.failWrite(stream)
                throw e
            }
        }
        cache.remove(file.path)
        missing.remove(file.path)
    }

    fun replace(c: Context, slot: String, uri: Uri?) {
        val bytes = uri?.let { requireNotNull(c.contentResolver.openInputStream(it)).use { input ->
            readBounded(input, 8 * 1024 * 1024)
        } }
        write(c, active(c), slot, bytes)
    }

    fun export(c: Context, uri: Uri) {
        val folder = dir(c, active(c))
        val files = slots.filter { File(folder, it).isFile }
        require(files.isNotEmpty()) { "当前图标包为空" }
        ZipOutputStream(requireNotNull(c.contentResolver.openOutputStream(uri, "wt")).buffered()).use { zip ->
            zip.putNextEntry(ZipEntry("ng-icons.json"))
            zip.write(JSONObject().put("name", packs(c)[active(c)]).put("version", 1).toString().toByteArray())
            zip.closeEntry()
            files.forEach {
                zip.putNextEntry(ZipEntry(it))
                File(folder, it).inputStream().use { input -> input.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    private val aliases = mapOf(
        "bookshelf" to listOf("bookshelf","bookcase","shelf","books","book"),
        "discovery" to listOf("feature","discovery","explore","find","home"),
        "rss" to listOf("notes","rss","subscribe","subscription","feed"),
        "my" to listOf("settings","my","mine","profile","user","config")
    )

    internal fun externalKey(name: String): String? {
        val stem = name.substringAfterLast('/').substringBeforeLast('.').lowercase()
            .filter { it.isLetterOrDigit() }
        if (stem.contains("background") || stem.contains("preview") || stem.contains("search")) return null
        val key = aliases.entries.firstOrNull { (_, names) -> names.any { stem.contains(it) } }?.key ?: return null
        val selected = listOf("selected","active","checked","filled","fill","focus","on","current","select")
            .any { stem.endsWith(it) } && !stem.endsWith("unselected") && !stem.endsWith("inactive") && !stem.endsWith("subscription")
        return key + if (selected) "_selected" else "_normal"
    }

    fun create(c: Context, name: String, uri: Uri?, night: Boolean): Int {
        val id = UUID.randomUUID().toString()
        var title = name.trim()
        var count = 0
        try {
            if (uri != null) {
                val input = requireNotNull(c.contentResolver.openInputStream(uri))
                val files = linkedMapOf<String, ByteArray>()
                input.buffered().use { buf ->
                    buf.mark(8)
                    val red = buf.read() == 82 && buf.read() == 69 && buf.read() == 68
                    if (red) buf.read() else buf.reset()
                    ZipInputStream(buf).use { zip ->
                        var left = 24 * 1024 * 1024
                        var entries = 0
                        while (true) {
                            val entry = zip.nextEntry ?: break
                            require(++entries <= 256) { "图标包文件数量过多" }
                            val bytes = readBounded(zip, minOf(left, 8 * 1024 * 1024))
                            left -= bytes.size
                            if (!entry.isDirectory) files[entry.name.replace('\\', '/')] = bytes
                        }
                    }
                }
                val native = files.containsKey("ng-icons.json")
                val meta = files.entries.firstOrNull { it.key.substringAfterLast('/') in
                    setOf("ng-icons.json", "navigation.json", "reeden_bottom_navbar_pack.json", "meta.json") }
                    ?.let { runCatching { JSONObject(String(it.value, Charsets.UTF_8)) }.getOrNull() }
                title = meta?.optString("name").orEmpty().ifBlank { "导入图标包" }
                val links = meta?.optJSONObject("icons")
                val mapped = linkedMapOf<String, ByteArray>()
                for ((path, bytes) in files) {
                    if (native) {
                        if (path in slots) mapped[path] = bytes
                        continue
                    }
                    if (path.substringAfterLast('.').lowercase() !in setOf("png","jpeg","jpg","svg","webp","ico","bmp")) continue
                    val file = path.substringAfterLast('/')
                    val explicit = keys.firstOrNull { links?.optString(it)?.substringAfterLast('/') == file }
                    val key = explicit ?: externalKey(file) ?: continue
                    val target = slot(night, key)
                    if (explicit != null || target !in mapped) mapped[target] = bytes
                }
                for ((target, bytes) in mapped) {
                    write(c, id, target, bytes)
                    count++
                }
                require(count > 0) { "没有找到可用的底栏图标" }
            }
            require(title.isNotBlank())
            val taken = packs(c).values
            val base = title.take(48)
            var display = base
            var suffix = 2
            while (display in taken) display = "$base (${suffix++})"
            check(prefs(c).edit().putString("pack_$id", display).putString("active", id).commit())
            return count
        } catch (e: Throwable) {
            dir(c, id).deleteRecursively()
            throw e
        }
    }
}
