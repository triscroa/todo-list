package com.example.todo_list

import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetTaskFilterTest {
    private val now: Long = Calendar.getInstance().apply {
        clear()
        set(2026, Calendar.NOVEMBER, 28, 12, 0, 0)
    }.timeInMillis

    private val tasks = listOf(
        Task(1, "Overdue", "Nov 20, 2026", "High"),
        Task(2, "Today", "Nov 28, 2026", "Low"),
        Task(3, "This week", "Nov 30, 2026", "Medium"),
        Task(4, "Next week", "Dec 5, 2026", "High"),
        Task(5, "Done today", "Nov 28, 2026", "High", isCompleted = true),
        Task(6, "No date", "someday", "Low")
    )

    @Test
    fun parseDueDate_handlesValidAndInvalid() {
        assertNotNull(WidgetTaskFilter.parseDueDate("Nov 22, 2026"))
        assertNull(WidgetTaskFilter.parseDueDate("garbage"))
    }

    @Test
    fun todayMode_showsOverdueTodayAndUndated_notCompletedOrFuture() {
        val ids = WidgetTaskFilter.select(tasks, WidgetMode.TODAY, now).map { it.task.id }
        assertEquals(listOf(1, 2, 6), ids)
    }

    @Test
    fun weekMode_addsTasksWithinSevenDays() {
        val ids = WidgetTaskFilter.select(tasks, WidgetMode.WEEK, now).map { it.task.id }
        assertEquals(listOf(1, 2, 3, 6), ids)
    }

    @Test
    fun overdueFlag_onlySetForPastDueTasks() {
        val items = WidgetTaskFilter.select(tasks, WidgetMode.WEEK, now)
        assertTrue(items.first { it.task.id == 1 }.overdue)
        assertTrue(items.filter { it.task.id != 1 }.none { it.overdue })
    }
}
