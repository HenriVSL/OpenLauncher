package org.openlauncher.settings.screens

import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import org.openlauncher.R
import org.openlauncher.quickstart.HomeReset
import org.openlauncher.settings.framework.Row
import org.openlauncher.settings.framework.appearance
import org.openlauncher.settings.framework.dp
import org.openlauncher.settings.framework.themeColor

/**
 * Home reset banner at the top of Settings: shown while OpenLauncher isn't the default home app
 * (after a crash, an OEM reset or an update reverted it), with one tap to set it again and a
 * "Don't ask again". Re-checked whenever the screen starts.
 *
 * Hook: first line of SettingsTabScreens.root(): `add(ExtraHomeResetBannerRow())`.
 */
class ExtraHomeResetBannerRow : Row() {
    private lateinit var message: TextView

    init {
        visibleIf = { !HomeReset.dontAsk(ctx) && HomeReset.check(ctx) != HomeReset.State.DEFAULT }
    }

    override fun create(): View {
        val onCard = ctx.themeColor(com.google.android.material.R.attr.colorOnSecondaryContainer)
        val card = MaterialCardView(ctx).apply {
            setCardBackgroundColor(ctx.themeColor(com.google.android.material.R.attr.colorSecondaryContainer))
            radius = ctx.dp(16).toFloat()
            cardElevation = 0f
        }
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ctx.dp(16), ctx.dp(14), ctx.dp(8), ctx.dp(4))
        }
        message = TextView(ctx).apply {
            appearance(com.google.android.material.R.attr.textAppearanceBodyMedium)
            setTextColor(onCard)
            setPadding(0, 0, ctx.dp(8), 0)
        }
        box.addView(message, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        val buttons = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        buttons.addView(MaterialButton(ctx, null, androidx.appcompat.R.attr.borderlessButtonStyle).apply {
            setText(R.string.quickstart_dont_ask)
            setTextColor(onCard)
            setOnClickListener {
                HomeReset.setDontAsk(ctx, true)
                bind()
            }
        })
        buttons.addView(MaterialButton(ctx).apply {
            setText(R.string.quickstart_set_default)
            setOnClickListener { HomeReset.requestDefault(host.activity) }
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = ctx.dp(8) })
        box.addView(buttons, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        card.addView(box)
        return LinearLayout(ctx).apply {
            setPadding(ctx.dp(16), ctx.dp(8), ctx.dp(16), ctx.dp(4))
            addView(card, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
    }

    override fun onBind() {
        val lost = HomeReset.check(ctx) == HomeReset.State.LOST
        message.setText(if (lost) R.string.quickstart_home_reset_banner_lost else R.string.quickstart_home_reset_banner)
    }
}
