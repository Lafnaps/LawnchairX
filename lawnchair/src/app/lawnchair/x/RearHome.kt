package app.lawnchair.x

import android.app.Activity
import android.app.ActivityOptions
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Process
import android.view.Display
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.lifecycle.lifecycleScope
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import com.android.launcher3.LauncherAppState
import com.android.launcher3.icons.cache.CacheLookupFlag.Companion.DEFAULT_LOOKUP_FLAG
import com.android.launcher3.model.data.AppInfo
import com.android.launcher3.util.ComponentKey
import com.android.launcher3.util.Executors.MODEL_EXECUTOR
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal fun Context.words(en: String, ru: String) =
    if (resources.configuration.locales[0].language == "ru") ru else en

internal fun Context.dp(n: Int) = (n * resources.displayMetrics.density + 0.5f).toInt()

/** A separate HOME role. No access to other Android users or work profiles. */
class RearHome : ComponentActivity() {
    private lateinit var board: FrameLayout
    private lateinit var wallpaper: ImageView
    private lateinit var title: TextView
    private lateinit var widgets: PanelWidgets
    private var drawer = false
    private var selected = ""
    private var editing = false
    @Volatile private var generation = 0
    private val refresh: () -> Unit = { render() }
    private val gestures by lazy {
        GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onDoubleTap(e: MotionEvent): Boolean {
                execute("double", "apps")
                return true
            }
            override fun onLongPress(e: MotionEvent) = menu()
            override fun onFling(a: MotionEvent?, b: MotionEvent, vx: Float, vy: Float): Boolean {
                if (a == null || kotlin.math.abs(vy) < kotlin.math.abs(vx) || kotlin.math.abs(b.y - a.y) < dp(30)) return false
                if (b.y < a.y) execute("up", "apps") else execute("down", "home")
                return true
            }
        })
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        widgets = PanelWidgets(this)
        widgets.restore(state)
        if (windowManager.defaultDisplay.displayId == Display.DEFAULT_DISPLAY) {
            finish()
            return
        }
        val root = FrameLayout(this)
        root.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xff20334f.toInt(), 0xff0c1626.toInt()))
        wallpaper = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
        root.addView(wallpaper, -1, -1)
        val stack = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        stack.setOnApplyWindowInsetsListener { v, insets ->
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            } else {
                v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            }
            insets
        }
        root.addView(stack, -1, -1)
        val bar = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val h = dp(42)
        title = button("LawnchairX") { drawer = false; editing = false; render() }
        bar.addView(title, LinearLayout.LayoutParams(0, h, 1f))
        bar.addView(button(words("Apps", "Приложения")) { drawer = !drawer; editing = false; render() }, -2, h)
        bar.addView(button(words("Edit", "Изменить")) { menu() }, -2, h)
        stack.addView(bar, -1, h)
        board = FrameLayout(this)
        stack.addView(board, LinearLayout.LayoutParams(-1, 0, 1f))
        board.setOnTouchListener { _, e -> gestures.onTouchEvent(e) }
        board.addOnLayoutChangeListener { _, l, t, r, b, oldL, oldT, oldR, oldB ->
            if (r - l != oldR - oldL || b - t != oldB - oldT) board.post { render() }
        }
        setContentView(root)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                drawer = false
                editing = false
                render()
            }
        })
        drawer = state?.getBoolean("drawer") == true
        selected = state?.getString("selected").orEmpty()
        readWallpaper()
    }

    private fun button(label: String, action: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 14f
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        setPadding(dp(13), 0, dp(13), 0)
        setTypeface(null, Typeface.BOLD)
        setSingleLine()
        setShadowLayer(5f, 0f, 1f, Color.BLACK)
        setOnClickListener { action() }
    }

    override fun onStart() {
        super.onStart()
        if (!::board.isInitialized) return
        Profiles.observers.add(refresh)
        widgets.start()
    }

    override fun onResume() {
        super.onResume()
        if (::board.isInitialized) render()
    }

    override fun onStop() {
        Profiles.observers.remove(refresh)
        if (::board.isInitialized) widgets.stop()
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        drawer = false
        editing = false
        if (::board.isInitialized) render()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        widgets.save(outState)
        outState.putBoolean("drawer", drawer)
        outState.putString("selected", selected)
    }

    private fun note(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    fun full() = note(words("No free space. Adjust the grid.", "Нет места. Измените сетку."))
    fun unavailable() = note(words("Unavailable on this display", "Недоступно на этом экране"))

    fun render() {
        if (isFinishing || isDestroyed || board.width == 0 || board.height == 0) return
        generation++
        board.removeAllViews()
        title.text = when {
            editing -> words("Done", "Готово")
            drawer -> words("Home", "Домой")
            else -> "LawnchairX"
        }
        val pins = Profiles.pins(this)
        if (drawer || pins.isEmpty()) {
            renderDrawer()
            return
        }
        val hidden = PreferenceManager2.getInstance(this).hiddenApps.firstCached()
        pins.forEachIndexed { index, pin ->
            val rect = Profiles.bounds(pin)
            val cols = Profiles.columns(this) * 2
            val rows = Profiles.rows(this) * 2
            val w = board.width * rect.w / cols
            val h = board.height * rect.h / rows
            val component = ComponentName.unflattenFromString(pin.optString("app"))
            val provider = ComponentName.unflattenFromString(pin.optString("widget"))
            val view = when {
                component != null -> {
                    if (ComponentKey(component, Process.myUserHandle()).toString() in hidden) return@forEachIndexed
                    tile(component, pin.optString("label"), h, index)
                }
                provider != null && editing -> button(words("Widget", "Виджет")) { edit(index) }
                provider != null -> runCatching { widgets.view(pin, w, h) }.getOrNull()
                    ?: button(words("Connect", "Привязать")) { widgets.request(provider, pin.optString("key")) }
                else -> return@forEachIndexed
            }
            board.addView(view, FrameLayout.LayoutParams(w, h).apply {
                leftMargin = board.width * rect.x / cols
                topMargin = board.height * rect.y / rows
            })
        }
    }

    private fun renderDrawer() {
        val token = generation
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val tabs = Profiles.tabs(this)
        if (!tabs.has(selected)) selected = ""
        if (tabs.length() > 0) {
            val strip = LinearLayout(this)
            for (name in listOf("") + tabs.keys().asSequence().toList()) {
                strip.addView(button(name.ifEmpty { words("All", "Все") }) {
                    selected = name
                    render()
                }.apply { alpha = if (selected == name) 1f else .62f }, -2, dp(38))
            }
            list.addView(android.widget.HorizontalScrollView(this).apply { addView(strip) })
        }
        if (Profiles.pins(this).isEmpty()) {
            list.addView(button(words("Hold an app to pin it here", "Удерживайте значок, чтобы закрепить")) { menu() }, -1, dp(30))
        }
        val grid = GridLayout(this).apply { columnCount = Profiles.columns(this@RearHome) }
        list.addView(ScrollView(this).apply { addView(grid) }, -1, -1)
        board.addView(list, -1, -1)
        lifecycleScope.launch {
            val apps = withContext(Dispatchers.IO) { Profiles.apps(this@RearHome) }
            if (generation != token) return@launch
            val height = dp(70)
            apps.filter { Profiles.accepts(this@RearHome, selected, it.component) }.forEach {
                val v = tile(it.component, it.label, height, -1)
                grid.addView(v, GridLayout.LayoutParams().apply {
                    width = board.width / grid.columnCount
                    this.height = height
                })
            }
        }
    }

    private fun tile(component: ComponentName, label: String, height: Int, index: Int): View {
        val h = (height - dp(22)).coerceIn(dp(14), dp(44))
        val icon = ImageView(this)
        val tile = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            contentDescription = label
            addView(icon, h, h)
            addView(TextView(context).apply {
                text = label
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                setSingleLine()
                ellipsize = android.text.TextUtils.TruncateAt.END
                textSize = 11f
                setShadowLayer(5f, 0f, 1f, Color.BLACK)
            }, -1, dp(19))
            setOnClickListener {
                if (editing && index >= 0) edit(index) else launchApp(component)
            }
            setOnLongClickListener {
                if (index >= 0) edit(index) else {
                    val pin = JSONObject().put("app", component.flattenToString()).put("label", label)
                    if (Profiles.place(context, pin)) {
                        drawer = false
                        render()
                    } else full()
                }
                true
            }
        }
        val token = generation
        val app = applicationContext
        MODEL_EXECUTOR.execute {
            if (token != generation) return@execute
            val user = Process.myUserHandle()
            val info = runCatching {
                val entry = app.getSystemService(LauncherApps::class.java)
                    .getActivityList(component.packageName, user).first { it.componentName == component }
                AppInfo(app, entry, user).also {
                    LauncherAppState.getInstance(app).iconCache.getTitleAndIcon(it, DEFAULT_LOOKUP_FLAG)
                }
            }.getOrNull()
            runOnUiThread {
                if (token == generation && !isDestroyed) {
                    if (info != null) icon.setImageDrawable(info.newIcon(this, 0))
                    else icon.setImageResource(android.R.drawable.ic_dialog_alert)
                }
            }
        }
        return tile
    }

    private fun launchApp(component: ComponentName, target: Int = windowManager.defaultDisplay.displayId) {
        try {
            val opts = ActivityOptions.makeBasic().setLaunchDisplayId(target)
            getSystemService(LauncherApps::class.java).startMainActivity(component, Process.myUserHandle(), null, opts.toBundle())
        } catch (_: RuntimeException) {
            unavailable()
        }
    }

    private fun menu() {
        val actions = listOf(
            words("Move or resize", "Переместить или изменить размер"),
            words("Add widget", "Добавить виджет"),
            words("Grid", "Сетка"),
            words("Background", "Задний фон"),
            words("Gestures", "Жесты"),
            words("App tabs", "Вкладки приложений"),
        )
        choose(words("Rear display", "Задний экран"), actions) { option ->
            when (option) {
                0 -> {
                    drawer = false
                    editing = true
                    render()
                }
                1 -> {
                    val providers = widgets.providers()
                    choose(actions[option], providers.map { it.loadLabel(packageManager) }) {
                        drawer = false
                        widgets.request(providers[it].provider)
                    }
                }
                2 -> gridDialog()
                3 -> choose(actions[option], listOf(words("Choose image", "Выбрать фото"), words("Reset", "Сбросить"))) {
                    if (it == 0) {
                        runCatching { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE), 719) }
                            .onFailure { unavailable() }
                    } else {
                        File(filesDir, Profiles.WALL).delete()
                        wallpaper.setImageDrawable(null)
                    }
                }
                4 -> {
                    val keys = listOf("double", "up", "down")
                    choose(actions[option], listOf(words("Double tap", "Двойное касание"), "↑", "↓")) { idx ->
                        val apps = Profiles.apps(this)
                        val values = listOf("apps", "home", "menu", "none") + apps.map { it.key }
                        val labels = listOf(words("Apps", "Приложения"), words("Home", "Домой"), words("Edit", "Изменить"), "—")
                        choose(actions[option], labels + apps.map { it.label }) { i ->
                            Profiles.change(this) { it.put(keys[idx], values[i]) }
                        }
                    }
                }
                5 -> TabEditor.open(this)
            }
        }
    }

    private fun execute(key: String, default: String) {
        when (val action = Profiles.read(this).optString(key, default)) {
            "menu" -> menu()
            "apps", "home" -> {
                editing = false
                drawer = action == "apps"
                render()
            }
            else -> ComponentName.unflattenFromString(action)?.let { launchApp(it) }
        }
    }

    private fun choose(title: String, choices: List<String>, onSelected: (Int) -> Unit) {
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert).setTitle(title).setItems(choices.toTypedArray()) { _, i ->
            onSelected(i)
        }.show()
    }

    private fun gridDialog() {
        val col = (2..10).toList()
        val row = (1..6).toList()
        choose(words("Columns", "Столбцы"), col.map(Int::toString)) { i ->
            choose(words("Rows", "Строки"), row.map(Int::toString)) { j ->
                if (Profiles.pins(this).any { !Profiles.bounds(it).fits(col[i], row[j]) }) {
                    full()
                } else {
                    Profiles.change(this) { it.put("columns", col[i]).put("rows", row[j]) }
                }
            }
        }
    }

    private fun edit(index: Int) {
        val items = Profiles.pins(this).toMutableList()
        val pin = items.getOrNull(index) ?: return
        val rect = Profiles.bounds(pin)
        val choices = mutableListOf("← ½", "→ ½", "↑ ½", "↓ ½")
        if (pin.has("widget")) choices += listOf("↔ +½", "↔ −½", "↕ +½", "↕ −½")
        val app = ComponentName.unflattenFromString(pin.optString("app"))
        if (app != null) choices += words("Open on primary display", "Открыть на основном экране")
        choices += words("Remove", "Убрать")
        choose(pin.optString("label", words("Widget", "Виджет")), choices) { i ->
            if (app != null && i == choices.lastIndex - 1) {
                launchApp(app, Display.DEFAULT_DISPLAY)
                return@choose
            }
            if (i == choices.lastIndex) {
                items.removeAt(index)
                Profiles.replacePins(this, items)
                if (pin.has("widget")) widgets.remove(pin)
                return@choose
            }
            val next = when (i) {
                0 -> rect.move(-1, 0)
                1 -> rect.move(1, 0)
                2 -> rect.move(0, -1)
                3 -> rect.move(0, 1)
                4 -> rect.copy(w = rect.w + 1)
                5 -> rect.copy(w = rect.w - 1)
                6 -> rect.copy(h = rect.h + 1)
                else -> rect.copy(h = rect.h - 1)
            }
            val others = items.filterIndexed { idx, _ -> idx != index }
            if (!next.fits(Profiles.columns(this), Profiles.rows(this)) || others.any { next.intersects(Profiles.bounds(it)) }) {
                full()
            } else {
                items[index] = JSONObject(pin.toString()).put("x", next.x).put("y", next.y).put("w", next.w).put("h", next.h)
                Profiles.replacePins(this, items)
            }
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != 719) return widgets.result(requestCode, resultCode)
        if (resultCode != Activity.RESULT_OK) return
        val uri = data?.data ?: return
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val opt = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opt) }
                    require(opt.outWidth in 1..65535 && opt.outHeight in 1..65535)
                    opt.inJustDecodeBounds = false
                    opt.inSampleSize = 1
                    while (maxOf(opt.outWidth, opt.outHeight) / opt.inSampleSize > 2048) opt.inSampleSize *= 2
                    val image = requireNotNull(contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opt) })
                    val tmp = File(filesDir, "rear-image.tmp")
                    tmp.outputStream().use { require(image.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
                    require(tmp.renameTo(File(filesDir, Profiles.WALL)))
                    image
                }
            }
            result.onSuccess { wallpaper.setImageBitmap(it) }.onFailure { unavailable() }
        }
    }

    private fun readWallpaper() {
        val file = File(filesDir, Profiles.WALL)
        if (!file.exists()) return
        lifecycleScope.launch {
            wallpaper.setImageBitmap(withContext(Dispatchers.IO) {
                val opt = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.path, opt)
                if (opt.outWidth in 1..2048 && opt.outHeight in 1..2048) BitmapFactory.decodeFile(file.path) else null
            })
        }
    }
}
