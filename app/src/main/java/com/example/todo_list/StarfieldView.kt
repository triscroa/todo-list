package com.example.todo_list

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import kotlin.math.sin
import kotlin.random.Random

/**
 * Moving star background for the main screen.
 * The dark colour behind the stars is drawable/bg_space.xml.
 *
 * @author Vibing Coders
 * @version December 2026
 */
class StarfieldView(context: Context, attrs: AttributeSet?) : View(context, attrs) {

    // one star. speed is 0.25 for far stars and 1 for close ones
    private class Star(
        var x: Float,
        var y: Float,
        val size: Float,
        val speed: Float,
        val brightness: Float,
        val color: Int,
        val twinkles: Boolean,
        val twinkleStart: Float
    )

    companion object {
        private const val DRIFT_SPEED = 7f        // dp per second
        private const val WARP_TIME = 1.3f        // seconds
        private const val SHOOTING_STAR_TIME = 0.7f
    }

    private val stars = ArrayList<Star>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dp = resources.displayMetrics.density

    private val cream = context.getColor(R.color.cream)
    private val warmCream = context.getColor(R.color.star_warm)
    private val orange = context.getColor(R.color.signal_hot)

    // the preview in Android Studio can't check phone settings, so no moving there
    private val animationsOn = !isInEditMode && AnimationHelper.animationsOn(context)

    private var lastFrameTime = 0L
    private var time = 0f
    private var warp = 0f       // goes from 1 to 0 after the rocket launches

    private var shootX = 0f
    private var shootY = 0f
    private var shootAge = -1f  // -1 = no shooting star
    private var nextShoot = 6f

    init {
        paint.strokeCap = Paint.Cap.ROUND
    }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        super.onSizeChanged(width, height, oldWidth, oldHeight)
        makeStars(width, height)
    }

    /**
     * Puts stars at random spots. Most are small far ones, a few are big close ones.
     *
     * @param width view width
     * @param height view height
     */
    private fun makeStars(width: Int, height: Int) {
        stars.clear()
        val count = (width * height / (dp * dp) / 1300).toInt()

        for (i in 0 until count) {
            val layer = Random.nextFloat()
            var size = 0.7f * dp
            var speed = 0.25f
            var brightness = 0.35f + Random.nextFloat() * 0.25f
            if (layer > 0.92f) {
                size = 1.6f * dp
                speed = 1f
                brightness = 0.85f + Random.nextFloat() * 0.15f
            } else if (layer > 0.65f) {
                size = 1.1f * dp
                speed = 0.55f
                brightness = 0.55f + Random.nextFloat() * 0.25f
            }

            val pick = Random.nextFloat()
            var color = cream
            if (pick < 0.04f) {
                color = orange
            } else if (pick < 0.5f) {
                color = warmCream
            }

            val x = Random.nextFloat() * width
            val y = Random.nextFloat() * height
            val twinkles = Random.nextFloat() < 0.35f
            val twinkleStart = Random.nextFloat() * 6.28f
            stars.add(Star(x, y, size, speed, brightness, color, twinkles, twinkleStart))
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        if (animationsOn) {
            // use the real time between frames so the speed is the same on every phone
            val now = SystemClock.uptimeMillis()
            val seconds = minOf((now - lastFrameTime) / 1000f, 0.1f)
            lastFrameTime = now
            time += seconds

            moveStars(seconds)
            moveShootingStar(seconds)
        }

        drawStars(canvas)
        drawShootingStar(canvas)

        // draw again on the next frame
        if (animationsOn) {
            invalidate()
        }
    }

    /**
     * Moves the stars down. After a launch they also rush down and left.
     *
     * @param seconds time since last frame
     */
    private fun moveStars(seconds: Float) {
        warp -= seconds / WARP_TIME
        if (warp < 0f) {
            warp = 0f
        }
        val rush = warp * warp * 1400f * dp

        for (star in stars) {
            star.y += (DRIFT_SPEED * dp + rush) * star.speed * seconds
            star.x -= rush * 0.45f * star.speed * seconds
            wrapAround(star)
        }
    }

    /**
     * If a star goes off the screen, bring it back on the other side.
     *
     * @param star the star
     */
    private fun wrapAround(star: Star) {
        val edge = 40 * dp
        if (star.y > height + edge) {
            star.y -= height + edge
            star.x = Random.nextFloat() * width
        }
        if (star.y < -edge) {
            star.y += height + edge
        }
        if (star.x < -edge) {
            star.x += width + edge
        }
    }

    /**
     * Starts a shooting star every 12 to 26 seconds and moves it.
     *
     * @param seconds time since last frame
     */
    private fun moveShootingStar(seconds: Float) {
        nextShoot -= seconds
        if (nextShoot <= 0f && shootAge < 0f) {
            shootX = width * (0.3f + Random.nextFloat() * 0.7f)
            shootY = height * Random.nextFloat() * 0.5f
            shootAge = 0f
            nextShoot = 12f + Random.nextFloat() * 14f
        }

        if (shootAge >= 0f) {
            shootAge += seconds
            shootX -= 520f * dp * seconds
            shootY += 260f * dp * seconds
            if (shootAge > SHOOTING_STAR_TIME) {
                shootAge = -1f
            }
        }
    }

    /**
     * Draws the stars as dots, or as lines while the rocket is launching.
     *
     * @param canvas canvas to draw on
     */
    private fun drawStars(canvas: Canvas) {
        val lineLength = warp * warp * 70f * dp

        for (star in stars) {
            var alpha = star.brightness
            if (star.twinkles) {
                alpha *= 0.65f + 0.35f * sin(time * 1.6f + star.twinkleStart)
            }
            paint.color = star.color
            paint.alpha = (alpha * 255).toInt()

            if (lineLength > 1f) {
                paint.strokeWidth = star.size * 2
                val startX = star.x + lineLength * 0.45f * star.speed
                val startY = star.y - lineLength * star.speed
                canvas.drawLine(startX, startY, star.x, star.y, paint)
            } else {
                canvas.drawCircle(star.x, star.y, star.size, paint)
            }
        }
    }

    /**
     * Draws the shooting star as 10 short lines that get fainter.
     *
     * @param canvas canvas to draw on
     */
    private fun drawShootingStar(canvas: Canvas) {
        if (shootAge < 0f) {
            return
        }
        val fade = 1f - shootAge / SHOOTING_STAR_TIME
        paint.color = cream
        paint.strokeWidth = 1.6f * dp

        for (i in 0 until 10) {
            paint.alpha = (fade * 255 * (1f - i / 10f)).toInt()
            val x = shootX + i * 6f * dp
            val y = shootY - i * 3f * dp
            canvas.drawLine(x, y, x + 6f * dp, y - 3f * dp, paint)
        }
    }

    /**
     * Makes the stars rush past. MainActivity calls this when the rocket launches.
     */
    fun launch() {
        if (animationsOn) {
            warp = 1f
        }
    }

    /**
     * Moves the stars a bit when the task list scrolls.
     *
     * @param distance how far the list scrolled
     */
    fun scrollStars(distance: Int) {
        if (!animationsOn) {
            return
        }
        for (star in stars) {
            star.y -= distance * star.speed * 0.25f
            wrapAround(star)
        }
    }
}
