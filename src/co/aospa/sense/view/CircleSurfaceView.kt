package co.aospa.sense.view

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.SurfaceView
import android.view.animation.AccelerateDecelerateInterpolator
import co.aospa.sense.R
import kotlin.math.abs

class CircleSurfaceView : SurfaceView {

    private var mProgressAnimator: ValueAnimator? = null
    private var mProgress = 0.0f
    private val mRectF = RectF()
    private val mPaint = Paint().apply { isAntiAlias = true }
    private val mClipPath = Path()
    private val mTrackColor: Int
    private val mProgressColor: Int

    constructor(context: Context?) : super(context) {
        mTrackColor = this.context.getColor(R.color.theme_accent_200)
        mProgressColor = this.context.getColor(R.color.theme_accent_primary)
    }

    constructor(context: Context?, attributeSet: AttributeSet?) : super(context, attributeSet) {
        mTrackColor = this.context.getColor(R.color.theme_accent_200)
        mProgressColor = this.context.getColor(R.color.theme_accent_primary)
    }

    constructor(context: Context?, attributeSet: AttributeSet?, defStyleAttr: Int) : super(
        context,
        attributeSet,
        defStyleAttr
    ) {
        mTrackColor = this.context.getColor(R.color.theme_accent_200)
        mProgressColor = this.context.getColor(R.color.theme_accent_primary)
    }

    fun setProgress(progress: Float) {
        if (progress in 0.0f..100.0f) {
            if (mProgressAnimator != null) {
                mProgressAnimator!!.cancel()
                mProgressAnimator = null
            }
            mProgressAnimator = ValueAnimator.ofFloat(mProgress, progress)
            mProgressAnimator?.interpolator = AccelerateDecelerateInterpolator()
            val duration = abs(1000 * ((progress - mProgress) / 100)).toLong()
            mProgressAnimator?.duration = duration
            mProgressAnimator?.addUpdateListener { animation: ValueAnimator ->
                mProgress = animation.animatedValue as Float
                invalidate()
            }
            mProgressAnimator?.addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    super.onAnimationEnd(animation)
                    mProgressAnimator = null
                }
            })
            mProgressAnimator?.start()
        }
    }

    override fun onDetachedFromWindow() {
        mProgressAnimator?.cancel()
        mProgressAnimator = null
        super.onDetachedFromWindow()
    }

    override fun draw(canvas: Canvas) {
        val centerX = (measuredWidth / 2).toFloat()
        val centerY = (measuredHeight / 2).toFloat()
        val radius = centerX.coerceAtMost(centerY)
        mRectF.set(
            centerX - radius,
            centerY - radius,
            centerX + radius,
            centerY + radius
        )
        mPaint.color = mTrackColor
        canvas.drawArc(mRectF, 270.0f, 360.0f, true, mPaint)
        mPaint.color = mProgressColor
        canvas.drawArc(mRectF, 270.0f, mProgress * 3.6f, true, mPaint)
        mClipPath.reset()
        mClipPath.addCircle(centerX, centerY, radius * 0.95f, Path.Direction.CCW)
        canvas.clipPath(mClipPath)
        super.draw(canvas)
    }
}
