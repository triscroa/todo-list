package com.example.todo_list

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import android.widget.RemoteViews
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat

class TaskWidgetProvider : AppWidgetProvider() {

    companion object {
        private const val TAG = "TaskWidgetProvider"

        const val ACTION_COMPLETE_TASK = "com.example.todo_list.action.COMPLETE_TASK"
        const val ACTION_TOGGLE_MODE = "com.example.todo_list.action.TOGGLE_MODE"
        const val EXTRA_TASK_ID = "com.example.todo_list.extra.TASK_ID"
        const val EXTRA_OPEN_ADD_TASK = "com.example.todo_list.extra.OPEN_ADD_TASK"

        private const val REQUEST_OPEN_APP = 0
        private const val REQUEST_ADD_TASK = 1
        private const val REQUEST_TOGGLE_MODE = 2
        private const val REQUEST_ROW_TEMPLATE = 3

        fun refreshAll(context: Context) {
            try {
                val appContext = context.applicationContext
                val manager = AppWidgetManager.getInstance(appContext)
                val ids = manager.getAppWidgetIds(
                    ComponentName(appContext, TaskWidgetProvider::class.java)
                )
                if (ids.isEmpty()) return
                ids.forEach { id -> manager.updateAppWidget(id, buildViews(appContext, id)) }
                // only older phones load the rows through TaskWidgetService
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                    manager.notifyAppWidgetViewDataChanged(ids, R.id.widget_list)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to refresh widgets", e)
            }
        }

        private fun buildViews(context: Context, appWidgetId: Int): RemoteViews {
            val mode = TaskStore.getMode(context)
            val items = WidgetTaskFilter.select(TaskStore.load(context), mode)
            val count = items.size
            val isToday = mode == WidgetMode.TODAY
            val views = RemoteViews(context.packageName, R.layout.widget_todo)

            views.setTextViewText(
                R.id.widget_title,
                context.getString(if (isToday) R.string.widget_title_today else R.string.widget_title_week)
            )
            views.setTextViewText(
                R.id.widget_subtitle,
                context.resources.getQuantityString(R.plurals.widget_task_count, count, count)
            )
            views.setTextViewText(
                R.id.widget_mode_button,
                context.getString(if (isToday) R.string.widget_show_week else R.string.widget_show_today)
            )
            views.setTextViewText(
                R.id.widget_empty,
                context.getString(if (isToday) R.string.widget_empty_today else R.string.widget_empty_week)
            )

            // Android 12 and newer: put the rows straight into the widget.
            // If the list comes from a service instead, newer Android holds back every
            // update to the widget, so the count and buttons stop refreshing.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                views.setRemoteAdapter(R.id.widget_list, buildTaskList(context, items))
            } else {
                val serviceIntent = Intent(context, TaskWidgetService::class.java).apply {
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                    data = Uri.parse(toUri(Intent.URI_INTENT_SCHEME))
                }
                views.setRemoteAdapter(R.id.widget_list, serviceIntent)
            }
            views.setEmptyView(R.id.widget_list, R.id.widget_empty)
            views.setOnClickPendingIntent(R.id.widget_title_area, openAppIntent(context, false))
            views.setOnClickPendingIntent(R.id.widget_add_button, openAppIntent(context, true))

            views.setOnClickPendingIntent(
                R.id.widget_mode_button,
                broadcastIntent(context, ACTION_TOGGLE_MODE, REQUEST_TOGGLE_MODE, mutable = false)
            )

            views.setPendingIntentTemplate(
                R.id.widget_list,
                broadcastIntent(context, ACTION_COMPLETE_TASK, REQUEST_ROW_TEMPLATE, mutable = true)
            )

            return views
        }

        /**
         * Makes the list of rows for the widget (Android 12 and newer).
         *
         * @param context any context
         * @param items the tasks to show
         * @return the rows, ready to put in the widget
         */
        @RequiresApi(Build.VERSION_CODES.S)
        private fun buildTaskList(context: Context, items: List<WidgetItem>): RemoteViews.RemoteCollectionItems {
            val builder = RemoteViews.RemoteCollectionItems.Builder()
            builder.setHasStableIds(true)
            builder.setViewTypeCount(1)
            for (item in items) {
                builder.addItem(item.task.id.toLong(), buildRow(context, item))
            }
            return builder.build()
        }

        /**
         * Makes one row of the widget list: title, due date, priority and the tick circle.
         * Used by buildTaskList and by TaskWidgetService on older phones.
         *
         * @param context any context
         * @param item the task to show
         * @return the row
         */
        fun buildRow(context: Context, item: WidgetItem): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_task_item)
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

            val fillIn = Intent().putExtra(EXTRA_TASK_ID, task.id)
            views.setOnClickFillInIntent(R.id.widget_item_check, fillIn)
            return views
        }

        private fun priorityColor(priority: String): Int = when (priority.trim().lowercase()) {
            "high" -> R.color.widget_priority_high
            "medium" -> R.color.widget_priority_medium
            "low" -> R.color.widget_priority_low
            else -> R.color.widget_text_secondary
        }

        private fun openAppIntent(context: Context, addTask: Boolean): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
                if (addTask) putExtra(EXTRA_OPEN_ADD_TASK, true)
            }
            return PendingIntent.getActivity(
                context,
                if (addTask) REQUEST_ADD_TASK else REQUEST_OPEN_APP,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun broadcastIntent(
            context: Context,
            action: String,
            requestCode: Int,
            mutable: Boolean
        ): PendingIntent {
            val intent = Intent(context, TaskWidgetProvider::class.java).setAction(action)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (mutable) PendingIntent.FLAG_MUTABLE else PendingIntent.FLAG_IMMUTABLE
            return PendingIntent.getBroadcast(context, requestCode, intent, flags)
        }
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        appWidgetIds.forEach { id ->
            appWidgetManager.updateAppWidget(id, buildViews(context, id))
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            appWidgetManager.notifyAppWidgetViewDataChanged(appWidgetIds, R.id.widget_list)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_COMPLETE_TASK -> {
                val taskId = intent.getIntExtra(EXTRA_TASK_ID, -1)
                if (taskId != -1) {
                    if (!TaskStore.setCompleted(context, taskId, true)) {
                        Log.w(TAG, "Task $taskId not found when completing from widget")
                    }
                    refreshAll(context)
                }
            }

            ACTION_TOGGLE_MODE -> {
                val next = if (TaskStore.getMode(context) == WidgetMode.TODAY) {
                    WidgetMode.WEEK
                } else {
                    WidgetMode.TODAY
                }
                TaskStore.setMode(context, next)
                refreshAll(context)
            }

            Intent.ACTION_DATE_CHANGED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED -> refreshAll(context)
        }
    }
}
