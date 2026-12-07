package com.example.todo_list

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.animation.Animation
import android.view.animation.AnimationUtils
import android.view.animation.DecelerateInterpolator
import android.view.animation.TranslateAnimation
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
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

    private companion object {
        const val KEY_DRAFT = "key_unsaved_task_draft"
        const val KEY_FILTER = "key_filter_mode"
        const val KEY_SORT = "key_sort_mode"
    }

    private lateinit var taskAdapter: TaskAdapter
    private lateinit var rvTasks: RecyclerView
    private lateinit var tvEmptyState: TextView
    private lateinit var repository: TaskRepository

    // redesign views: star background and the counter card
    private lateinit var starfield: StarfieldView
    private lateinit var readoutCard: View
    private lateinit var tvLeftCount: TextView
    private lateinit var tvLeftLabel: TextView
    private lateinit var tvDoneLabel: TextView
    private lateinit var ivPlanet: ImageView
    private lateinit var ivRocket: ImageView
    private lateinit var meter: LinearLayout

    private val allTasks = mutableListOf<Task>()

    // counts from the last update, used to tell if a task was just ticked
    private var lastTotal = -1
    private var lastDone = -1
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

        starfield = findViewById(R.id.starfield)
        readoutCard = findViewById(R.id.readout)
        tvLeftCount = findViewById(R.id.tvLeftCount)
        tvLeftLabel = findViewById(R.id.tvLeftLabel)
        tvDoneLabel = findViewById(R.id.tvDoneLabel)
        ivPlanet = findViewById(R.id.ivPlanet)
        ivRocket = findViewById(R.id.ivRocket)
        meter = findViewById(R.id.meter)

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

        // move the stars a bit when the list scrolls
        rvTasks.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                starfield.scrollStars(dy)
            }
        })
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

            // orange Delete box behind the card while swiping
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

        // the sort is kept when the phone turns, so show it on the button again
        showSortOnButton(btnSortTasks)
        btnSortTasks.setOnClickListener { showSortSheet(btnSortTasks) }
    }

    /**
     * Opens the Sort menu at the bottom of the screen.
     *
     * @param btnSortTasks the Sort button
     */
    private fun showSortSheet(btnSortTasks: MaterialButton) {
        val sheet = BottomSheetDialog(this, R.style.SortSheetTheme)
        val view = layoutInflater.inflate(R.layout.sheet_sort, null)

        setupSortPad(view, R.id.pad0, R.id.padNum0, R.id.padLabel0, SortMode.DEFAULT, sheet, btnSortTasks)
        setupSortPad(view, R.id.pad1, R.id.padNum1, R.id.padLabel1, SortMode.PRIORITY_HIGH_FIRST, sheet, btnSortTasks)
        setupSortPad(view, R.id.pad2, R.id.padNum2, R.id.padLabel2, SortMode.DUE_DATE_ASC, sheet, btnSortTasks)
        setupSortPad(view, R.id.pad3, R.id.padNum3, R.id.padLabel3, SortMode.COMPLETION, sheet, btnSortTasks)

        sheet.setContentView(view)
        sheet.show()
    }

    /**
     * Sets up one button in the Sort menu. The current sort is highlighted.
     *
     * @param view the menu layout
     * @param padId the button
     * @param numId the number on the button
     * @param labelId the text on the button
     * @param mode which sort this button is
     * @param sheet the menu
     * @param btnSortTasks the Sort button
     */
    private fun setupSortPad(
        view: View, padId: Int, numId: Int, labelId: Int,
        mode: SortMode, sheet: BottomSheetDialog, btnSortTasks: MaterialButton
    ) {
        val pad = view.findViewById<View>(padId)
        val number = view.findViewById<TextView>(numId)
        val label = view.findViewById<TextView>(labelId)

        if (mode == currentSort) {
            pad.setBackgroundResource(R.drawable.bg_pad_on)
            number.setTextColor(getColor(R.color.signal))
            label.setTextColor(getColor(R.color.ink))
        }

        pad.setOnClickListener {
            currentSort = mode
            showSortOnButton(btnSortTasks)
            refreshDisplayedTasks()
            sheet.dismiss()
        }
    }

    /**
     * Writes the current sort on the Sort button. The button turns cream
     * when the list is sorted, and goes back to "Sort" for the default order.
     *
     * @param btnSortTasks the Sort button
     */
    private fun showSortOnButton(btnSortTasks: MaterialButton) {
        if (currentSort == SortMode.PRIORITY_HIGH_FIRST) {
            btnSortTasks.text = getString(R.string.sort_priority)
        } else if (currentSort == SortMode.DUE_DATE_ASC) {
            btnSortTasks.text = getString(R.string.sort_due_date)
        } else if (currentSort == SortMode.COMPLETION) {
            btnSortTasks.text = getString(R.string.sort_todo_first)
        } else {
            btnSortTasks.text = getString(R.string.sort)
        }

        if (currentSort == SortMode.DEFAULT) {
            btnSortTasks.setBackgroundResource(R.drawable.bg_sort)
            btnSortTasks.setTextColor(getColor(R.color.cream))
        } else {
            btnSortTasks.setBackgroundResource(R.drawable.bg_sort_on)
            btnSortTasks.setTextColor(getColor(R.color.ink))
        }
    }

    /**
     * Spins the orbit picture on the counter card (res/anim/spin_orbit.xml).
     */
    private fun spinOrbit() {
        if (!AnimationHelper.animationsOn(this)) {
            return
        }
        val orbit = findViewById<ImageView>(R.id.ivOrbit)
        val spin = AnimationUtils.loadAnimation(applicationContext, R.anim.spin_orbit)
        orbit.startAnimation(spin)
    }

    /**
     * Draws an orange box that says Delete behind a card being swiped.
     *
     * @param canvas canvas to draw on
     * @param card the card being swiped
     * @param swipeDistance how far it moved, more than 0 = right
     */
    private fun drawDeletePanel(canvas: Canvas, card: View, swipeDistance: Float) {
        if (swipeDistance == 0f) {
            return
        }
        val dp = resources.displayMetrics.density

        val panelPaint = Paint()
        panelPaint.color = getColor(R.color.signal)
        panelPaint.isAntiAlias = true
        val bottom = card.bottom - 10 * dp
        canvas.drawRoundRect(card.left.toFloat(), card.top.toFloat(), card.right.toFloat(), bottom,
            20 * dp, 20 * dp, panelPaint)

        val textPaint = Paint()
        textPaint.color = getColor(R.color.ink)
        textPaint.isAntiAlias = true
        textPaint.textSize = 17 * dp
        val textY = (card.top + bottom) / 2 + 6 * dp
        val word = getString(R.string.delete)

        // put the word on the side that is showing
        if (swipeDistance > 0) {
            canvas.drawText(word, card.left + 24 * dp, textY, textPaint)
        } else {
            textPaint.textAlign = Paint.Align.RIGHT
            canvas.drawText(word, card.right - 24 * dp, textY, textPaint)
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
        updateReadout()
    }

    /**
     * Updates the counter card: tasks left, the done count, the bars and the rocket.
     */
    private fun updateReadout() {
        val total = allTasks.size
        val done = allTasks.count { it.isCompleted }
        val left = total - done
        val allDone = total > 0 && left == 0

        // only animate if one more task got ticked (not when the app opens or after a delete)
        val justTicked = total == lastTotal && done == lastDone + 1
        lastTotal = total
        lastDone = done

        tvLeftCount.text = left.toString().padStart(2, '0')
        tvDoneLabel.text = getString(R.string.done_count, done, total)

        if (allDone) {
            tvLeftLabel.text = getString(R.string.all_clear)
        } else if (left == 1) {
            tvLeftLabel.text = getString(R.string.task_to_go)
        } else {
            tvLeftLabel.text = getString(R.string.tasks_to_go)
        }

        colorReadout(allDone)
        buildMeter(total, done, justTicked)

        // wait until the bars have their size before moving the rocket
        meter.post {
            moveRocket(total, done, justTicked)
        }
    }

    /**
     * Makes the card orange with black text when all tasks are done.
     *
     * @param allDone true if every task is done
     */
    private fun colorReadout(allDone: Boolean) {
        if (allDone) {
            readoutCard.backgroundTintList = ColorStateList.valueOf(getColor(R.color.signal))
            tvLeftCount.setTextColor(getColor(R.color.ink))
            tvLeftLabel.setTextColor(getColor(R.color.ink))
            tvDoneLabel.setTextColor(getColor(R.color.ink))
            // orange planet on an orange card can't be seen, so make it black
            ivPlanet.imageTintList = ColorStateList.valueOf(getColor(R.color.ink))
        } else {
            readoutCard.backgroundTintList = null
            tvLeftCount.setTextColor(getColor(R.color.signal_hot))
            tvLeftLabel.setTextColor(getColor(R.color.cream))
            tvDoneLabel.setTextColor(getColor(R.color.muted_light))
            ivPlanet.imageTintList = null
        }
    }

    /**
     * Adds one bar per task. Done = orange, not done = dark.
     *
     * @param total number of tasks
     * @param done number of done tasks
     * @param justTicked true if a task was just ticked
     */
    private fun buildMeter(total: Int, done: Int, justTicked: Boolean) {
        meter.removeAllViews()
        val gap = resources.getDimensionPixelSize(R.dimen.bar_gap)

        for (i in 0 until total) {
            val bar = View(this)
            if (done == total) {
                bar.setBackgroundResource(R.drawable.bg_meter_ink)
            } else if (i < done) {
                bar.setBackgroundResource(R.drawable.bg_meter_on)
            } else {
                bar.setBackgroundResource(R.drawable.bg_meter_off)
            }

            // width 0 and weight 1 so all bars are the same width
            val params = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            if (i > 0) {
                params.marginStart = gap
            }
            meter.addView(bar, params)

            // the bar that just turned orange grows in
            if (justTicked && i == done - 1 && AnimationHelper.animationsOn(this)) {
                val grow = AnimationUtils.loadAnimation(applicationContext, R.anim.grow_bar)
                bar.startAnimation(grow)
            }
        }
    }

    /**
     * Moves the rocket to the end of the orange bars. If the last task was
     * just ticked, the rocket launches.
     *
     * @param total number of tasks
     * @param done number of done tasks
     * @param justTicked true if a task was just ticked
     */
    private fun moveRocket(total: Int, done: Int, justTicked: Boolean) {
        ivRocket.clearAnimation()
        val animate = justTicked && AnimationHelper.animationsOn(this)

        // no rocket if there are no tasks, or if it already launched
        if (total == 0 || (done == total && !animate)) {
            ivRocket.visibility = View.INVISIBLE
            return
        }
        ivRocket.visibility = View.VISIBLE

        // find where the orange bars end
        val gap = resources.getDimensionPixelSize(R.dimen.bar_gap)
        val barWidth = (meter.width - gap * (total - 1)) / total.toFloat()
        var end = ivRocket.width.toFloat()
        if (done > 0) {
            end = done * barWidth + (done - 1) * gap
        }

        val oldX = ivRocket.translationX
        val newX = end - ivRocket.width
        ivRocket.translationX = newX

        if (!animate) {
            return
        }

        // slide from the old spot to the new one. this is made in code and not
        // in res/anim because the distance is only known while the app runs
        val slide = TranslateAnimation(oldX - newX, 0f, 0f, 0f)
        slide.duration = 400
        slide.interpolator = DecelerateInterpolator()

        // after sliding to the end, launch (res/anim/rocket_launch.xml)
        if (done == total) {
            slide.setAnimationListener(object : Animation.AnimationListener {
                override fun onAnimationStart(animation: Animation) {}

                override fun onAnimationEnd(animation: Animation) {
                    // don't launch if a task got unticked in the meantime
                    if (allTasks.all { it.isCompleted }) {
                        val launch = AnimationUtils.loadAnimation(applicationContext, R.anim.rocket_launch)
                        starfield.launch()
                        ivRocket.startAnimation(launch)
                    }
                }

                override fun onAnimationRepeat(animation: Animation) {}
            })
        }
        ivRocket.startAnimation(slide)
    }

    private fun priorityRank(priority: String): Int = when (priority.trim().lowercase()) {
        "high" -> 0
        "medium" -> 1
        "low" -> 2
        else -> 3
    }

    /**
     * Shows a message instead of the list when it's empty.
     *
     * @param isEmpty true if no tasks are showing
     */
    private fun updateEmptyState(isEmpty: Boolean) {
        if (allTasks.isEmpty()) {
            tvEmptyState.text = getString(R.string.empty_no_tasks)
        } else if (currentFilter == FilterMode.COMPLETED) {
            tvEmptyState.text = getString(R.string.empty_no_completed)
        } else {
            tvEmptyState.text = getString(R.string.empty_none_active)
        }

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
        launchTaskFormDialog(existingTask = null)
    }

    private fun openEditTaskHook(task: Task) {
        launchTaskFormDialog(existingTask = task)
    }
}