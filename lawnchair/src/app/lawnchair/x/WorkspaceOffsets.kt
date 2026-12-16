package app.lawnchair.x

import android.app.ActivityOptions
import android.app.AlertDialog
import android.content.pm.LauncherApps
import android.hardware.display.DisplayManager
import android.os.Process
import android.view.Display
import android.view.View
import android.widget.Toast
import com.android.launcher3.Launcher
import com.android.launcher3.LauncherSettings.Favorites
import com.android.launcher3.ShortcutAndWidgetContainer
import com.android.launcher3.model.data.ItemInfo
import org.json.JSONObject

/**
 * Keep the Launcher3 database, reorder logic and accessibility IDs in whole cells.
 * Only apply a half-cell offset to the actual child layout, including its hit area.
 */
object WorkspaceOffsets {
    private fun items(parent: ShortcutAndWidgetContainer) =
        (0 until parent.childCount).mapNotNull { parent.getChildAt(it).tag as? ItemInfo }
            .filter { it.container == Favorites.CONTAINER_DESKTOP && it.id >= 0 }

    private fun rect(info: ItemInfo, offset: Int) = HalfGrid(
        info.cellX * 2 + offset % 3 - 1, info.cellY * 2 + offset / 3 - 1,
        info.spanX * 2, info.spanY * 2,
    )

    private fun offset(doc: JSONObject?, info: ItemInfo): Int =
        doc?.optInt(info.id.toString(), 4)?.takeIf { it in 0..8 } ?: 4

    @JvmStatic
    fun resolve(child: View, columns: Int, rows: Int): Int {
        val info = child.tag as? ItemInfo ?: return 4
        if (info.container != Favorites.CONTAINER_DESKTOP || info.id < 0) return 4
        val doc = Profiles.read(child.context).optJSONObject("offsets") ?: return 4
        val value = offset(doc, info)
        if (value == 4) return 4
        val box = rect(info, value)
        if (!box.fits(columns, rows)) return 4
        // New neighbours after a normal drop take priority over a stored adjustment.
        val parent = child.parent as? ShortcutAndWidgetContainer ?: return 4
        for (other in items(parent)) {
            if (other.id == info.id) continue
            if (box.intersects(rect(other, 4)) || box.intersects(rect(other, offset(doc, other)))) return 4
        }
        return value
    }

    fun open(home: Launcher) {
        val page = home.workspace.getPageAt(home.workspace.currentPage) as? com.android.launcher3.CellLayout ?: return
        val parent = page.shortcutsAndWidgets
        val list = items(parent)
        val titles = list.map {
            val label = it.title?.toString()?.takeIf(String::isNotBlank) ?: home.words("Widget", "Виджет")
            "${it.cellX + 1} × ${it.cellY + 1}   ·   $label"
        }
        if (list.isEmpty()) {
            Toast.makeText(home, home.words("Page is empty", "Страница пуста"), Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(home, android.R.style.Theme_Material_Dialog_Alert).setTitle(home.words("Current page", "Текущая страница"))
            .setItems(titles.toTypedArray()) { _, i ->
                val info = list[i]
                val choices = mutableListOf("↖ ½", "↑ ½", "↗ ½", "← ½", home.words("Reset", "Сбросить"), "→ ½", "↙ ½", "↓ ½", "↘ ½")
                val component = info.targetComponent
                val displays = home.getSystemService(DisplayManager::class.java).displays.filter {
                    it.displayId != Display.DEFAULT_DISPLAY && it.isValid && it.state != Display.STATE_OFF &&
                        info.user == Process.myUserHandle() && info.itemType == Favorites.ITEM_TYPE_APPLICATION && component != null
                }
                for (display in displays) choices.add(home.words("Open on ", "Открыть на экране ") + display.name)
                AlertDialog.Builder(home, android.R.style.Theme_Material_Dialog_Alert).setTitle(titles[i]).setItems(choices.toTypedArray()) { _, which ->
                    if (which >= 9 && component != null) {
                        val target = displays[which - 9].displayId
                        try {
                            val opts = ActivityOptions.makeBasic().setLaunchDisplayId(target).toBundle()
                            home.getSystemService(LauncherApps::class.java).startMainActivity(component, info.user, null, opts)
                        } catch (_: RuntimeException) {
                            Toast.makeText(home, home.words("Display unavailable", "Экран недоступен"), Toast.LENGTH_SHORT).show()
                        }
                    } else {
                        val box = rect(info, which)
                        val doc = Profiles.read(home).optJSONObject("offsets")
                        if (which != 4 && (!box.fits(page.countX, page.countY) || items(parent).any {
                                it.id != info.id && (box.intersects(rect(it, 4)) || box.intersects(rect(it, offset(doc, it))))
                            })
                        ) {
                            Toast.makeText(home, home.words("Not enough space", "Недостаточно места"), Toast.LENGTH_SHORT).show()
                        } else {
                            Profiles.change(home) { state ->
                                val next = state.optJSONObject("offsets") ?: JSONObject()
                                if (which == 4) next.remove(info.id.toString()) else next.put(info.id.toString(), which)
                                state.put("offsets", next)
                            }
                            parent.requestLayout()
                        }
                    }
                }.show()
            }.show()
    }
}
