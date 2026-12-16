package app.lawnchair.x

import android.content.ComponentName
import android.content.Context
import android.content.pm.LauncherApps
import android.os.Process
import android.util.AtomicFile
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import com.android.launcher3.util.ComponentKey
import java.io.File
import java.util.concurrent.CopyOnWriteArraySet
import org.json.JSONArray
import org.json.JSONObject

/** The rear workspace is addressed by role. Android can renumber displays at boot. */
object Profiles {
    const val FILE = "lawnchairx-v1.json"
    const val WALL = "lawnchairx-rear.jpg"
    private var data: JSONObject? = null
    val observers = CopyOnWriteArraySet<() -> Unit>()
    var filter = ""
        private set

    fun file(context: Context) = File(context.filesDir, FILE)

    @Synchronized
    fun read(context: Context): JSONObject {
        data?.let { return it }
        val value = runCatching {
            val f = file(context)
            require(f.length() in 1..2_000_000)
            JSONObject(String(AtomicFile(f).readFully(), Charsets.UTF_8))
                .also { require(it.optInt("version") == 1) }
        }.getOrNull() ?: JSONObject().put("version", 1)
        data = value
        return value
    }

    @Synchronized
    fun change(context: Context, block: (JSONObject) -> Unit) {
        val copy = JSONObject(read(context).toString())
        block(copy)
        val out = AtomicFile(file(context))
        val bytes = copy.toString().toByteArray()
        require(bytes.size <= 2_000_000)
        val stream = out.startWrite()
        try {
            stream.write(bytes)
            out.finishWrite(stream)
        } catch (e: Exception) {
            out.failWrite(stream)
            throw e
        }
        data = copy
        if (!tabs(context).has(filter)) filter = ""
        announce()
    }

    fun select(name: String) {
        filter = name
        announce()
    }

    private fun announce() {
        android.os.Handler(android.os.Looper.getMainLooper()).post { observers.forEach { it() } }
    }

    fun tabs(c: Context) = read(c).optJSONObject("tabs") ?: JSONObject()

    fun accepts(c: Context, name: String, component: ComponentName?): Boolean {
        if (name.isBlank()) return true
        if (component == null) return false
        val entries = tabs(c).optJSONArray(name) ?: return true
        val key = component.flattenToString()
        return (0 until entries.length()).any {
            val entry = entries.optString(it)
            entry == key || entry == component.packageName
        }
    }

    fun apps(c: Context, includeHidden: Boolean = false): List<Choice> {
        val user = Process.myUserHandle()
        val excluded = PreferenceManager2.getInstance(c).hiddenApps.firstCached()
        return c.getSystemService(LauncherApps::class.java).getActivityList(null, user)
            .filter { includeHidden || ComponentKey(it.componentName, user).toString() !in excluded }
            .map { Choice(it.label.toString(), it.componentName) }.sortedBy { it.label.lowercase() }
    }

    data class Choice(val label: String, val component: ComponentName) {
        val key get() = component.flattenToString()
    }

    fun pins(c: Context): List<JSONObject> {
        val items = read(c).optJSONArray("rear") ?: return emptyList()
        return (0 until items.length().coerceAtMost(100)).mapNotNull { items.optJSONObject(it) }
    }

    fun replacePins(c: Context, items: List<JSONObject>) {
        change(c) { it.put("rear", JSONArray(items)) }
    }

    fun columns(c: Context) = read(c).optInt("columns", 6).coerceIn(2, 10)
    fun rows(c: Context) = read(c).optInt("rows", 3).coerceIn(1, 6)

    fun place(c: Context, item: JSONObject): Boolean {
        val old = pins(c)
        val w = columns(c) * 2
        val h = rows(c) * 2
        val sizeX = item.optInt("w", 2)
        val sizeY = item.optInt("h", 2)
        for (y in 0..h - sizeY) {
            for (x in 0..w - sizeX) {
                val box = HalfGrid(x, y, sizeX, sizeY)
                if (old.none { box.intersects(bounds(it)) }) {
                    replacePins(c, old + item.put("x", x).put("y", y))
                    return true
                }
            }
        }
        return false
    }

    fun bounds(item: JSONObject) = HalfGrid(
        item.optInt("x").coerceIn(0, 20),
        item.optInt("y").coerceIn(0, 12),
        item.optInt("w", 2).coerceIn(1, 20),
        item.optInt("h", 2).coerceIn(1, 12),
    )
}
