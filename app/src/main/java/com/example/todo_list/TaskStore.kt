package com.example.todo_list

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
object TaskStore {

    private const val TAG = "TaskStore"
    private const val PREFS_NAME = "todo_widget_store"
    private const val KEY_TASKS = "tasks_json"
    private const val KEY_MODE = "widget_mode"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Synchronized
    fun save(context: Context, tasks: List<Task>) {
        try {
            val array = JSONArray()
            tasks.forEach { task ->
                array.put(
                    JSONObject()
                        .put("id", task.id)
                        .put("title", task.title)
                        .put("dueDate", task.dueDate)
                        .put("priority", task.priority)
                        .put("isCompleted", task.isCompleted)
                )
            }
            prefs(context).edit().putString(KEY_TASKS, array.toString()).apply()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save tasks for widget", e)
        }
    }

    @Synchronized
    fun load(context: Context): List<Task> {
        val raw = prefs(context).getString(KEY_TASKS, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            (0 until array.length()).map { i ->
                val obj = array.getJSONObject(i)
                Task(
                    id = obj.getInt("id"),
                    title = obj.getString("title"),
                    dueDate = obj.optString("dueDate", ""),
                    priority = obj.optString("priority", ""),
                    isCompleted = obj.optBoolean("isCompleted", false)
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "Stored widget data is corrupt; falling back to an empty list", e)
            emptyList()
        }
    }

    @Synchronized
    fun setCompleted(context: Context, taskId: Int, completed: Boolean): Boolean {
        val tasks = load(context).toMutableList()
        val index = tasks.indexOfFirst { it.id == taskId }
        if (index == -1) return false
        tasks[index] = tasks[index].copy(isCompleted = completed)
        save(context, tasks)
        return true
    }

    @Synchronized
    fun getMode(context: Context): WidgetMode {
        val name = prefs(context).getString(KEY_MODE, WidgetMode.TODAY.name)
        return try {
            WidgetMode.valueOf(name ?: WidgetMode.TODAY.name)
        } catch (e: IllegalArgumentException) {
            WidgetMode.TODAY
        }
    }

    @Synchronized
    fun setMode(context: Context, mode: WidgetMode) {
        prefs(context).edit().putString(KEY_MODE, mode.name).apply()
    }
}
