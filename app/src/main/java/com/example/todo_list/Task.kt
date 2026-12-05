package com.example.todo_list

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "tasks")
data class Task(
    @PrimaryKey(autoGenerate = true)
    val id: Int = 0,

    @ColumnInfo(name = "title")
    val title: String,

    @ColumnInfo(name = "due_date")
    val dueDate: String,

    @ColumnInfo(name = "priority")
    val priority: String, // e.g., "High", "Medium", "Low"

    @ColumnInfo(name = "is_completed")
    var isCompleted: Boolean = false
)