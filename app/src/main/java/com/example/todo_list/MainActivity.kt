package com.example.todo_list

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.ChipGroup
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private enum class FilterMode { ALL, ACTIVE, COMPLETED }
    private enum class SortMode { DEFAULT, PRIORITY_HIGH_FIRST, DUE_DATE_ASC, COMPLETION }

    private companion object {
        const val KEY_DRAFT = "key_unsaved_task_draft"
        const val KEY_FILTER = "key_filter_mode"
        const val KEY_SORT = "key_sort_mode"
    }

    private lateinit var taskAdapter: TaskAdapter
    private lateinit var rvTasks: RecyclerView
    private lateinit var tvEmptyState: TextView
    private lateinit var repository: TaskRepository

    private val allTasks = mutableListOf<Task>()
    private var currentFilter = FilterMode.ALL
    private var currentSort = SortMode.DEFAULT

    private var activeDraft: UnsavedTaskDraft? = null
    private var activeDialog: AlertDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        if (savedInstanceState != null) {
            currentFilter = savedInstanceState.getString(KEY_FILTER)
                ?.let { runCatching { FilterMode.valueOf(it) }.getOrNull() }
                ?: FilterMode.ALL
            currentSort = savedInstanceState.getString(KEY_SORT)
                ?.let { runCatching { SortMode.valueOf(it) }.getOrNull() }
                ?: SortMode.DEFAULT
            activeDraft = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                savedInstanceState.getParcelable(KEY_DRAFT, UnsavedTaskDraft::class.java)
            } else {
                @Suppress("DEPRECATION")
                savedInstanceState.getParcelable(KEY_DRAFT)
            }
        }

        rvTasks = findViewById(R.id.rvTasks)
        tvEmptyState = findViewById(R.id.tvEmptyState)
        val fabAddTask: FloatingActionButton = findViewById(R.id.fabAddTask)
        val chipGroupFilter: ChipGroup = findViewById(R.id.chipGroupFilter)
        val btnSortTasks: MaterialButton = findViewById(R.id.btnSortTasks)

        try {
            val db = AppDatabase.getInstance(applicationContext)
            repository = TaskRepository(db.taskDao())
        } catch (e: Exception) {
            TaskLog.e("MainActivity", "Failed to initialize Room database", e)
            showErrorSnackbar("Storage unavailable. Check logs for details.")
            return
        }

        setupRecyclerView()
        setupSwipeToDelete()
        setupFiltersAndSorting(chipGroupFilter, btnSortTasks)

        fabAddTask.setOnClickListener {
            openAddTaskHook()
        }

        loadTasksFromDatabase()
        handleWidgetIntent(intent)

        activeDraft?.let { draft ->
            restoreDraftDialog(draft)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_FILTER, currentFilter.name)
        outState.putString(KEY_SORT, currentSort.name)
        activeDraft?.let { draft ->
            outState.putParcelable(KEY_DRAFT, draft)
            TaskLog.d("LifecycleDraft", "Saved unsaved draft (isEdit=${draft.isEditing})")
        }
    }

    override fun onStop() {
        super.onStop()
        activeDialog?.dismiss()
        activeDialog = null
    }

    private fun restoreDraftDialog(draft: UnsavedTaskDraft) {
        val existing = if (draft.isEditing) {
            allTasks.find { it.id == draft.editingTaskId }
                ?: Task(
                    id = draft.editingTaskId,
                    title = draft.title,
                    dueDate = draft.dueDate,
                    priority = draft.priority,
                    isCompleted = draft.editingTaskCompleted
                )
        } else {
            null
        }
        launchTaskFormDialog(existingTask = existing, draft = draft)
    }

    private fun launchTaskFormDialog(existingTask: Task?, draft: UnsavedTaskDraft? = null) {
        activeDialog?.dismiss()
        activeDraft = draft ?: UnsavedTaskDraft(
            isEditing = existingTask != null,
            editingTaskId = existingTask?.id ?: 0,
            editingTaskCompleted = existingTask?.isCompleted ?: false,
            title = existingTask?.title ?: "",
            dueDate = existingTask?.dueDate ?: "",
            priority = existingTask?.priority ?: "Medium"
        )

        activeDialog = TaskDialogs.showAddOrEditDialog(
            context = this,
            existingTask = existingTask,
            initialDraft = activeDraft,
            onDraftChanged = { updatedDraft ->
                activeDraft = updatedDraft
            },
            onSave = { task, isEdit ->
                activeDraft = null
                activeDialog = null
                if (isEdit) {
                    onTaskUpdated(task)
                    Toast.makeText(this, "Task updated", Toast.LENGTH_SHORT).show()
                } else {
                    onTaskCreated(task)
                    Toast.makeText(this, "Task added", Toast.LENGTH_SHORT).show()
                }
            },
            onCancel = {
                activeDraft = null
                activeDialog = null
                Toast.makeText(this, "Changes discarded", Toast.LENGTH_SHORT).show()
            }
        )
    }

    private fun openTaskDetailView(task: Task) {
        TaskDialogs.showTaskDetailDialog(
            context = this,
            task = task,
            onEditClick = { targetTask ->
                openEditTaskHook(targetTask)
            },
            onDeleteClick = { targetTask ->
                val backup = allTasks.find { it.id == targetTask.id } ?: targetTask
                allTasks.removeAll { it.id == targetTask.id }
                refreshDisplayedTasks()
                onTaskDeleted(targetTask, backup)
                Snackbar.make(rvTasks, "Deleted \"${targetTask.title}\"", Snackbar.LENGTH_LONG)
                    .setAction("Undo") {
                        onTaskCreated(backup.copy(id = 0))
                    }
                    .show()
            }
        )
    }

    private fun loadTasksFromDatabase() {
        lifecycleScope.launch {
            repository.loadTasks(seedIfEmpty = true)
                .onSuccess { tasks ->
                    allTasks.clear()
                    allTasks.addAll(tasks)
                    refreshDisplayedTasks()
                    pushToWidget()
                    TaskLog.d("UI.LoadTasks", "Loaded ${tasks.size} tasks from Room")
                }
                .onFailure { error ->
                    TaskLog.e("UI.LoadTasks", "Failed to load tasks from Room", error)
                    updateEmptyState(allTasks.isEmpty())
                    showErrorSnackbar("Could not load tasks from database.")
                }
        }
    }

    // --- Home Screen Widget Integration ---

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleWidgetIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        if (::repository.isInitialized) {
            syncCompletionFromWidget()
        }
    }

    private fun handleWidgetIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra(TaskWidgetProvider.EXTRA_OPEN_ADD_TASK, false)) {
            intent.removeExtra(TaskWidgetProvider.EXTRA_OPEN_ADD_TASK)
            openAddTaskHook()
        }
    }

    private fun pushToWidget() {
        try {
            TaskStore.save(this, allTasks)
            TaskWidgetProvider.refreshAll(this)
            TaskLog.d("WidgetSync", "Pushed ${allTasks.size} tasks to widget store")
        } catch (e: Exception) {
            TaskLog.w("WidgetSync", "Failed to push tasks to widget", e)
        }
    }

    private fun syncCompletionFromWidget() {
        try {
            val stored = TaskStore.load(this).associateBy { it.id }
            val updatedTasks = mutableListOf<Task>()
            var changed = false

            allTasks.forEach { task ->
                val widgetCopy = stored[task.id]
                if (widgetCopy != null && widgetCopy.isCompleted != task.isCompleted) {
                    task.isCompleted = widgetCopy.isCompleted
                    updatedTasks.add(task)
                    changed = true
                }
            }

            if (changed) {
                refreshDisplayedTasks()
                lifecycleScope.launch {
                    updatedTasks.forEach { modifiedTask ->
                        repository.updateTask(modifiedTask)
                            .onFailure { error ->
                                TaskLog.e("WidgetSync", "Failed to persist widget toggle for id=${modifiedTask.id}", error)
                            }
                    }
                }
            }
        } catch (e: Exception) {
            TaskLog.w("WidgetSync", "Failed to sync completion state from widget", e)
        }
    }

    // --- RecyclerView, Swipe-to-Delete, Filtering & Sorting ---

    private fun setupRecyclerView() {
        taskAdapter = TaskAdapter(
            tasks = mutableListOf(),
            onTaskChecked = { task ->
                onTaskCompletionToggled(task)
            },
            onTaskClicked = { task ->
                openTaskDetailView(task)
            }
        )
        rvTasks.layoutManager = LinearLayoutManager(this)
        rvTasks.adapter = taskAdapter
    }

    private fun setupSwipeToDelete() {
        val swipeCallback = object : ItemTouchHelper.SimpleCallback(
            0,
            ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT
        ) {
            override fun onMove(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder
            ): Boolean = false

            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
                val position = viewHolder.bindingAdapterPosition
                if (position == RecyclerView.NO_POSITION) return

                val removedTask = taskAdapter.getTaskAt(position)
                val backupTask = allTasks.find { it.id == removedTask.id } ?: removedTask

                taskAdapter.removeTaskAt(position)
                allTasks.removeAll { it.id == removedTask.id }
                updateEmptyState(taskAdapter.itemCount == 0)

                onTaskDeleted(removedTask, backupTask)

                Snackbar.make(rvTasks, "Deleted \"${removedTask.title}\"", Snackbar.LENGTH_LONG)
                    .setAction("Undo") {
                        onTaskCreated(backupTask.copy(id = 0))
                    }
                    .show()
            }
        }
        ItemTouchHelper(swipeCallback).attachToRecyclerView(rvTasks)
    }

    private fun setupFiltersAndSorting(chipGroupFilter: ChipGroup, btnSortTasks: MaterialButton) {
        chipGroupFilter.setOnCheckedStateChangeListener { _, checkedIds ->
            currentFilter = when (checkedIds.firstOrNull()) {
                R.id.chipActive -> FilterMode.ACTIVE
                R.id.chipCompleted -> FilterMode.COMPLETED
                else -> FilterMode.ALL
            }
            refreshDisplayedTasks()
        }

        btnSortTasks.setOnClickListener {
            val options = arrayOf(
                "Default Order",
                "Priority (High to Low)",
                "Due Date (A–Z)",
                "Incomplete First"
            )
            AlertDialog.Builder(this)
                .setTitle("Sort Tasks By")
                .setItems(options) { _, which ->
                    currentSort = when (which) {
                        1 -> SortMode.PRIORITY_HIGH_FIRST
                        2 -> SortMode.DUE_DATE_ASC
                        3 -> SortMode.COMPLETION
                        else -> SortMode.DEFAULT
                    }
                    refreshDisplayedTasks()
                }
                .show()
        }
    }

    fun refreshDisplayedTasks() {
        val filtered = when (currentFilter) {
            FilterMode.ALL -> allTasks.toList()
            FilterMode.ACTIVE -> allTasks.filter { !it.isCompleted }
            FilterMode.COMPLETED -> allTasks.filter { it.isCompleted }
        }

        val sorted = when (currentSort) {
            SortMode.DEFAULT -> filtered
            SortMode.PRIORITY_HIGH_FIRST -> filtered.sortedBy { priorityRank(it.priority) }
            SortMode.DUE_DATE_ASC -> filtered.sortedBy { it.dueDate.lowercase() }
            SortMode.COMPLETION -> filtered.sortedBy { it.isCompleted }
        }

        taskAdapter.updateTasks(sorted)
        updateEmptyState(sorted.isEmpty())
    }

    private fun priorityRank(priority: String): Int = when (priority.trim().lowercase()) {
        "high" -> 0
        "medium" -> 1
        "low" -> 2
        else -> 3
    }

    private fun updateEmptyState(isEmpty: Boolean) {
        if (isEmpty) {
            tvEmptyState.visibility = View.VISIBLE
            rvTasks.visibility = View.GONE
        } else {
            tvEmptyState.visibility = View.GONE
            rvTasks.visibility = View.VISIBLE
        }
    }

    private fun showErrorSnackbar(message: String) {
        Snackbar.make(rvTasks, message, Snackbar.LENGTH_LONG).show()
    }

    // --- Group CRUD Integration Hooks (Room + Widget Sync) ---

    fun onTaskCreated(newTask: Task) {
        lifecycleScope.launch {
            repository.insertTask(newTask)
                .onSuccess { savedTask ->
                    allTasks.removeAll { it.id == savedTask.id && savedTask.id != 0 }
                    allTasks.add(savedTask)
                    refreshDisplayedTasks()
                    pushToWidget()
                }
                .onFailure { error ->
                    TaskLog.e("UI.CreateTask", "Failed to insert task '${newTask.title}'", error)
                    showErrorSnackbar("Could not save \"${newTask.title}\".")
                }
        }
    }

    fun onTaskUpdated(updatedTask: Task) {
        lifecycleScope.launch {
            repository.updateTask(updatedTask)
                .onSuccess {
                    val index = allTasks.indexOfFirst { it.id == updatedTask.id }
                    if (index != -1) {
                        allTasks[index] = updatedTask
                    } else {
                        allTasks.add(updatedTask)
                    }
                    refreshDisplayedTasks()
                    pushToWidget()
                }
                .onFailure { error ->
                    TaskLog.e("UI.UpdateTask", "Failed to update task id=${updatedTask.id}", error)
                    showErrorSnackbar("Could not update \"${updatedTask.title}\".")
                }
        }
    }

    fun onTaskDeleted(deletedTask: Task, backupTask: Task = deletedTask) {
        lifecycleScope.launch {
            repository.deleteTask(deletedTask)
                .onSuccess {
                    pushToWidget()
                }
                .onFailure { error ->
                    TaskLog.e("UI.DeleteTask", "Failed to delete task id=${deletedTask.id}", error)
                    allTasks.add(backupTask)
                    refreshDisplayedTasks()
                    showErrorSnackbar("Could not delete \"${deletedTask.title}\".")
                }
        }
    }

    private fun onTaskCompletionToggled(task: Task) {
        val index = allTasks.indexOfFirst { it.id == task.id }
        if (index != -1) {
            allTasks[index].isCompleted = task.isCompleted
        }
        if (currentFilter != FilterMode.ALL) {
            refreshDisplayedTasks()
        }
        pushToWidget()

        lifecycleScope.launch {
            repository.updateTask(task)
                .onFailure { error ->
                    TaskLog.e("UI.ToggleTask", "Failed to update completion for id=${task.id}", error)
                    showErrorSnackbar("Could not save completion change.")
                }
        }
    }

    private fun openAddTaskHook() {
        launchTaskFormDialog(existingTask = null)
    }

    private fun openEditTaskHook(task: Task) {
        launchTaskFormDialog(existingTask = task)
    }
}