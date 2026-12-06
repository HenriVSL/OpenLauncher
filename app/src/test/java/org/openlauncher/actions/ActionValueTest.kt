package org.openlauncher.actions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionValueTest {
    @Test fun noneAndBlank() {
        assertEquals(ActionValue.None, ActionValue.parse(null))
        assertEquals(ActionValue.None, ActionValue.parse(""))
        assertEquals(ActionValue.None, ActionValue.parse("none"))
    }

    @Test fun builtinIds() {
        for (a in LauncherAction.entries) {
            val parsed = ActionValue.parse(a.id)
            when (a) {
                LauncherAction.NONE -> assertEquals(ActionValue.None, parsed)
                LauncherAction.JUMP_TO_PAGE -> assertEquals(ActionValue.JumpToPage(0), parsed)
                else -> assertEquals(ActionValue.Builtin(a), parsed)
            }
        }
    }

    @Test fun jumpToPage() {
        assertEquals(ActionValue.JumpToPage(3), ActionValue.parse("jump_to_page:3"))
        assertTrue(ActionValue.parse("jump_to_page:-1") is ActionValue.Unknown)
        assertTrue(ActionValue.parse("jump_to_page:x") is ActionValue.Unknown)
        assertEquals("jump_to_page:2", ActionValue.JumpToPage(2).format())
    }

    @Test fun app() {
        val v = "app:com.example/com.example.Main#0"
        assertEquals(ActionValue.App("com.example/com.example.Main#0"), ActionValue.parse(v))
        assertEquals(v, ActionValue.parse(v).format())
        assertTrue(ActionValue.parse("app:com.example#0") is ActionValue.Unknown)
        assertTrue(ActionValue.parse("app:com.example/.Main#x") is ActionValue.Unknown)
    }

    @Test fun shortcutIdMayContainSeparators() {
        val v = ActionValue.shortcut("com.browser", "tab/new#private", 10)
        assertEquals("shortcut:com.browser/tab/new#private#10", v)
        assertEquals(ActionValue.Shortcut("com.browser", "tab/new#private", 10), ActionValue.parse(v))
        assertTrue(ActionValue.parse("shortcut:com.browser/#1") is ActionValue.Unknown)
        assertTrue(ActionValue.parse("shortcut:com.browser/id#") is ActionValue.Unknown)
    }

    @Test fun intent() {
        val uri = "tel:123#Intent;action=android.intent.action.CALL;end"
        assertEquals(ActionValue.IntentUri(uri), ActionValue.parse("intent:$uri"))
        assertEquals("intent:$uri", ActionValue.parse("intent:$uri").format())
        assertTrue(ActionValue.parse("intent:") is ActionValue.Unknown)
    }

    @Test fun unknownIsPreserved() {
        assertEquals("future_action", ActionValue.parse("future_action").format())
    }

    @Test fun everyGestureHasItsOwnPref() {
        val keys = Gesture.entries.map { GestureBindings.prefFor(it).key }
        assertEquals(keys.size, keys.toSet().size)
    }

    @Test fun pickerListsEveryAction() {
        assertEquals(LauncherAction.entries.toSet(), GestureBindings.PICKER_ORDER.toSet())
    }
}
