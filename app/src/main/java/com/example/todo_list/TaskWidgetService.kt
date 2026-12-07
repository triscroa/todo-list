package com.example.todo_list

import android.content.Context
import android.content.Intent
import android.util.Log
import android.widget.RemoteViews
import android.widget.RemoteViewsService

// Fills the widget list on Android 11 and older.
// Android 12 and newer get their rows from TaskWidgetProvider.buildTaskList instead.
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
        val item = items.getOrNull(position)
            ?: return RemoteViews(context.packageName, R.layout.widget_task_item)
        return TaskWidgetProvider.buildRow(context, item)
    }

    override fun getLoadingView(): RemoteViews? = null

    override fun getViewTypeCount(): Int = 1

    override fun getItemId(position: Int): Long =
        items.getOrNull(position)?.task?.id?.toLong() ?: position.toLong()

    override fun hasStableIds(): Boolean = true
}
