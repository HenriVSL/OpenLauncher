package org.openlauncher.feed.settings

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.google.android.material.appbar.MaterialToolbar
import org.openlauncher.R
import org.openlauncher.integrations.IntegrationsSettingsFragment
import org.openlauncher.theme.ThemeActivities

/**
 * Stand-alone host for the Cards and Integrations settings pages, so the feed (gear buttons,
 * Add card / Edit cards) can open them directly. The settings app embeds the same fragments.
 */
class FeedSettingsActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeActivities.attach(this)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val toolbar = MaterialToolbar(this)
        root.addView(toolbar, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        setSupportActionBar(toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        val container = FrameLayout(this).apply { id = R.id.feed_settings_container }
        root.addView(container, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.updatePadding(top = bars.top)
            toolbar.updatePadding(left = bars.left, right = bars.right)
            insets
        }
        if (savedInstanceState == null) {
            val fragment = when (intent.getStringExtra(EXTRA_PAGE)) {
                PAGE_INTEGRATIONS -> IntegrationsSettingsFragment()
                else -> CardsSettingsFragment.newInstance(
                    cardId = intent.getStringExtra(EXTRA_CARD_ID),
                    add = intent.getBooleanExtra(EXTRA_ADD, false),
                )
            }
            supportFragmentManager.beginTransaction().replace(R.id.feed_settings_container, fragment).commitNow()
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        onBackPressedDispatcher.onBackPressed()
        return true
    }

    companion object {
        const val EXTRA_PAGE = "org.openlauncher.feed.extra.PAGE"
        const val EXTRA_CARD_ID = "org.openlauncher.feed.extra.CARD_ID"
        const val EXTRA_ADD = "org.openlauncher.feed.extra.ADD"
        const val PAGE_CARDS = "cards"
        const val PAGE_INTEGRATIONS = "integrations"

        fun cardsIntent(context: Context): Intent =
            Intent(context, FeedSettingsActivity::class.java).putExtra(EXTRA_PAGE, PAGE_CARDS)

        fun addCardIntent(context: Context): Intent = cardsIntent(context).putExtra(EXTRA_ADD, true)

        /** The gear page of one card. */
        fun cardIntent(context: Context, cardId: String): Intent = cardsIntent(context).putExtra(EXTRA_CARD_ID, cardId)

        fun integrationsIntent(context: Context): Intent =
            Intent(context, FeedSettingsActivity::class.java).putExtra(EXTRA_PAGE, PAGE_INTEGRATIONS)
    }
}
