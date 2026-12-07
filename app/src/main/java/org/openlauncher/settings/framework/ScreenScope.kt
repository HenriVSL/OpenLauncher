package org.openlauncher.settings.framework

import android.content.Context
import android.content.SharedPreferences
import android.view.View
import org.openlauncher.data.BoolPref
import org.openlauncher.data.EnumPref
import org.openlauncher.data.IntPref
import org.openlauncher.data.PaddingStep

/**
 * Declarative builder for a settings screen: each call appends one row, so a screen reads as a
 * short list of its settings.
 */
class ScreenScope(val ctx: Context, val host: SettingsHost) {
    val rows = ArrayList<Row>()
    val prefs: SharedPreferences get() = host.prefs

    fun <R : Row> add(row: R): R = row.also { rows += it }

    fun header(title: Int) = add(HeaderRow(title))
    fun info(text: Int) = add(InfoRow { it.getText(text) })
    fun info(text: (Context) -> CharSequence) = add(InfoRow(text))
    fun divider() = add(DividerRow())

    fun switch(pref: BoolPref, title: Int, summary: Int = 0, onToggle: ((Boolean, () -> Unit) -> Unit)? = null) =
        add(SwitchRow(pref, title, summary, onToggle))

    fun slider(
        pref: IntPref, title: Int, min: Int, max: Int, step: Int = 1, unit: String = "",
        matchPref: IntPref? = null, format: ((Int) -> String)? = null,
    ) = add(SliderRow(pref, title, min, max, step, unit, matchPref, format))

    fun percent(pref: IntPref, title: Int, min: Int = 0, max: Int = 100, step: Int = 5, matchPref: IntPref? = null) =
        slider(pref, title, min, max, step, "%", matchPref)

    fun dpSlider(pref: IntPref, title: Int, max: Int, min: Int = 0) = slider(pref, title, min, max, 1, " dp")

    fun <E : Enum<E>> choice(pref: EnumPref<E>, title: Int, entries: Int, only: List<E>? = null, more: List<E> = emptyList(), moreLabel: Int = 0) =
        add(ChoiceRow(pref, title, entries, only, more, moreLabel))

    fun grid(rowsPref: IntPref, colsPref: IntPref, title: Int, rowRange: IntRange, colRange: IntRange, allowAuto: Boolean = false) =
        add(GridRow(rowsPref, colsPref, title, rowRange, colRange, allowAuto))

    fun padding(h: EnumPref<PaddingStep>, v: EnumPref<PaddingStep>, title: Int, rowsPref: IntPref, colsPref: IntPref) =
        add(PaddingRow(h, v, title, rowsPref, colsPref))

    fun color(pref: IntPref, title: Int, allowAlpha: Boolean = false, allowSystem: Boolean = true) =
        add(ColorRow(pref, title, allowAlpha, allowSystem))

    fun time(pref: IntPref, title: Int) = add(TimeRow(pref, title))

    fun nav(title: Int, target: String, summary: ((Context) -> CharSequence?)? = null) = add(NavRow(title, target, summary))

    fun action(title: Int, summary: ((Context) -> CharSequence?)? = null, onClick: (SettingsHost) -> Unit) =
        add(ActionRow(title, summary, onClick))

    fun custom(factory: (Context, SettingsHost) -> View, onBind: ((View) -> Unit)? = null) = add(CustomRow(factory, onBind))

    fun tabs(stateKey: String, vararg tabs: Pair<Int, ScreenScope.() -> Unit>) = add(TabsRow(stateKey, tabs.toList()))
}
