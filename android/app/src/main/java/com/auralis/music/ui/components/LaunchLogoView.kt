package com.auralis.music.ui.components

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.drawable.Animatable2
import android.graphics.drawable.AnimatedVectorDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.view.animation.PathInterpolator
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.painterResource
import com.auralis.music.R
import com.auralis.music.ui.i18n.str

// The splash vector's visible mark occupies about 60% of its padded viewport.
private const val LaunchMarkFraction = .60f

internal val LocalLaunchHeaderTarget = staticCompositionLocalOf<((Rect, Int) -> Unit)?> { null }
internal val LocalLaunchHeaderPresented = staticCompositionLocalOf<(() -> Unit)?> { null }

@Composable
private fun Modifier.launchHeaderTarget(tint: Color): Modifier {
    val report = LocalLaunchHeaderTarget.current
    if (report == null) {
        LocalLaunchHeaderPresented.current?.let { presented -> SideEffect { presented() } }
        return this
    }
    return onGloballyPositioned { report(it.boundsInWindow(), tint.toArgb()) }.alpha(0f)
}

@Composable
internal fun LaunchHeaderLogo(tint: Color, modifier: Modifier, acceptsHandoff: Boolean = true) {
    // Measure the header slot, while drawing the exact same padded vector used by the glide.
    Box(if (acceptsHandoff) modifier.launchHeaderTarget(tint) else modifier) {
        Image(
            painter = painterResource(R.drawable.launch_mark_complete),
            contentDescription = str(R.string.auralis_logo),
            colorFilter = ColorFilter.tint(tint),
            modifier = Modifier.matchParentSize().graphicsLayer {
                scaleX = 1f / LaunchMarkFraction
                scaleY = scaleX
            }
        )
    }
}

/** RenderThread draws the mark first; the finished mark covers the first expensive app frame. */
internal class LaunchLogoView(
    context: Context,
    private val onDrawingComplete: (() -> Unit)? = null,
    private val animationScale: () -> Float = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !ValueAnimator.areAnimatorsEnabled()) 0f
        else runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }.getOrDefault(1f)
    },
    private val onHeaderHandoff: () -> Unit = {},
    private val onRemoved: () -> Unit
) : FrameLayout(context) {
    private val mark = (context.getDrawable(R.drawable.launch_mark_animated) as AnimatedVectorDrawable).mutate()
        as AnimatedVectorDrawable
    private val icon = ImageView(context).apply {
        setImageDrawable(mark)
        scaleType = ImageView.ScaleType.FIT_CENTER
    }
    private var requested = false
    private var started = false
    private var finished = false
    private var detached = false
    private var fading = false
    private var contentReady = onDrawingComplete == null
    private var scale = 1f
    private var completedAt = 0L
    private var spinFinished = false
    private var headerBounds: Rect? = null
    private var headerTint = context.getColor(R.color.launch_foreground)
    private var cancelHandoffFrame: (() -> Unit)? = null
    private var spin: ValueAnimator? = null
    private var glide: ValueAnimator? = null

    fun locateHeader(bounds: Rect, tint: Int) {
        if (!bounds.isEmpty) {
            headerBounds = bounds
            headerTint = tint
        }
    }
    fun headerPresented() {
        if (detached || cancelHandoffFrame != null) return
        cancelHandoffFrame = afterLaunchFrame { removeOverlay.run() }
    }

    private var cancelStartFrame: (() -> Unit)? = null
    private val removeOverlay = Runnable { (parent as? ViewGroup)?.removeView(this) }
    private val finishDrawing = Runnable { completeDrawing() }
    private val fadeOverlay = Runnable { fadeIfReady() }
    private val startDrawing = Runnable {
        if (!started && !detached && isAttachedToWindow && isShown) {
            started = true
            scale = animationScale().let { if (it.isFinite()) it.coerceAtLeast(0f) else 1f }
            if (scale == 0f) {
                icon.setImageResource(R.drawable.launch_mark_complete)
                // Reduced motion still presents the complete identity, rather than just three dots.
                postDelayed(finishDrawing, 160L)
            } else {
                mark.start()
                // A missing platform callback must show the final mark, never cut off its drawing.
                postDelayed(finishDrawing, (850L * scale.coerceAtLeast(1f)).toLong() + 1_000L)
            }
        }
    }
    private val callback = object : Animatable2.AnimationCallback() {
        override fun onAnimationEnd(drawable: Drawable?) { completeDrawing() }
    }

    init {
        setBackgroundColor(context.getColor(R.color.launch_background))
        isClickable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        val side = (288f * resources.displayMetrics.density).toInt()
        addView(icon, LayoutParams(side, side, Gravity.CENTER))
        mark.registerAnimationCallback(callback)
    }

    fun reveal() {
        requested = true
        scheduleDrawing()
    }

    private fun scheduleDrawing() {
        if (!requested || started || detached || !isAttachedToWindow || !isShown || cancelStartFrame != null) return
        cancelStartFrame = afterLaunchFrame {
            cancelStartFrame = null
            postOnAnimation(startDrawing)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        scheduleDrawing()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) scheduleDrawing()
    }

    private fun completeDrawing() {
        if (finished || detached) return
        finished = true
        removeCallbacks(finishDrawing)
        mark.unregisterAnimationCallback(callback)
        mark.stop()
        icon.setImageResource(R.drawable.launch_mark_complete)
        completedAt = SystemClock.uptimeMillis()
        onDrawingComplete?.invoke()
        if (scale > 0f) {
            spin = ValueAnimator.ofFloat(0f, 720f).apply {
                duration = 460L
                interpolator = PathInterpolator(.20f, .35f, .40f, 1f)
                addUpdateListener { icon.rotation = it.animatedValue as Float }
                addListener(object : android.animation.AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: android.animation.Animator) {
                        spinFinished = true
                        fadeIfReady()
                    }
                })
                start()
            }
        } else {
            spinFinished = true
            fadeIfReady()
        }
    }

    /** Called only after the actual app UI has rendered its first frame. */
    fun contentReady() {
        contentReady = true
        fadeIfReady()
    }

    private fun fadeIfReady() {
        if (!finished || !contentReady || !spinFinished || fading || detached) return
        val remaining = if (scale == 0f) completedAt + 100L - SystemClock.uptimeMillis() else 0L
        if (remaining > 0L) {
            removeCallbacks(fadeOverlay)
            postDelayed(fadeOverlay, remaining)
            return
        }
        fading = true
        if (scale == 0f) {
            removeOverlay.run()
            return
        }
        spin?.cancel()
        icon.rotation = 0f
        val target = headerBounds
        if (target == null || icon.width == 0) {
            animate().alpha(0f).setDuration(160L).withEndAction(removeOverlay).start()
            postDelayed(removeOverlay, (160L * scale.coerceAtLeast(1f)).toLong() + 500L)
            return
        }
        val origin = IntArray(2)
        icon.getLocationInWindow(origin)
        val centerX = origin[0] + icon.width / 2f
        val centerY = origin[1] + icon.height / 2f
        val startTint = context.getColor(R.color.launch_foreground)
        val tintEvaluator = android.animation.ArgbEvaluator()
        background.mutate()
        glide = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 500L
            interpolator = PathInterpolator(.32f, 0f, .18f, 1f)
            addUpdateListener {
                val fraction = it.animatedValue as Float
                val bounds = headerBounds ?: target
                icon.translationX = (bounds.center.x - centerX) * fraction
                icon.translationY = (bounds.center.y - centerY) * fraction
                val endScale = bounds.width / (icon.width * LaunchMarkFraction)
                icon.scaleX = 1f + (endScale - 1f) * fraction
                icon.scaleY = icon.scaleX
                icon.setColorFilter(tintEvaluator.evaluate(fraction, startTint, headerTint) as Int)
                background.alpha = ((1f - fraction) * 255).toInt()
            }
            start()
        }
        // Keep the landed logo on top until Compose commits the first frame with its logo visible.
        glide?.addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: android.animation.Animator) {
                if (!detached) onHeaderHandoff()
            }
        })
        postDelayed(removeOverlay, (500L * scale.coerceAtLeast(1f)).toLong() + 1_000L)
    }

    override fun onDetachedFromWindow() {
        detached = true
        cancelStartFrame?.invoke()
        cancelHandoffFrame?.invoke()
        removeCallbacks(startDrawing)
        removeCallbacks(finishDrawing)
        removeCallbacks(fadeOverlay)
        removeCallbacks(removeOverlay)
        mark.unregisterAnimationCallback(callback)
        mark.stop()
        animate().cancel()
        spin?.cancel()
        glide?.cancel()
        onRemoved()
        super.onDetachedFromWindow()
    }
}
