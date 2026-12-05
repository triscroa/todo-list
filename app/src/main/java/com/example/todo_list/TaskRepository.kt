package com.example.todo_list

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class TaskRepository(private val taskDao: TaskDao) {

    // load all tasks on io thread and seed starter rows only when the table is empty
    suspend fun loadTasks(seedIfEmpty: Boolean = true): Result<List<Task>> =
        withContext(Dispatchers.IO) {
            try {
                var tasks = taskDao.getAllTasks()

                if (tasks.isEmpty() && seedIfEmpty) {
                    val starterTasks = listOf(
                        Task(
                            title = "Design Main UI",
                            dueDate = "2026-12-06",
                            priority = "High",
                            isCompleted = false
                        ),
                        Task(
                            title = "Connect Local Database",
                            dueDate = "2026-12-08",
                            priority = "Medium",
                            isCompleted = false
                        ),
                        Task(
                            title = "Test Swipe-to-Delete",
                            dueDate = "2026-12-10",
                            priority = "Low",
                            isCompleted = true
                        )
                    )
                    taskDao.insertAll(starterTasks)
                    tasks = taskDao.getAllTasks()
                    TaskLog.d("LoadTasks", "Seeded ${tasks.size} starter tasks into SQLite")
                } else {
                    TaskLog.d("LoadTasks", "Loaded ${tasks.size} tasks from SQLite")
                }

                Result.success(tasks)
            } catch (e: Exception) {
                TaskLog.e("LoadTasks", "Failed to load tasks from SQLite", e)
                Result.failure(e)
            }
        }

    // insert a task and return a copy populated with the generated primary key id
    suspend fun insertTask(task: Task): Result<Task> = withContext(Dispatchers.IO) {
        try {
            val rowId = taskDao.insertTask(task)
            val savedTask = if (task.id == 0 && rowId > 0) {
                task.copy(id = rowId.toInt())
            } else {
                task
            }
            TaskLog.d("InsertTask", "Inserted task id=${savedTask.id}, title='${savedTask.title}'")
            Result.success(savedTask)
        } catch (e: Exception) {
            TaskLog.e("InsertTask", "Failed to insert task '${task.title}'", e)
            Result.failure(e)
        }
    }

    // update an existing task row (fields, priority, due date, or completion state)
    suspend fun updateTask(task: Task): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val rowsUpdated = taskDao.updateTask(task)
            if (rowsUpdated == 0) {
                TaskLog.w("UpdateTask", "No rows updated for task id=${task.id}")
            } else {
                TaskLog.d("UpdateTask", "Updated task id=${task.id} ($rowsUpdated row)")
            }
            Result.success(Unit)
        } catch (e: Exception) {
            TaskLog.e("UpdateTask", "Failed to update task id=${task.id}", e)
            Result.failure(e)
        }
    }

    // delete a task row from sqlite for swipe-to-delete and edit/delete flows
    suspend fun deleteTask(task: Task): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val rowsDeleted = taskDao.deleteTask(task)
            if (rowsDeleted == 0) {
                TaskLog.w("DeleteTask", "No rows deleted for task id=${task.id}")
            } else {
                TaskLog.d("DeleteTask", "Deleted task id=${task.id} ($rowsDeleted row)")
            }
            Result.success(Unit)
        } catch (e: Exception) {
            TaskLog.e("DeleteTask", "Failed to delete task id=${task.id}", e)
            Result.failure(e)
        }
    }
}