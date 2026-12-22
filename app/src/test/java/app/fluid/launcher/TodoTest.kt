package app.fluid.launcher

import org.junit.Assert.assertEquals
import org.junit.Test

class TodoTest {
    private fun t(id: Long, done: Boolean = false) = Todo(id, "job $id", done)

    @Test fun savesAndLoads() {
        val l = listOf(Todo(1, "Buy \"milk\", eggs", false), Todo(2, "Gym", true))
        assertEquals(l, parseTodos(todosJson(l)))
    }
    @Test fun addTrimsAndSkipsBlank() {
        assertEquals(listOf("Call mum"), addTodo(emptyList(), "  Call mum ", 5).map { it.text })
        assertEquals(emptyList<Todo>(), addTodo(emptyList(), "   ", 5))
    }
    @Test fun addNeverReusesAnId() = assertEquals(listOf(5L, 6L), addTodo(listOf(t(5)), "x", 5).map { it.id })
    @Test fun strikeTogglesOnlyThatLine() =
        assertEquals(listOf(t(1), t(2, true)), strikeTodo(listOf(t(1), t(2)), 2))
    @Test fun aFullPageDropsStruckLinesFirstAndKeepsOrder() {
        assertEquals(listOf(1L, 3L, 4L), pageOf(listOf(t(1), t(2, true), t(3), t(4)), 3).map { it.id })
        assertEquals(listOf(1L, 2L), pageOf(listOf(t(1), t(2), t(3)), 2).map { it.id })
        assertEquals(listOf(2L, 3L), pageOf(listOf(t(1, true), t(2, true), t(3)), 2).map { it.id })
    }
}
