package com.example.todo_list

import android.content.Context
import android.provider.Settings

/**
 * Checks if the user turned on "Remove animations" in the phone settings.
 *
 * @author Vibing Coders
 * @version December 2026
 */
object AnimationHelper {

    /**
     * @param context the activity or view context
     * @return false if animations are turned off
     */
    fun animationsOn(context: Context): Boolean {
        val scale = Settings.Global.getFloat(context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        return scale > 0f
    }
}
