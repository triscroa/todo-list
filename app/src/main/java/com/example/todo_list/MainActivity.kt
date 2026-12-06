package com.example.todo_list

import android.animation.ObjectAnimator
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Bundle
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.ChipGroup
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private enum class FilterMode { ALL, ACTIVE, COMPLETED }
    private enum class SortMode { DEFAULT, PRIORITY_HIGH_FIRST, DUE_DATE_ASC, COMPLETION }

    private lateinit var taskAdapter: TaskAdapter
    private lateinit var rvTasks: RecyclerView
    private lateinit var tvEmptyState: TextView
    private lateinit var repository: TaskRepository

    // keep master list in memory for instant filtering/sorting while room stores persistent state
    private val allTasks = mutableListOf<Task>()
    private var lastTotal = -1
    private var lastDone = -1
    private var currentFilter = FilterMode.ALL
    private var currentSort = SortMode.DEFAULT

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        rvTasks = findViewById(R.id.rvTasks)
        tvEmptyState = findViewById(R.id.tvEmptyState)
        val fabAddTask: FloatingActionButton = findViewById(R.id.fabAddTask)
        val chipGroupFilter: ChipGroup = findViewById(R.id.chipGroupFilter)
        val btnSortTasks: MaterialButton = findViewById(R.id.btnSortTasks)

        // guard database startup so initialization errors log cleanly instead of crashing
        try {
            val db = AppDatabase.getInstance(applicationContext)
            repository = TaskRepository(db.taskDao())
        } catch (e: Exception) {
            TaskLog.e("MainActivity", "Failed to initialize Room database", e)
            showErrorSnackbar("Storage unavailable. Check logs for details.")
            return
        }

        spinOrbit()

        setupRecyclerView()
        setupSwipeToDelete()
        setupFiltersAndSorting(chipGroupFilter, btnSortTasks)

        fabAddTask.setOnClickListener {
            openAddTaskHook()
        }

        loadTasksFromDatabase()
        handleWidgetIntent(intent)
    }

    // load persisted tasks in background via lifecycleScope and push initial state to widget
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
                openEditTaskHook(task)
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

            // draw the orange Delete panel behind the card while swiping
            override fun onChildDraw(
                c: Canvas, recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder,
                dX: Float, dY: Float, actionState: Int, isCurrentlyActive: Boolean
            ) {
                drawDeletePanel(c, viewHolder.itemView, dX)
                super.onChildDraw(c, recyclerView, viewHolder, dX, dY, actionState, isCurrentlyActive)
            }

            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
                val position = viewHolder.bindingAdapterPosition
                if (position == RecyclerView.NO_POSITION) return

                val removedTask = taskAdapter.getTaskAt(position)
                val backupTask = allTasks.find { it.id == removedTask.id } ?: removedTask

                taskAdapter.removeTaskAt(position)
                allTasks.removeAll { it.id == removedTask.id }
                updateEmptyState(taskAdapter.itemCount == 0)
                updateReadout()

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

        btnSortTasks.setOnClickListener { showSortSheet(btnSortTasks) }
    }

    // opens the Sort by menu from the bottom of the screen
    private fun showSortSheet(btnSortTasks: MaterialButton) {
        val sheet = BottomSheetDialog(this, R.style.SortSheetTheme)
        val view = layoutInflater.inflate(R.layout.sheet_sort, null)

        setupSortPad(view, R.id.pad0, R.id.padNum0, R.id.padLabel0, SortMode.DEFAULT, "Sort", sheet, btnSortTasks)
        setupSortPad(view, R.id.pad1, R.id.padNum1, R.id.padLabel1, SortMode.PRIORITY_HIGH_FIRST, "Priority", sheet, btnSortTasks)
        setupSortPad(view, R.id.pad2, R.id.padNum2, R.id.padLabel2, SortMode.DUE_DATE_ASC, "Due date", sheet, btnSortTasks)
        setupSortPad(view, R.id.pad3, R.id.padNum3, R.id.padLabel3, SortMode.COMPLETION, "To-do first", sheet, btnSortTasks)

        sheet.setContentView(view)
        sheet.show()
    }

    // sets up one sort option: highlights it if it's picked, and handles the tap
    private fun setupSortPad(
        view: View, padId: Int, numId: Int, labelId: Int,
        mode: SortMode, buttonText: String,
        sheet: BottomSheetDialog, btnSortTasks: MaterialButton
    ) {
        val pad = view.findViewById<View>(padId)
        val number = view.findViewById<TextView>(numId)
        val label = view.findViewById<TextView>(labelId)

        if (mode == currentSort) {
            pad.setBackgroundResource(R.drawable.bg_pad_on)
            number.setTextColor(getColor(R.color.signal_hot))
            label.setTextColor(getColor(R.color.cream))
        }

        pad.setOnClickListener {
            currentSort = mode
            btnSortTasks.text = buttonText
            if (mode == SortMode.DEFAULT) {
                btnSortTasks.setBackgroundResource(R.drawable.bg_sort)
                btnSortTasks.setTextColor(getColor(R.color.ink))
            } else {
                btnSortTasks.setBackgroundResource(R.drawable.bg_sort_on)
                btnSortTasks.setTextColor(getColor(R.color.cream))
            }
            refreshDisplayedTasks()
            sheet.dismiss()
        }
    }

    // slowly spins the orbit picture on the counter card (one turn per minute)
    private fun spinOrbit() {
        val orbit = findViewById<ImageView>(R.id.ivOrbit)
        val spin = ObjectAnimator.ofFloat(orbit, "rotation", 0f, 360f)
        spin.duration = 60000
        spin.repeatCount = ObjectAnimator.INFINITE
        spin.interpolator = LinearInterpolator()
        spin.start()
    }

    // draws an orange rounded box with the word Delete
    private fun drawDeletePanel(c: Canvas, card: View, dX: Float) {
        if (dX == 0f) return
        val dp = resources.displayMetrics.density

        val panelPaint = Paint()
        panelPaint.color = getColor(R.color.signal)
        panelPaint.isAntiAlias = true
        val bottom = card.bottom - 10 * dp
        c.drawRoundRect(card.left.toFloat(), card.top.toFloat(), card.right.toFloat(), bottom, 20 * dp, 20 * dp, panelPaint)

        val textPaint = Paint()
        textPaint.color = getColor(R.color.ink)
        textPaint.isAntiAlias = true
        textPaint.textSize = 17 * dp
        val textY = (card.top + bottom) / 2 + 6 * dp
        if (dX > 0) {
            c.drawText("Delete", card.left + 24 * dp, textY, textPaint)
        } else {
            textPaint.textAlign = Paint.Align.RIGHT
            c.drawText("Delete", card.right - 24 * dp, textY, textPaint)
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
        if (allTasks.isEmpty()) {
            tvEmptyState.text = "No tasks yet. Tap + to add one."
        } else if (currentFilter == FilterMode.COMPLETED) {
            tvEmptyState.text = "Nothing finished yet. Tick a task off and it lands here."
        } else {
            tvEmptyState.text = "All clear. Tap + to add a task."
        }
        updateEmptyState(sorted.isEmpty())
        updateReadout()
    }

    // updates the counter card: tasks left, done count and the progress bars
    private fun updateReadout() {
        val total = allTasks.size
        val done = allTasks.count { it.isCompleted }
        val left = total - done

        val card = findViewById<View>(R.id.readout)
        val tvCount = findViewById<TextView>(R.id.tvLeftCount)
        val tvLeft = findViewById<TextView>(R.id.tvLeftLabel)
        val tvDone = findViewById<TextView>(R.id.tvDoneLabel)

        tvCount.text = left.toString().padStart(2, '0')
        tvDone.text = "$done of $total done"

        val allDone = total > 0 && left == 0
        if (allDone) {
            tvLeft.text = "All clear"
            card.backgroundTintList = ColorStateList.valueOf(getColor(R.color.signal))
            tvCount.setTextColor(getColor(R.color.ink))
            tvLeft.setTextColor(getColor(R.color.ink))
            tvDone.setTextColor(getColor(R.color.ink))
        } else {
            tvLeft.text = if (left == 1) "task to go" else "tasks to go"
            card.backgroundTintList = null
            tvCount.setTextColor(getColor(R.color.signal_hot))
            tvLeft.setTextColor(getColor(R.color.cream))
            tvDone.setTextColor(getColor(R.color.muted_light))
        }

        // only animate when one more task got ticked (not on app start or delete)
        val justTicked = total == lastTotal && done == lastDone + 1
        lastTotal = total
        lastDone = done

        val meter = findViewById<LinearLayout>(R.id.meter)
        meter.removeAllViews()
        val gap = (6 * resources.displayMetrics.density).toInt()
        for (i in 0 until total) {
            val bar = View(this)
            if (allDone) {
                bar.setBackgroundResource(R.drawable.bg_meter_ink)
            } else if (i < done) {
                bar.setBackgroundResource(R.drawable.bg_meter_on)
            } else {
                bar.setBackgroundResource(R.drawable.bg_meter_off)
            }
            val params = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            if (i > 0) params.marginStart = gap
            meter.addView(bar, params)

            // the bar that just filled grows in from the left
            if (justTicked && i == done - 1) {
                bar.pivotX = 0f
                bar.scaleX = 0f
                bar.animate().scaleX(1f).setDuration(400).start()
            }
        }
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
        } else {
            updateReadout()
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
        // TODO: Launch Add Task screen/dialog and pass resulting Task to onTaskCreated(task)
        Toast.makeText(this, "Hook: Open Add Task UI", Toast.LENGTH_SHORT).show()
    }

    private fun openEditTaskHook(task: Task) {
        // TODO: Launch Edit Task screen/dialog with task and pass updated Task to onTaskUpdated(task)
        Toast.makeText(this, "Hook: Edit \"${task.title}\"", Toast.LENGTH_SHORT).show()
    }
}