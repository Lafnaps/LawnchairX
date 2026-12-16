package app.lawnchair.x

import android.app.Activity
import android.app.ActivityOptions
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.view.Display
import android.widget.Toast

/**
 * Stock Quickstep can hard-code its own SECONDARY_HOME even when another HOME holds the role.
 * Provide a normal user-initiated entry point. Never replace Quickstep or poll the foreground.
 */
class RearEntry : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val displays = getSystemService(DisplayManager::class.java).displays.filter {
            it.displayId != Display.DEFAULT_DISPLAY && it.isValid && it.state != Display.STATE_OFF
        }
        when (displays.size) {
            0 -> {
                Toast.makeText(this, words("Turn on the second display", "Включите второй дисплей"), Toast.LENGTH_SHORT).show()
                finish()
            }
            1 -> launch(displays.first())
            else -> AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(words("Choose a display", "Выберите экран"))
                .setItems(displays.map { it.name }.toTypedArray()) { _, i -> launch(displays[i]) }
                .setOnCancelListener { finish() }.show()
        }
    }

    private fun launch(target: Display) {
        try {
            val home = Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_SECONDARY_HOME)
                .setPackage(packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(home, ActivityOptions.makeBasic().setLaunchDisplayId(target.displayId).toBundle())
        } catch (_: RuntimeException) {
            Toast.makeText(this, words("Display unavailable", "Экран недоступен"), Toast.LENGTH_SHORT).show()
        }
        finish()
    }

    companion object {
        fun options(c: Context) {
            val entries = listOf(
                c.words("Open rear workspace", "Открыть задний экран"),
                c.words("Manage app tabs", "Вкладки приложений"),
            )
            AlertDialog.Builder(c, android.R.style.Theme_Material_Dialog_Alert).setTitle("LawnchairX")
                .setItems(entries.toTypedArray()) { _, index ->
                    if (index == 0) c.startActivity(Intent(c, RearEntry::class.java)) else TabEditor.open(c)
                }.show()
        }
    }
}
