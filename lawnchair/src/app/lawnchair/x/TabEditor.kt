package app.lawnchair.x

import android.app.AlertDialog
import android.content.Context
import android.widget.EditText
import org.json.JSONArray
import org.json.JSONObject

object TabEditor {
    fun open(c: Context) {
        val names = Profiles.tabs(c).keys().asSequence().toList()
        val add = c.words("+ New tab", "+ Новая вкладка")
        AlertDialog.Builder(c, android.R.style.Theme_Material_Dialog_Alert).setTitle(c.words("App tabs", "Вкладки приложений"))
            .setItems((names + add).toTypedArray()) { _, index ->
                if (index < names.size) {
                    edit(c, names[index])
                } else {
                    val text = EditText(android.view.ContextThemeWrapper(c, android.R.style.Theme_Material_Dialog_Alert)).apply { setSingleLine() }
                    AlertDialog.Builder(c, android.R.style.Theme_Material_Dialog_Alert).setTitle(add).setView(text)
                        .setPositiveButton(android.R.string.ok) { _, _ ->
                            val name = text.text.toString().trim().take(40)
                            if (name.isNotEmpty()) edit(c, name)
                        }.show()
                }
            }.show()
    }

    private fun edit(c: Context, name: String) {
        val apps = Profiles.apps(c)
        val active = BooleanArray(apps.size) {
            Profiles.tabs(c).has(name) && Profiles.accepts(c, name, apps[it].component)
        }
        AlertDialog.Builder(c, android.R.style.Theme_Material_Dialog_Alert).setTitle(name)
            .setMultiChoiceItems(apps.map { it.label }.toTypedArray(), active) { _, i, checked -> active[i] = checked }
            .setPositiveButton(android.R.string.ok) { _, _ ->
                Profiles.change(c) { doc ->
                    val tabs = doc.optJSONObject("tabs") ?: JSONObject()
                    val chosen = apps.filterIndexed { idx, _ -> active[idx] }.map { it.key }
                    doc.put("tabs", tabs.put(name, JSONArray(chosen)))
                }
            }
            .setNeutralButton(c.words("Remove", "Удалить")) { _, _ ->
                Profiles.change(c) { it.optJSONObject("tabs")?.remove(name) }
            }
            .setNegativeButton(android.R.string.cancel, null).show()
    }
}
