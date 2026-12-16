package app.lawnchair.x

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.os.Process
import app.lawnchair.gestures.config.GestureHandlerConfig as Action
import app.lawnchair.gestures.handlers.OpenAppTarget
import app.lawnchair.gestures.type.GestureType
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import com.android.launcher3.util.ComponentKey
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.w3c.dom.Element

/** Read optional extensions from a Nova export. No backed-up intent is executed here. */
class NovaExtras(private val context: Context, private val columns: Int) {
    val offsets = JSONObject()
    val tabs = linkedMapOf<String, MutableSet<String>>()
    val hidden = mutableSetOf<String>()
    private val gestures = mutableMapOf<String, Action>()
    private val icons = mutableMapOf<Pair<ComponentKey, GestureType>, Action>()
    private val dock = mutableSetOf<Int>()
    private val installed by lazy { Profiles.apps(context, includeHidden = true).associateBy { it.component } }
    var pages = 1
        private set
    var unsupported = 0
        private set

    private fun key(c: ComponentName) = ComponentKey(c, Process.myUserHandle())

    private fun component(value: String): ComponentName? {
        val raw = value.trim().substringBefore("#0").removeSuffix(":0")
        if (raw.contains("#Intent;")) {
            return runCatching { Intent.parseUri(value, 0).component }.getOrNull()
        }
        val flattened = raw.substringBefore(';')
        return ComponentName.unflattenFromString(flattened)
            ?: installed.keys.firstOrNull { it.packageName == flattened }
    }

    private fun action(value: String): Action? {
        val target = component(value)
        if (target != null && target.packageName != "com.teslacoilsw.launcher") {
            val app = installed[target] ?: return null
            return Action.OpenApp(app.label, OpenAppTarget.App(key(target)))
        }
        return when (Transfer.token(value)) {
            "APP_DRAWER", "DRAWER", "ALL_APPS" -> Action.OpenAppDrawer
            "APP_SEARCH", "DRAWER_SEARCH" -> Action.OpenAppSearch
            "EXPAND_STATUS_BAR" -> Action.OpenNotifications
            "EXPAND_STATUS_SETTINGS_BAR" -> Action.OpenQuickSettings
            "SHOW_RECENT_APPS" -> Action.Recents
            "SCREEN_OFF" -> Action.Sleep
            "SEARCH" -> Action.OpenSearch
            "NONE" -> Action.NoOp
            else -> null
        }
    }

    private val known = setOf(
        "double_tap", "swipe_up", "swipe_down", "swipe_two_up", "swipe_two_down",
        "swipe_up_two", "swipe_down_two", "pinch_in", "pinch_out", "home_button",
    )

    fun scan(root: Element, file: File) {
        val nodes = root.childNodes
        for (i in 0 until nodes.length) {
            val node = nodes.item(i) as? Element ?: continue
            val name = node.getAttribute("name").lowercase()
            val value = node.getAttribute("value").ifEmpty { node.textContent.orEmpty() }
            when {
                name == "dock_pages_count" -> pages = value.toIntOrNull()?.coerceIn(1, 5) ?: 1
                name.removePrefix("gesture_") in known && name.startsWith("gesture_") -> {
                    val config = action(value)
                    if (config != null) gestures[name.removePrefix("gesture_")] = config else unsupported++
                }
                name in setOf("hidden_apps", "drawer_hidden_apps", "hide_apps") -> {
                    if (node.tagName == "set") {
                        val entries = node.getElementsByTagName("string")
                        for (j in 0 until entries.length) hide(entries.item(j).textContent.orEmpty())
                    } else {
                        value.split(',', '|', '\n').forEach(::hide)
                    }
                }
            }
        }
        SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            val groups = mutableMapOf<Int, String>()
            val names = mutableSetOf<String>()
            db.rawQuery("SELECT name FROM sqlite_master WHERE type='table'", null).use {
                while (it.moveToNext()) names += it.getString(0)
            }
            val groupTable = listOf("drawer_groups", "drawer_group").firstOrNull { it in names }
            if (groupTable != null) {
                val cols = db.rawQuery("SELECT * FROM $groupTable LIMIT 0", null).use { it.columnNames.toSet() }
                if ("_id" in cols && "title" in cols) {
                    val order = if ("tabOrder" in cols) "tabOrder" else "_id"
                    db.rawQuery("SELECT * FROM $groupTable ORDER BY $order LIMIT 100", null).use { cur ->
                        while (cur.moveToNext()) {
                            val label = cur.getString(cur.getColumnIndexOrThrow("title"))?.trim()?.take(40).orEmpty()
                            if (label.isEmpty()) continue
                            val id = cur.getInt(cur.getColumnIndexOrThrow("_id"))
                            groups[id] = label
                        }
                    }
                }
            }
            if ("appgroups" in names) {
                db.rawQuery("SELECT * FROM appgroups LIMIT 10000", null).use { cur ->
                    val group = cur.getColumnIndex("groupId")
                    val field = cur.getColumnIndex("component")
                    if (group >= 0 && field >= 0) while (cur.moveToNext()) {
                        val name = groups[cur.getInt(group)] ?: continue
                        val target = component(cur.getString(field).orEmpty()) ?: continue
                        tabs.getOrPut(name, ::linkedSetOf).add(target.flattenToString())
                    }
                }
            }
            if ("allapps" in names) {
                db.rawQuery("SELECT * FROM allapps LIMIT 10000", null).use { cur ->
                    val field = cur.getColumnIndex("componentName")
                    val hide = cur.getColumnIndex("hidden")
                    val flags = cur.getColumnIndex("flags")
                    if (field >= 0) while (cur.moveToNext()) {
                        if (hide >= 0 && cur.getInt(hide) == 1) hide(cur.getString(field).orEmpty())
                        else if (hide < 0 && flags >= 0 && cur.getInt(flags) != 0) unsupported++
                    }
                }
            }
            db.rawQuery("SELECT * FROM favorites LIMIT 20000", null).use { cur ->
                val up = cur.getColumnIndex("flingUpIntent")
                val down = cur.getColumnIndex("flingDownIntent")
                while (cur.moveToNext()) {
                    val container = cur.getInt(cur.getColumnIndexOrThrow("container"))
                    val x = cur.getDouble(cur.getColumnIndexOrThrow("cellX"))
                    val y = cur.getDouble(cur.getColumnIndexOrThrow("cellY"))
                    val screen = cur.getInt(cur.getColumnIndexOrThrow("screen"))
                    if (container == -100) {
                        val offset = Transfer.offset(x, y)
                        if (offset != 4) offsets.put(cur.getInt(cur.getColumnIndexOrThrow("_id")).toString(), offset)
                    }
                    if (container == -101) {
                        val rank = Transfer.dockRank(screen, x.toInt(), columns)
                        if (rank == null || !dock.add(rank)) unsupported++
                        else pages = maxOf(pages, rank / columns + 1)
                    }
                    if (up < 0 && down < 0) continue
                    val target = component(cur.getString(cur.getColumnIndexOrThrow("intent")).orEmpty()) ?: continue
                    for ((pos, direction) in listOf(up to GestureType.SWIPE_UP, down to GestureType.SWIPE_DOWN)) {
                        if (pos < 0 || cur.isNull(pos)) continue
                        val value = cur.getString(pos).orEmpty()
                        if (value.isBlank()) continue
                        val config = action(value)
                        if (config != null && target in installed) icons[key(target) to direction] = config else unsupported++
                    }
                }
            }
        }
    }

    private fun hide(value: String) {
        component(value)?.let { hidden.add(key(it).toString()) }
    }

    val gestureCount get() = gestures.size + icons.size

    suspend fun apply() {
        val prefs = PreferenceManager2.getInstance(context)
        if (hidden.isNotEmpty()) prefs.hiddenApps.set(prefs.hiddenApps.firstCached() + hidden)
        for ((key, gesture) in gestures) {
            when (key) {
                "double_tap" -> prefs.doubleTapGestureHandler.set(gesture)
                "swipe_up" -> prefs.swipeUpGestureHandler.set(gesture)
                "swipe_down" -> prefs.swipeDownGestureHandler.set(gesture)
                "swipe_two_up", "swipe_up_two" -> prefs.twoFingerSwipeUpGestureHandler.set(gesture)
                "swipe_two_down", "swipe_down_two" -> prefs.twoFingerSwipeDownGestureHandler.set(gesture)
                "pinch_in" -> prefs.pinchInHandler.set(gesture)
                "pinch_out" -> prefs.pinchOutHandler.set(gesture)
                "home_button" -> prefs.homePressGestureHandler.set(gesture)
            }
        }
        for ((entry, gesture) in icons) prefs.setGestureForApp(entry.first, entry.second, gesture)
        Profiles.change(context) { doc ->
            val merged = doc.optJSONObject("tabs") ?: JSONObject()
            tabs.forEach { (name, keys) -> merged.put(name, JSONArray(keys.toList())) }
            doc.put("tabs", merged).put("offsets", offsets)
        }
    }
}
