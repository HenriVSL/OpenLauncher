package org.openlauncher.integrations

import android.Manifest
import android.os.Bundle
import android.text.format.DateUtils
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.core.widget.NestedScrollView
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.openlauncher.R
import org.openlauncher.feed.settings.SettingsRows
import org.openlauncher.settings.framework.dp

/**
 * Settings → Integrations: connect / disconnect Calendar (with Refresh) and Sesame shortcuts.
 * Open it from the settings app with `Screen(S.INTEGRATIONS, …, fragment = { IntegrationsSettingsFragment() })`
 * or stand-alone with FeedSettingsActivity.integrationsIntent(context).
 */
class IntegrationsSettingsFragment : Fragment() {

    private lateinit var content: LinearLayout
    private val calendar by lazy { CalendarIntegration.get(requireContext()) }
    private val sesame by lazy { SesameIntegration.get(requireContext()) }
    private val store by lazy { IntegrationStore.get(requireContext()) }
    private var busy = false

    private val calendarPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) connectCalendar()
        else {
            Toast.makeText(requireContext(), R.string.integrations_calendar_denied, Toast.LENGTH_SHORT).show()
            render()
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val ctx = requireContext()
        content = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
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

    override fun onResume() {
        super.onResume()
        (activity as? AppCompatActivity)?.supportActionBar?.title = getString(R.string.integrations_title)
        render()
    }

    private fun render() {
        if (!::content.isInitialized) return
        content.removeAllViews()
        val ctx = requireContext()
        val rows = SettingsRows(ctx, content)
        rows.info(getString(R.string.integrations_info))

        rows.header(getString(R.string.integrations_calendar))
        val connected = calendar.isConnected
        rows.switch(getString(R.string.integrations_calendar), calendarSummary(), connected) { on, sw ->
            if (on) {
                sw.isChecked = false // flips once indexing succeeded
                calendarPermission.launch(Manifest.permission.READ_CALENDAR)
            } else {
                calendar.disconnect()
                render()
            }
        }
        rows.action(getString(R.string.integrations_refresh), getString(R.string.integrations_refresh_summary)) { refreshCalendar() }
            .setEnabled(connected && !busy)

        rows.header(getString(R.string.integrations_shortcuts))
        rows.info(getString(R.string.integrations_app_shortcuts_info))
        val installed = sesame.isInstalled
        rows.switch(
            getString(R.string.integrations_sesame),
            getString(if (installed) R.string.integrations_sesame_summary else R.string.integrations_sesame_missing),
            store.sesameEnabled && installed,
        ) { on, _ ->
            store.sesameEnabled = on
        }.setEnabled(installed)

        rows.info(getString(R.string.integrations_no_accounts))
    }

    private fun calendarSummary(): String {
        if (!calendar.isConnected) return getString(R.string.integrations_calendar_summary)
        val at = calendar.refreshedAt.value
        val time = if (at > 0) DateUtils.getRelativeTimeSpanString(at, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()
        else getString(R.string.integrations_never)
        return getString(R.string.integrations_calendar_status, calendar.eventCount, time)
    }

    private fun connectCalendar() {
        busy = true
        viewLifecycleOwner.lifecycleScope.launch {
            withContext(Dispatchers.IO) { calendar.connect() }
            busy = false
            render()
        }
    }

    private fun refreshCalendar() {
        if (busy) return
        busy = true
        render()
        viewLifecycleOwner.lifecycleScope.launch {
            val n = withContext(Dispatchers.IO) { calendar.refresh() }
            busy = false
            context?.let { Toast.makeText(it, getString(R.string.integrations_refreshed, n), Toast.LENGTH_SHORT).show() }
            render()
        }
    }
}
