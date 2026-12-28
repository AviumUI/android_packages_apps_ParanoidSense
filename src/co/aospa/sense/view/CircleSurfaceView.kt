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
import android.view.animation.PathInterpolator
import co.aospa.sense.R
import kotlin.math.abs

class CircleSurfaceView : SurfaceView {

    private var mProgressAnimator: ValueAnimator? = null
    private var mProgress = 0.0f

    private val mRingPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val mRectF = RectF()
    private val mClipPath = Path()
    private val mEmphasizedInterpolator = PathInterpolator(0.2f, 0.0f, 0.0f, 1.0f)
    private val mTrackColor: Int
    private val mProgressColor: Int

    constructor(context: Context?) : super(context) {
        mTrackColor = this.context.getColor(R.color.face_enroll_progress_track)
        mProgressColor = this.context.getColor(R.color.face_enroll_progress_active)
    }

    constructor(context: Context?, attributeSet: AttributeSet?) : super(context, attributeSet) {
        mTrackColor = this.context.getColor(R.color.face_enroll_progress_track)
        mProgressColor = this.context.getColor(R.color.face_enroll_progress_active)
    }

    constructor(context: Context?, attributeSet: AttributeSet?, defStyleAttr: Int) : super(
        context,
        attributeSet,
        defStyleAttr,
    ) {
        mTrackColor = this.context.getColor(R.color.face_enroll_progress_track)
        mProgressColor = this.context.getColor(R.color.face_enroll_progress_active)
    }

    fun setProgress(progress: Float) {
        if (progress in 0.0f..100.0f) {
            mProgressAnimator?.cancel()
            mProgressAnimator = ValueAnimator.ofFloat(mProgress, progress).apply {
                interpolator = mEmphasizedInterpolator
                duration = abs(1000 * ((progress - mProgress) / 100)).toLong().coerceAtLeast(150L)
                addUpdateListener { animation: ValueAnimator ->
                    mProgress = animation.animatedValue as Float
                    invalidate()
                }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        super.onAnimationEnd(animation)
                        mProgressAnimator = null
                    }
                })
                start()
            }
        }
    }

    override fun onDetachedFromWindow() {
        mProgressAnimator?.cancel()
        mProgressAnimator = null
        super.onDetachedFromWindow()
    }

    override fun draw(canvas: Canvas) {
        val centerX = measuredWidth / 2f
        val centerY = measuredHeight / 2f
        val radius = centerX.coerceAtMost(centerY)
        mRectF.set(
            centerX - radius,
            centerY - radius,
            centerX + radius,
            centerY + radius,
        )

        mRingPaint.color = mTrackColor
        canvas.drawArc(mRectF, 270.0f, 360.0f, true, mRingPaint)

        mRingPaint.color = mProgressColor
        canvas.drawArc(mRectF, 270.0f, mProgress * 3.6f, true, mRingPaint)

        mClipPath.reset()
        mClipPath.addCircle(centerX, centerY, radius * 0.94f, Path.Direction.CCW)
        canvas.clipPath(mClipPath)
        super.draw(canvas)
    }
}
