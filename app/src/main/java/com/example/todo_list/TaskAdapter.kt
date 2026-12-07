package com.example.todo_list

import android.graphics.Paint
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.AnimationUtils
import android.widget.CheckBox
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class TaskAdapter(
    private var tasks: MutableList<Task>,
    private val onTaskChecked: (Task) -> Unit,
    private val onTaskClicked: (Task) -> Unit
) : RecyclerView.Adapter<TaskAdapter.TaskViewHolder>() {

    inner class TaskViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val cbCompleted: CheckBox = itemView.findViewById(R.id.cbTaskCompleted)
        val tvTitle: TextView = itemView.findViewById(R.id.tvTaskTitle)
        val tvDueDate: TextView = itemView.findViewById(R.id.tvDueDate)
        val tvPriority: TextView = itemView.findViewById(R.id.tvPriorityBadge)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): TaskViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_task, parent, false)
        return TaskViewHolder(view)
    }

    override fun onBindViewHolder(holder: TaskViewHolder, position: Int) {
        val task = tasks[position]

        holder.tvTitle.text = task.title
        holder.tvDueDate.text = holder.itemView.context.getString(R.string.due_date, task.dueDate)
        holder.tvPriority.text = task.priority
        styleTag(holder.tvPriority, task.priority)

        holder.cbCompleted.setOnCheckedChangeListener(null)
        holder.cbCompleted.isChecked = task.isCompleted
        toggleStrikeThrough(holder.tvTitle, task.isCompleted)

        holder.cbCompleted.setOnCheckedChangeListener { checkBox, isChecked ->
            popCheck(checkBox)
            task.isCompleted = isChecked
            toggleStrikeThrough(holder.tvTitle, isChecked)
            onTaskChecked(task)
        }

        holder.itemView.setOnClickListener {
            onTaskClicked(task)
        }
    }

    override fun getItemCount(): Int = tasks.size

    fun getTaskAt(position: Int): Task = tasks[position]

    fun removeTaskAt(position: Int) {
        if (position in tasks.indices) {
            tasks.removeAt(position)
            notifyItemRemoved(position)
        }
    }

    fun updateTasks(newTasks: List<Task>) {
        tasks.clear()
        tasks.addAll(newTasks)
        notifyDataSetChanged()
    }

    /**
     * Colours the priority tag. High = orange, Medium = black, Low = outline.
     *
     * @param tag the priority tag
     * @param priority High, Medium or Low
     */
    private fun styleTag(tag: TextView, priority: String) {
        if (priority == "High") {
            tag.setBackgroundResource(R.drawable.bg_tag_high)
            tag.setTextColor(tag.context.getColor(R.color.ink))
        } else if (priority == "Medium") {
            tag.setBackgroundResource(R.drawable.bg_tag_medium)
            tag.setTextColor(tag.context.getColor(R.color.cream))
        } else {
            tag.setBackgroundResource(R.drawable.bg_tag_low)
            tag.setTextColor(tag.context.getColor(R.color.ink))
        }
    }

    /**
     * Makes the tick circle bounce (res/anim/pop_check.xml).
     *
     * @param checkBox the circle that was tapped
     */
    private fun popCheck(checkBox: View) {
        if (!AnimationHelper.animationsOn(checkBox.context)) {
            return
        }
        val pop = AnimationUtils.loadAnimation(checkBox.context, R.anim.pop_check)
        checkBox.startAnimation(pop)
    }

    /**
     * Crosses out and greys the title when a task is done.
     *
     * @param tvTitle the task title
     * @param isCompleted true if the task is done
     */
    private fun toggleStrikeThrough(tvTitle: TextView, isCompleted: Boolean) {
        if (isCompleted) {
            tvTitle.setTextColor(tvTitle.context.getColor(R.color.muted))
            tvTitle.paintFlags = tvTitle.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
        } else {
            tvTitle.setTextColor(tvTitle.context.getColor(R.color.ink))
            tvTitle.paintFlags = tvTitle.paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
        }
    }
}