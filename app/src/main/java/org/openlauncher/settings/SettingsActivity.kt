package org.openlauncher.settings

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.google.android.material.appbar.MaterialToolbar
import org.openlauncher.R
import org.openlauncher.actions.ActionPickerActivity
import org.openlauncher.app
import org.openlauncher.data.Prefs
import org.openlauncher.settings.backup.BackupUi
import org.openlauncher.settings.framework.ScreenFragment
import org.openlauncher.settings.framework.SettingsHost
import org.openlauncher.settings.screens.SettingsScreens

/**
 * The settings app: a root screen with **Settings** and **Style** tabs, and a back stack of
 * declarative sub-screens (see [SettingsScreens]). Every value is written straight to `app.prefs`,
 * which the running Launcher observes.
 *
 * Open a specific screen with [intent], e.g. `SettingsActivity.intent(ctx, SettingsScreens.SEARCHBAR_DESKTOP)`.
 */
class SettingsActivity : AppCompatActivity(), SettingsHost {

    override val prefs: SharedPreferences get() = app.prefs
    override val activity: AppCompatActivity get() = this
    override val tabState = HashMap<String, Int>()

    val backup = BackupUi(this)

    private lateinit var toolbar: MaterialToolbar
    private var pendingPick: ((String, String) -> Unit)? = null
    private var pendingPermission: ((Boolean) -> Unit)? = null

    private val picker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val cb = pendingPick
        pendingPick = null
        val value = r.data?.getStringExtra(ActionPickerActivity.EXTRA_VALUE)
        if (r.resultCode == Activity.RESULT_OK && value != null && cb != null) {
            cb(value, r.data?.getStringExtra(ActionPickerActivity.EXTRA_LABEL).orEmpty())
        }
    }

    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        pendingPermission?.invoke(granted)
        pendingPermission = null
    }

    private val themeListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == Prefs.STYLE_MODE.key || key == SettingsExtraPrefs.STYLE_SCHEDULE_DARK_START.key ||
            key == SettingsExtraPrefs.STYLE_SCHEDULE_DARK_END.key || key == null
        ) {
            SettingsTheme.applyTo(this)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        SettingsTheme.applyTo(this)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        savedInstanceState?.getBundle(STATE_TABS)?.let { b -> b.keySet().forEach { tabState[it] = b.getInt(it) } }

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        toolbar = MaterialToolbar(this)
        root.addView(toolbar, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        val container = FrameLayout(this).apply { id = R.id.settings_container }
        root.addView(container, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.updatePadding(top = bars.top)
            toolbar.updatePadding(left = bars.left, right = bars.right)
            insets // fragments pad their own bottom/sides so content scrolls behind the nav bar
        }

        supportFragmentManager.addOnBackStackChangedListener { updateTitle() }
        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction()
                .replace(R.id.settings_container, ScreenFragment.newInstance(SettingsScreens.ROOT), SettingsScreens.ROOT)
                .commitNow()
            intent.getStringExtra(EXTRA_SCREEN)?.let { open(it) }
        }
        updateTitle()
        prefs.registerOnSharedPreferenceChangeListener(themeListener)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // Start over from the root, then open the requested screen (if any).
        val fm = supportFragmentManager
        if (fm.backStackEntryCount > 0) fm.popBackStackImmediate(fm.getBackStackEntryAt(0).id, androidx.fragment.app.FragmentManager.POP_BACK_STACK_INCLUSIVE)
        intent.getStringExtra(EXTRA_SCREEN)?.let { open(it) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBundle(STATE_TABS, Bundle().apply { tabState.forEach { (k, v) -> putInt(k, v) } })
    }

    override fun onDestroy() {
        prefs.unregisterOnSharedPreferenceChangeListener(themeListener)
        backup.destroy()
        super.onDestroy()
    }

    private fun updateTitle() {
        val tag = supportFragmentManager.findFragmentById(R.id.settings_container)?.tag ?: SettingsScreens.ROOT
        supportActionBar?.title = getString(SettingsScreens.get(tag)?.title ?: R.string.settings_title)
    }

    override fun onSupportNavigateUp(): Boolean {
        onBackPressedDispatcher.onBackPressed()
        return true
    }

    override fun open(screenId: String) {
        val screen = SettingsScreens.get(screenId) ?: return
        val fragment = screen.fragment?.invoke() ?: ScreenFragment.newInstance(screenId)
        supportFragmentManager.beginTransaction()
            .setReorderingAllowed(true)
            .setCustomAnimations(android.R.anim.fade_in, android.R.anim.fade_out, android.R.anim.fade_in, android.R.anim.fade_out)
            .replace(R.id.settings_container, fragment, screenId)
            .addToBackStack(screenId)
            .commit()
    }

    override fun pickAction(title: CharSequence, onPicked: (value: String, label: String) -> Unit) {
        pendingPick = onPicked
        picker.launch(Intent(this, ActionPickerActivity::class.java).putExtra(ActionPickerActivity.EXTRA_TITLE, title.toString()))
    }

    override fun requestPermission(permission: String, onResult: (granted: Boolean) -> Unit) {
        if (ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED) {
            onResult(true)
            return
        }
        pendingPermission = onResult
        this.permission.launch(permission)
    }

    companion object {
        /** Screen id from [SettingsScreens] to open on launch. */
        const val EXTRA_SCREEN = "org.openlauncher.extra.SETTINGS_SCREEN"
        private const val STATE_TABS = "tabs"

        /**
         * Reuses a settings task left in the background (onNewIntent) instead of just bringing
         * it to the front on whatever screen it was showing.
         */
        fun intent(context: Context, screen: String? = null): Intent =
            Intent(context, SettingsActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                screen?.let { putExtra(EXTRA_SCREEN, it) }
            }
    }
}
