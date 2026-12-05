package com.example.todo_list

import android.util.Log

object TaskLog {
    private const val TAG = "TodoListApp"

    fun d(operation: String, message: String) {
        Log.d(TAG, "[$operation] $message")
    }

    fun w(operation: String, message: String, throwable: Throwable? = null) {
        Log.w(TAG, "[$operation] $message", throwable)
    }

    fun e(operation: String, message: String, throwable: Throwable? = null) {
        Log.e(TAG, "[$operation] $message", throwable)
    }
}