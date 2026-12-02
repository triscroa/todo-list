package com.example.todo_list

import android.content.Context
import android.content.Intent
import android.util.Log
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import androidx.core.content.ContextCompat

class TaskWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory =
        TaskRemoteViewsFactory(applicationContext)
}

class TaskRemoteViewsFactory(private val context: Context) : RemoteViewsService.RemoteViewsFactory {

    companion object {
        private const val TAG = "TaskRemoteViewsFactory"
    }

    private var items: List<WidgetItem> = emptyList()

    override fun onCreate() { }

    override fun onDataSetChanged() {
        items = try {
            WidgetTaskFilter.select(TaskStore.load(context), TaskStore.getMode(context))
        } catch (e: Exception) {
            Log.e(TAG, "Failed to load widget tasks", e)
            emptyList()
        }
    }

    override fun onDestroy() {
        items = emptyList()
    }

    override fun getCount(): Int = items.size

    override fun getViewAt(position: Int): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_task_item)
        val item = items.getOrNull(position) ?: return views
        val task = item.task

        views.setTextViewText(R.id.widget_item_title, task.title)

        val dueText = when {
            task.dueDate.isBlank() -> context.getString(R.string.widget_no_due_date)
            item.overdue -> context.getString(R.string.widget_overdue_format, task.dueDate)
            else -> context.getString(R.string.widget_due_format, task.dueDate)
        }
        views.setTextViewText(R.id.widget_item_due, dueText)
        views.setTextColor(
            R.id.widget_item_due,
            ContextCompat.getColor(
                context,
                if (item.overdue) R.color.widget_overdue else R.color.widget_text_secondary
            )
        )

        views.setTextViewText(R.id.widget_item_priority, task.priority)
        views.setTextColor(
            R.id.widget_item_priority,
            ContextCompat.getColor(context, priorityColor(task.priority))
        )

        val fillIn = Intent().putExtra(TaskWidgetProvider.EXTRA_TASK_ID, task.id)
        views.setOnClickFillInIntent(R.id.widget_item_check, fillIn)
        return views
    }

    private fun priorityColor(priority: String): Int = when (priority.trim().lowercase()) {
        "high" -> R.color.widget_priority_high
        "medium" -> R.color.widget_priority_medium
        "low" -> R.color.widget_priority_low
        else -> R.color.widget_text_secondary
    }

    override fun getLoadingView(): RemoteViews? = null

    override fun getViewTypeCount(): Int = 1

    override fun getItemId(position: Int): Long =
        items.getOrNull(position)?.task?.id?.toLong() ?: position.toLong()

    override fun hasStableIds(): Boolean = true
}
