package org.openlauncher.widgets

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.DynamicColors
import com.google.android.material.color.MaterialColors
import org.openlauncher.Launcher
import org.openlauncher.R
import org.openlauncher.theme.ThemeActivities
import org.openlauncher.app
import org.openlauncher.data.Prefs
import org.openlauncher.data.get
import org.openlauncher.data.set
import org.openlauncher.model.AppKey
import org.openlauncher.model.Container
import org.openlauncher.model.ItemType
import org.openlauncher.model.LayoutItem

/** Finds a free desktop spot from the stored layout and prefs, without the Launcher activity. */
object PinPlacement {
    /** Records that [screen] exists once an item was actually stored there. */
    fun ensurePage(context: Context, screen: Int) {
        val prefs = context.app.prefs
        if (screen + 1 > prefs[Prefs.HOME_PAGE_COUNT]) prefs.set(Prefs.HOME_PAGE_COUNT, screen + 1)
    }

    /** Returns a placement template on the desktop, or null when the layout is locked. */
    fun find(context: Context, spanX: Int, spanY: Int): LayoutItem? {
        val prefs = context.app.prefs
        if (prefs[Prefs.HOME_LOCK_LAYOUT]) return null
        val columns = prefs[Prefs.HOME_COLUMNS].coerceAtLeast(1)
        val rows = prefs[Prefs.HOME_ROWS].coerceAtLeast(1)
        val layout = context.app.layout
        layout.load()
        val occupied = layout.items.value
            .filter { it.container == Container.DESKTOP }
            .groupBy({ it.screen }) { FreeCellFinder.footprint(it.cellX, it.cellY, it.spanX, it.spanY, it.subX, it.subY) }
        val pageCount = prefs[Prefs.HOME_PAGE_COUNT]
        val p = FreeCellFinder(columns, rows).find(occupied, pageCount, prefs[Prefs.HOME_DEFAULT_PAGE], spanX, spanY)
        return LayoutItem(
            type = ItemType.APP,
            container = Container.DESKTOP,
            screen = p.screen,
            cellX = p.cellX,
            cellY = p.cellY,
            spanX = spanX.coerceIn(1, columns),
            spanY = spanY.coerceIn(1, rows),
        )
    }
}

/**
 * Handles "Add to home screen" requests from apps (LauncherApps.ACTION_CONFIRM_PIN_SHORTCUT and
 * ACTION_CONFIRM_PIN_APPWIDGET). Shows a small card; both buttons place the item on the first free
 * cell of the default page (or later pages / a new page). "Add to home screen" then also brings
 * the home screen to the front so the user sees it; "Add automatically" stays in the calling app.
 */
class PinItemActivity : AppCompatActivity(), ResultStarter {

    private val handlers = HashMap<Int, (Int, Intent?) -> Unit>()
    private var nextCode = 1
    private var request: LauncherApps.PinItemRequest? = null
    private var busy = false

    override val activity get() = this

    @Suppress("DEPRECATION")
    override fun startForResult(intent: Intent, onResult: (Int, Intent?) -> Unit) {
        val code = nextCode++
        handlers[code] = onResult
        startActivityForResult(intent, code)
    }

    override fun allocateRequestCode(onResult: (Int, Intent?) -> Unit): Int {
        val code = nextCode++
        handlers[code] = onResult
        return code
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        handlers.remove(requestCode)?.invoke(resultCode, data)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // The dialog theme has no dynamic colours of its own; the engine then adds Style → Palette/Mode.
        DynamicColors.applyToActivityIfAvailable(this)
        ThemeActivities.attach(this, windowBackground = false)
        super.onCreate(savedInstanceState)
        val req = runCatching { getSystemService(LauncherApps::class.java).getPinItemRequest(intent) }.getOrNull()
        if (req == null || !req.isValid) {
            finish()
            return
        }
        request = req
        setFinishOnTouchOutside(true)

        val (icon, label, subtitle) = when (req.requestType) {
            LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT -> {
                val si = req.shortcutInfo ?: return finish()
                val d = runCatching { getSystemService(LauncherApps::class.java).getShortcutIconDrawable(si, resources.displayMetrics.densityDpi) }.getOrNull()
                Triple(d, si.shortLabel?.toString().orEmpty(), appLabel(si.`package`))
            }
            LauncherApps.PinItemRequest.REQUEST_TYPE_APPWIDGET -> {
                val info = req.getAppWidgetProviderInfo(this) ?: return finish()
                val density = resources.displayMetrics.densityDpi
                val d = runCatching { info.loadPreviewImage(this, density) }.getOrNull() ?: runCatching { info.loadIcon(this, density) }.getOrNull()
                val spans = GridMetrics.spansFor(this, info)
                val name = runCatching { info.loadLabel(packageManager) }.getOrNull().orEmpty()
                Triple(d, name, appLabel(info.provider.packageName) + "  ·  " + getString(R.string.widgets_size_format, spans.spanX, spans.spanY))
            }
            else -> return finish()
        }
        setContentView(buildCard(icon, label, subtitle))
    }

    private fun appLabel(pkg: String): String =
        app.apps.findByPackage(pkg).firstOrNull()?.label
            ?: runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)

    private fun buildCard(icon: Drawable?, label: String, subtitle: String): LinearLayout {
        val dp = resources.displayMetrics.density
        fun Int.dp() = (this * dp).toInt()
        val onSurface = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface, 0xFF000000.toInt())
        val onSurfaceVariant = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant, 0xFF444444.toInt())
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24.dp(), 24.dp(), 24.dp(), 16.dp())
            minimumWidth = 280.dp()
        }
        root.addView(TextView(this).apply {
            setText(R.string.widgets_pin_title)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            setTextColor(onSurface)
        })
        val image = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageDrawable(icon)
        }
        root.addView(image, LinearLayout.LayoutParams(MATCH_PARENT, 120.dp()).apply { topMargin = 16.dp(); bottomMargin = 12.dp() })
        root.addView(TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(onSurface)
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        root.addView(TextView(this).apply {
            text = subtitle
            gravity = Gravity.CENTER
            setTextColor(onSurfaceVariant)
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        val locked = app.prefs[Prefs.HOME_LOCK_LAYOUT]
        if (locked) {
            root.addView(TextView(this).apply {
                setText(R.string.widgets_pin_locked)
                gravity = Gravity.CENTER
                setTextColor(onSurfaceVariant)
                setPadding(0, 12.dp(), 0, 0)
            }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }

        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, 16.dp(), 0, 0)
        }
        fun button(text: Int, style: Int, onClick: () -> Unit) = MaterialButton(this, null, style).apply {
            setText(text)
            setOnClickListener { onClick() }
        }
        val textStyle = androidx.appcompat.R.attr.borderlessButtonStyle
        buttons.addView(button(R.string.widgets_pin_cancel, textStyle) { finish() })
        buttons.addView(button(R.string.widgets_pin_add_auto, textStyle) { add(goHome = false) }.apply { isEnabled = !locked })
        buttons.addView(button(R.string.widgets_pin_add_home, textStyle) { add(goHome = true) }.apply { isEnabled = !locked })
        root.addView(buttons, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        return root
    }

    private fun add(goHome: Boolean) {
        if (busy) return
        val req = request ?: return finish()
        if (!req.isValid) return finish()
        busy = true
        when (req.requestType) {
            LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT -> addShortcut(req, goHome)
            LauncherApps.PinItemRequest.REQUEST_TYPE_APPWIDGET -> addWidget(req, goHome)
            else -> finish()
        }
    }

    private fun addShortcut(req: LauncherApps.PinItemRequest, goHome: Boolean) {
        val si = req.shortcutInfo ?: return finish()
        val placement = PinPlacement.find(this, 1, 1) ?: return locked()
        if (!runCatching { req.accept() }.getOrDefault(false)) return failed()
        val item = ShortcutItems.deepShortcut(this, si, placement) ?: return failed()
        app.layout.add(item)
        PinPlacement.ensurePage(this, placement.screen)
        done(goHome)
    }

    private fun addWidget(req: LauncherApps.PinItemRequest, goHome: Boolean) {
        val info = req.getAppWidgetProviderInfo(this) ?: return failed()
        val spans = GridMetrics.spansFor(this, info)
        val placement = PinPlacement.find(this, spans.spanX, spans.spanY) ?: return locked()
        val host = LauncherWidgetHost(this)
        val flow = WidgetBindFlow(host, this)
        flow.bind(info, GridMetrics.sizeOptions(this, placement.spanX, placement.spanY)) { id ->
            if (id == null) return@bind finish()
            val accepted = runCatching { req.accept(Bundle().apply { putInt(AppWidgetManager.EXTRA_APPWIDGET_ID, id) }) }.getOrDefault(false)
            if (!accepted) {
                host.deleteAppWidgetId(id)
                return@bind failed()
            }
            flow.configure(info, id) { ok ->
                if (!ok) return@configure finish()
                val serial = app.apps.serialFor(info.profile)
                app.layout.add(ShortcutItems.at(placement, ItemType.WIDGET).copy(appWidgetId = id, appKey = AppKey(info.provider, serial)))
                PinPlacement.ensurePage(this, placement.screen)
                done(goHome)
            }
        }
    }

    private fun locked() {
        Toast.makeText(this, R.string.widgets_pin_locked, Toast.LENGTH_SHORT).show()
        finish()
    }

    private fun failed() {
        Toast.makeText(this, R.string.widgets_bind_failed, Toast.LENGTH_SHORT).show()
        finish()
    }

    private fun done(goHome: Boolean) {
        Toast.makeText(this, R.string.widgets_pin_added, Toast.LENGTH_SHORT).show()
        if (goHome) {
            runCatching { startActivity(Intent(this, Launcher::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
        finish()
    }
}
