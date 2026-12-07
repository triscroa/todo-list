package com.example.todo_list

import android.content.Context
import android.os.Parcel
import android.os.Parcelable
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog

data class UnsavedTaskDraft(
    val isEditing: Boolean = false,
    val editingTaskId: Int = 0,
    val editingTaskCompleted: Boolean = false,
    val title: String = "",
    val dueDate: String = "",
    val priority: String = "Medium"
) : Parcelable {
    constructor(parcel: Parcel) : this(
        isEditing = parcel.readByte() != 0.toByte(),
        editingTaskId = parcel.readInt(),
        editingTaskCompleted = parcel.readByte() != 0.toByte(),
        title = parcel.readString().orEmpty(),
        dueDate = parcel.readString().orEmpty(),
        priority = parcel.readString().orEmpty().ifEmpty { "Medium" }
    )

    override fun writeToParcel(parcel: Parcel, flags: Int) {
        parcel.writeByte(if (isEditing) 1 else 0)
        parcel.writeInt(editingTaskId)
        parcel.writeByte(if (editingTaskCompleted) 1 else 0)
        parcel.writeString(title)
        parcel.writeString(dueDate)
        parcel.writeString(priority)
    }

    override fun describeContents(): Int = 0

    companion object CREATOR : Parcelable.Creator<UnsavedTaskDraft> {
        override fun createFromParcel(parcel: Parcel): UnsavedTaskDraft = UnsavedTaskDraft(parcel)
        override fun newArray(size: Int): Array<UnsavedTaskDraft?> = arrayOfNulls(size)
    }
}

object TaskDialogs {

    private val priorities = listOf("High", "Medium", "Low")

    fun showAddOrEditDialog(
        context: Context,
        existingTask: Task?,
        initialDraft: UnsavedTaskDraft? = null,
        onDraftChanged: (UnsavedTaskDraft?) -> Unit,
        onSave: (task: Task, isEdit: Boolean) -> Unit,
        onCancel: () -> Unit
    ): AlertDialog {
        val inflater = LayoutInflater.from(context)
        val view = inflater.inflate(R.layout.dialog_task_form, null, false)

        val etTitle: EditText = view.findViewById(R.id.etTaskTitle)
        val etDueDate: EditText = view.findViewById(R.id.etTaskDueDate)
        val actvPriority: AutoCompleteTextView = view.findViewById(R.id.actvTaskPriority)

        val adapter = ArrayAdapter(context, android.R.layout.simple_dropdown_item_1line, priorities)
        actvPriority.setAdapter(adapter)
        actvPriority.threshold = 0
        actvPriority.setOnClickListener { actvPriority.showDropDown() }

        val isEditMode = initialDraft?.isEditing ?: (existingTask != null)
        val targetId = initialDraft?.editingTaskId ?: (existingTask?.id ?: 0)
        val targetCompleted = initialDraft?.editingTaskCompleted ?: (existingTask?.isCompleted ?: false)

        val startingTitle = initialDraft?.title ?: (existingTask?.title ?: "")
        val startingDueDate = initialDraft?.dueDate ?: (existingTask?.dueDate ?: "")
        val startingPriority = initialDraft?.priority ?: (existingTask?.priority ?: "Medium")

        etTitle.setText(startingTitle)
        etDueDate.setText(startingDueDate)
        actvPriority.setText(startingPriority, false)

        fun currentDraft(): UnsavedTaskDraft = UnsavedTaskDraft(
            isEditing = isEditMode,
            editingTaskId = targetId,
            editingTaskCompleted = targetCompleted,
            title = etTitle.text.toString(),
            dueDate = etDueDate.text.toString(),
            priority = actvPriority.text.toString()
        )

        val textWatcher = object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: android.text.Editable?) {
                onDraftChanged(currentDraft())
            }
        }
        etTitle.addTextChangedListener(textWatcher)
        etDueDate.addTextChangedListener(textWatcher)
        actvPriority.addTextChangedListener(textWatcher)

        val dialogTitle = if (isEditMode) "Edit Task" else "New Task"
        val builder = AlertDialog.Builder(context)
            .setTitle(dialogTitle)
            .setView(view)
            .setPositiveButton("Save", null) // overridden below to prevent auto-dismiss on validation error
            .setNegativeButton("Cancel") { dialog, _ ->
                TaskLog.d("TaskDialog", "Cancelled ${if (isEditMode) "edit" else "add"} dialog")
                onDraftChanged(null)
                onCancel()
                dialog.dismiss()
            }
            .setOnCancelListener {
                TaskLog.d("TaskDialog", "Dismissed ${if (isEditMode) "edit" else "add"} dialog externally")
                onDraftChanged(null)
                onCancel()
            }

        val dialog = builder.create()
        dialog.setOnShowListener {
            val saveButton = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            saveButton.setOnClickListener {
                val title = etTitle.text.toString().trim()
                val dueDate = etDueDate.text.toString().trim()
                val priority = actvPriority.text.toString().trim()

                val validationError = validateFields(context, etTitle, etDueDate, actvPriority, title, dueDate, priority)
                if (validationError != null) {
                    TaskLog.w("TaskDialog", "Validation failed: $validationError")
                    Toast.makeText(context, validationError, Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }

                val normalizedPriority = priorities.firstOrNull {
                    it.equals(priority, ignoreCase = true)
                } ?: "Medium"

                val resultTask = Task(
                    id = if (isEditMode) targetId else 0,
                    title = title,
                    dueDate = dueDate,
                    priority = normalizedPriority,
                    isCompleted = targetCompleted
                )

                onDraftChanged(null)
                dialog.dismiss()
                onSave(resultTask, isEditMode)
            }
        }

        dialog.show()
        return dialog
    }

    private fun validateFields(
        context: Context,
        etTitle: EditText,
        etDueDate: EditText,
        actvPriority: AutoCompleteTextView,
        title: String,
        dueDate: String,
        priority: String
    ): String? {
        etTitle.error = null
        etDueDate.error = null
        actvPriority.error = null

        if (title.isEmpty()) {
            val msg = context.getString(R.string.error_empty_title)
            etTitle.error = msg
            etTitle.requestFocus()
            return msg
        }

        if (title.length > 100) {
            val msg = context.getString(R.string.error_title_too_long)
            etTitle.error = msg
            etTitle.requestFocus()
            return msg
        }

        if (dueDate.isEmpty()) {
            val msg = context.getString(R.string.error_empty_due_date)
            etDueDate.error = msg
            etDueDate.requestFocus()
            return msg
        }

        val validPriority = priorities.any { it.equals(priority, ignoreCase = true) }
        if (!validPriority) {
            val msg = context.getString(R.string.error_invalid_priority)
            actvPriority.error = msg
            actvPriority.requestFocus()
            return msg
        }

        return null
    }

    fun showTaskDetailDialog(
        context: Context,
        task: Task,
        onEditClick: (Task) -> Unit,
        onDeleteClick: (Task) -> Unit
    ) {
        val inflater = LayoutInflater.from(context)
        val view = inflater.inflate(R.layout.dialog_task_detail, null, false)

        view.findViewById<TextView>(R.id.tvDetailTitle).text = task.title
        view.findViewById<TextView>(R.id.tvDetailDueDate).text = "Due: ${task.dueDate}"
        view.findViewById<TextView>(R.id.tvDetailPriority).text = "Priority: ${task.priority}"
        view.findViewById<TextView>(R.id.tvDetailStatus).text =
            if (task.isCompleted) "Status: Completed" else "Status: Active"

        AlertDialog.Builder(context)
            .setTitle("Task Details")
            .setView(view)
            .setPositiveButton("Edit") { dialog, _ ->
                dialog.dismiss()
                onEditClick(task)
            }
            .setNeutralButton("Delete") { dialog, _ ->
                dialog.dismiss()
                onDeleteClick(task)
            }
            .setNegativeButton("Close") { dialog, _ ->
                dialog.dismiss()
            }
            .show()
    }
}