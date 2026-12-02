package com.example.todo_list

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
enum class WidgetMode { TODAY, WEEK }
data class WidgetItem(val task: Task, val overdue: Boolean)
object WidgetTaskFilter {
    private const val DATE_PATTERN = "MMM d, yyyy"
    private const val WEEK_LENGTH_DAYS = 7
    fun parseDueDate(dueDate: String): Long? {
        return try {
            val format = SimpleDateFormat(DATE_PATTERN, Locale.US)
            format.isLenient = false
            format.parse(dueDate.trim())?.time
        } catch (e: Exception) {
            null
        }
    }

    fun startOfDay(timeMillis: Long): Long {
        val cal = Calendar.getInstance()
        cal.timeInMillis = timeMillis
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    fun select(
        tasks: List<Task>,
        mode: WidgetMode,
        now: Long = System.currentTimeMillis()
    ): List<WidgetItem> {
        val todayStart = startOfDay(now)
        val cal = Calendar.getInstance()
        cal.timeInMillis = todayStart
        cal.add(Calendar.DAY_OF_YEAR, if (mode == WidgetMode.TODAY) 1 else WEEK_LENGTH_DAYS)
        val windowEnd = cal.timeInMillis

        return tasks
            .filter { !it.isCompleted }
            .map { task -> Candidate(task, parseDueDate(task.dueDate)) }
            .filter { it.due == null || it.due < windowEnd }
            .sortedWith(
                compareBy<Candidate>(
                    { it.due ?: Long.MAX_VALUE },
                    { priorityRank(it.task.priority) }
                )
            )
            .map { WidgetItem(it.task, overdue = it.due != null && it.due < todayStart) }
    }

    private data class Candidate(val task: Task, val due: Long?)

    private fun priorityRank(priority: String): Int = when (priority.trim().lowercase()) {
        "high" -> 0
        "medium" -> 1
        "low" -> 2
        else -> 3
    }
}
