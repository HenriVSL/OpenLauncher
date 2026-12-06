package org.openlauncher.settings.framework

import android.content.SharedPreferences
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import androidx.core.os.bundleOf
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.core.widget.NestedScrollView
import androidx.fragment.app.Fragment
import org.openlauncher.settings.screens.SettingsScreens

/** Renders a declarative screen from [SettingsScreens] and keeps its rows bound to the prefs. */
class ScreenFragment : Fragment() {

    private var rows: List<Row> = emptyList()
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> rebind() }

    val screenId: String get() = requireArguments().getString(ARG_SCREEN)!!

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val ctx = requireContext()
        val host = requireActivity() as SettingsHost
        val scope = ScreenScope(ctx, host)
        SettingsScreens.get(screenId)?.build?.invoke(scope)
        rows = scope.rows

        val content = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        rows.forEach { content.addView(it.attach(ctx, host), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) }
        val scroll = NestedScrollView(ctx).apply {
            isFillViewport = true
            clipToPadding = false
            addView(content, ViewGroup.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.updatePadding(left = bars.left, right = bars.right, bottom = bars.bottom + v.dp(16))
            insets
        }
        return scroll
    }

    override fun onStart() {
        super.onStart()
        (requireActivity() as SettingsHost).prefs.registerOnSharedPreferenceChangeListener(listener)
        rebind() // values may have changed while stopped (picker, permission screens)
    }

    override fun onStop() {
        (requireActivity() as SettingsHost).prefs.unregisterOnSharedPreferenceChangeListener(listener)
        super.onStop()
    }

    fun rebind() = rows.forEach { it.bind() }

    companion object {
        const val ARG_SCREEN = "screen"
        fun newInstance(screenId: String) = ScreenFragment().apply { arguments = bundleOf(ARG_SCREEN to screenId) }
    }
}
