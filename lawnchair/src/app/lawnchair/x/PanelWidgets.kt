package app.lawnchair.x

import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.os.Process
import android.view.View
import java.util.UUID
import org.json.JSONObject

/** Binding IDs are scoped to this device and never serialized in backups. */
class PanelWidgets(private val panel: RearHome) {
    private val host = AppWidgetHost(panel, 0x4c58)
    private val manager = AppWidgetManager.getInstance(panel)
    private val bindings = panel.getSharedPreferences("rear-local-widgets", Activity.MODE_PRIVATE)
    private var pendingId = -1
    private var pendingProvider = ""
    private var replacing = ""

    fun start() = host.startListening()
    fun stop() = host.stopListening()

    fun save(out: Bundle) {
        out.putInt("pendingId", pendingId)
        out.putString("provider", pendingProvider)
        out.putString("replacing", replacing)
    }

    fun restore(state: Bundle?) {
        pendingId = state?.getInt("pendingId", -1) ?: -1
        pendingProvider = state?.getString("provider").orEmpty()
        replacing = state?.getString("replacing").orEmpty()
    }

    fun providers(): List<AppWidgetProviderInfo> = manager.installedProviders.filter {
        it.profile == Process.myUserHandle() && it.widgetCategory and AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN != 0
    }.sortedBy { it.loadLabel(panel.packageManager).lowercase() }

    fun request(provider: ComponentName, previous: String = "") {
        if (pendingId != -1) return
        replacing = previous
        pendingProvider = provider.flattenToString()
        pendingId = host.allocateAppWidgetId()
        try {
            if (manager.bindAppWidgetIdIfAllowed(pendingId, provider)) {
                configure()
            } else {
                val ask = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, pendingId)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, provider)
                panel.startActivityForResult(ask, BIND)
            }
        } catch (_: RuntimeException) {
            discard()
            panel.unavailable()
        }
    }

    private fun configure() {
        val info = manager.getAppWidgetInfo(pendingId)
        if (info == null || info.provider.flattenToString() != pendingProvider) return discard()
        if (info.configure != null) {
            host.startAppWidgetConfigureActivityForResult(panel, pendingId, 0, CONFIGURE, null)
        } else {
            complete()
        }
    }

    fun result(request: Int, result: Int) {
        if (pendingId == -1 || request !in listOf(BIND, CONFIGURE)) return
        if (result != Activity.RESULT_OK) return discard()
        try {
            if (request == BIND) configure() else complete()
        } catch (_: RuntimeException) {
            discard()
            panel.unavailable()
        }
    }

    private fun complete() {
        if (manager.getAppWidgetInfo(pendingId)?.provider?.flattenToString() != pendingProvider) return discard()
        val key = replacing.ifEmpty { UUID.randomUUID().toString() }
        if (replacing.isEmpty()) {
            val item = JSONObject().put("widget", pendingProvider).put("key", key)
                .put("w", 4).put("h", minOf(4, Profiles.rows(panel) * 2))
            if (!Profiles.place(panel, item)) {
                panel.full()
                return discard()
            }
        }
        val old = bindings.getInt(key, -1)
        bindings.edit().putInt(key, pendingId).apply()
        if (old >= 0 && old != pendingId) host.deleteAppWidgetId(old)
        pendingId = -1
        panel.render()
    }

    fun remove(pin: JSONObject) {
        val key = pin.optString("key")
        val id = bindings.getInt(key, -1)
        if (id >= 0) host.deleteAppWidgetId(id)
        bindings.edit().remove(key).apply()
    }

    fun view(pin: JSONObject, w: Int, h: Int): View? {
        val id = bindings.getInt(pin.optString("key"), -1)
        if (id < 0) return null
        val info = manager.getAppWidgetInfo(id) ?: return null
        if (info.provider.flattenToString() != pin.optString("widget")) return null
        val scale = panel.resources.displayMetrics.density
        val width = (w / scale).toInt()
        val height = (h / scale).toInt()
        return host.createView(panel, id, info).apply {
            updateAppWidgetSize(null, width, height, width, height)
        }
    }

    private fun discard() {
        if (pendingId >= 0) host.deleteAppWidgetId(pendingId)
        pendingId = -1
    }

    private companion object {
        const val BIND = 915
        const val CONFIGURE = 916
    }
}
