package app.anotelly.core.ui.shell

import app.anotelly.core.ui.design.DsIcon
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Action search: names, synonyms, shortcuts and ranking, on a hand-made list (no window needed). */
class ShellActionsTest {
    private fun a(id: String, name: String, vararg syn: String, shortcut: String? = null, group: ActionGroup = ActionGroup.Tools) =
        ShellAction(id, name, group, syn.toList(), shortcut, DsIcon.Pen, null) {}

    private val list = listOf(
        a("pen", "Pen", "write", "ink", shortcut = "P"),
        a("eraser", "Eraser", "rubber", "rub out", shortcut = "E"),
        a("pointEraser", "Point eraser", "partial eraser"),
        a("delete", "Delete selection", "bin", "trash", "remove", shortcut = "Delete", group = ActionGroup.Edit),
        a("share", "Share", "export", "pdf", "send"),
        a("timer", "Study timer", "pomodoro", "focus timer", group = ActionGroup.Study),
        a("search", "Search actions", "command palette", shortcut = "Ctrl+K", group = ActionGroup.App),
    )

    @Test
    fun findsByNameSynonymAndShortcut() {
        assertEquals("eraser", ActionSearch.search(list, "rubber").first().id)
        assertEquals("delete", ActionSearch.search(list, "bin").first().id)
        assertEquals("timer", ActionSearch.search(list, "pomodoro").first().id)
        assertEquals("share", ActionSearch.search(list, "export").first().id)
        assertEquals("search", ActionSearch.search(list, "ctrl+k").first().id)
        assertEquals("search", ActionSearch.search(list, "command").first().id)
    }

    @Test
    fun exactNameBeatsPrefixBeatsContains() {
        assertEquals(listOf("eraser", "pointEraser"), ActionSearch.search(list, "eraser").map { it.id })
        assertEquals("pen", ActionSearch.search(list, "pen").first().id)
        assertEquals("pen", ActionSearch.search(list, "PEN").first().id, "case is ignored")
    }

    @Test
    fun everyWordMustMatchAndAnEmptyQueryListsEverything() {
        assertEquals(listOf("pointEraser"), ActionSearch.search(list, "point eraser").map { it.id }.take(1))
        assertTrue(ActionSearch.search(list, "eraser zzz").isEmpty())
        assertEquals(list.size, ActionSearch.search(list, "").size)
        assertEquals(list.size, ActionSearch.search(list, "   ").size)
        assertTrue(ActionSearch.search(list, "qqqq").isEmpty())
    }
}
