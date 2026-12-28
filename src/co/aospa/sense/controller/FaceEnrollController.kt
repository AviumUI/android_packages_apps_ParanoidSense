package co.aospa.sense.controller

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.graphics.SurfaceTexture
import android.hardware.Camera
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Message
import android.os.Process
import android.util.Log
import android.view.SurfaceHolder
import android.view.WindowManager
import co.aospa.sense.SenseApp.Companion.app
import co.aospa.sense.camera.CameraService
import co.aospa.sense.camera.CameraUtil
import co.aospa.sense.camera.listeners.*
import co.aospa.sense.util.Util
import java.lang.Exception
import java.nio.ByteBuffer
import java.util.ArrayList
import java.util.HashMap

open class FaceEnrollController private constructor(private val mContext: Context?) {

    private val mStateLock = Any()
    private val mCameraCallbacks = ArrayList<CameraCallback>()
    private val mTimeoutRunnables = HashMap<CameraCallback, Runnable>()
    private val mHandler = Handler(Looper.getMainLooper(), HandlerCallback())
    private val mCameraListener: CameraListener = object :
        CameraListener {
        override fun onComplete(unused: Any?) {
            mHandler.sendEmptyMessage(MSG_CAMERA_UPDATE_STATE)
        }

        override fun onError(exc: Exception?) {
            mHandler.sendEmptyMessage(MSG_CAMERA_ERROR)
        }
    }

    private val mCameraId: Int = CameraUtil.getCameraId(mContext)
    private var mErrorCallbackListener =
        object : CameraEventListener {
            override fun onEventCallback(data: Int, value: Any?) {
                mHandler.sendEmptyMessage(MSG_CAMERA_ERROR)
            }
        }

    private var mCameraParams: Camera.Parameters? = null
    private val mReadParamListener =
        object : CameraEventListener {
            override fun onEventCallback(data: Int, value: Any?) {
                synchronized(mStateLock) {
                    mCameraParams = value as Camera.Parameters
                }
            }
        }
    private var mCameraState = CameraState.CAMERA_IDLE
    private var mFaceUnlockHandler: Handler? = null
    private var mFrame: ByteBuffer? = null
    private var mHandling = false
    private val mByteBufferListener =
        object : CameraEventListener {
            override fun onEventCallback(data: Int, value: Any?) {
                if (Util.IS_DEBUG_LOGGING) Log.d(TAG, "Camera frame arrival $mHandling")
                val shouldDispatch = synchronized(mStateLock) {
                    if (!mStop && !mHandling) {
                        mHandling = true
                        true
                    } else {
                        false
                    }
                }
                if (shouldDispatch) {
                    val handler = mFaceUnlockHandler ?: return
                    val obtain = Message.obtain(handler, MSG_HANDLE_FACE_DATA)
                    obtain.obj = value
                    handler.sendMessage(obtain)
                }
            }
        }
    private var mHolder: SurfaceHolder? = null
    private var mSurfaceCallback: SurfaceHolder.Callback? = null
    private var mSurfaceTexture: SurfaceTexture? = null
    private var mPreviewSize: Camera.Size? = null
    private var mPreviewStarted = false
    @Volatile
    private var mStop = false
    private var mSurfaceCreated = false

    fun setSurfaceHolder(surfaceHolder: SurfaceHolder?) {
        synchronized(mStateLock) {
            val oldHolder = mHolder
            val oldCallback = mSurfaceCallback
            if (oldHolder != null && oldCallback != null) {
                oldHolder.removeCallback(oldCallback)
            }
            mSurfaceCallback = null
            mSurfaceCreated = false
            mPreviewStarted = false
            if (surfaceHolder == null) {
                if (mCameraState == CameraState.CAMERA_PREVIEW_STARTED) {
                    CameraService.clearQueue()
                    mCameraState = CameraState.CAMERA_PREVIEW_STOPPING
                    CameraService.setFaceDetectionCallback(null, null)
                    CameraService.stopPreview(null)
                    CameraService.setPreviewCallback(null, false, null)
                    CameraService.closeCamera(null)
                }
                mHolder = null
                return
            }
            mHolder = surfaceHolder
            surfaceHolder.setKeepScreenOn(true)
            val callback = object : SurfaceHolder.Callback {
                override fun surfaceChanged(
                    holder: SurfaceHolder,
                    i: Int,
                    i2: Int,
                    i3: Int
                ) {
                }

                override fun surfaceDestroyed(holder: SurfaceHolder) {
                    synchronized(mStateLock) {
                        mSurfaceCreated = false
                        mPreviewStarted = false
                        if (mHolder === holder) {
                            mSurfaceCallback?.let { holder.removeCallback(it) }
                            mSurfaceCallback = null
                            mHolder = null
                        }
                    }
                }

                override fun surfaceCreated(holder: SurfaceHolder) {
                    synchronized(mStateLock) {
                        mSurfaceCreated = true
                    }
                    mHandler.sendEmptyMessage(MSG_CAMERA_SURFACE_CREATED)
                }
            }
            mSurfaceCallback = callback
            surfaceHolder.addCallback(callback)
            if (surfaceHolder.surface != null && surfaceHolder.surface.isValid) {
                mSurfaceCreated = true
            }
        }
    }

    fun start(cameraCallback: CameraCallback, i: Int) {
        Log.i(TAG, "new start : $cameraCallback")
        synchronized(mCameraCallbacks) {
            if (mCameraCallbacks.contains(cameraCallback)) {
                return
            }
            mCameraCallbacks.add(cameraCallback)
        }
        synchronized(mStateLock) {
            mStop = false
            if (mCameraState == CameraState.CAMERA_IDLE) {
                if (!mHandler.hasMessages(MSG_CAMERA_UPDATE_STATE)) {
                    mHandler.sendEmptyMessage(MSG_CAMERA_UPDATE_STATE)
                }
                mHandling = false
            }
        }
        if (i > 0) {
            val timeoutRunnable = Runnable {
                val active = synchronized(mCameraCallbacks) {
                    mTimeoutRunnables.remove(cameraCallback)
                    mCameraCallbacks.contains(cameraCallback)
                }
                if (active) {
                    cameraCallback.onTimeout()
                }
            }
            synchronized(mCameraCallbacks) {
                mTimeoutRunnables.remove(cameraCallback)?.let { mHandler.removeCallbacks(it) }
                mTimeoutRunnables[cameraCallback] = timeoutRunnable
            }
            mHandler.postDelayed(timeoutRunnable, i.toLong())
        }
    }

    fun stop(cameraCallback: CameraCallback) {
        Log.i(TAG, "stop : $cameraCallback")
        val remaining = synchronized(mCameraCallbacks) {
            mTimeoutRunnables.remove(cameraCallback)?.let { mHandler.removeCallbacks(it) }
            if (!mCameraCallbacks.contains(cameraCallback)) {
                Log.e(TAG, "callback has been released!")
                return
            }
            mCameraCallbacks.remove(cameraCallback)
            mCameraCallbacks.size
        }
        if (remaining > 0) {
            return
        }
        synchronized(mStateLock) {
            mStop = true
            mFaceUnlockHandler?.removeCallbacksAndMessages(null)
            mHandler.removeCallbacksAndMessages(null)
            CameraService.clearQueue()
            if (mCameraState == CameraState.CAMERA_PREVIEW_STARTED) {
                mCameraState = CameraState.CAMERA_PREVIEW_STOPPING
                CameraService.setFaceDetectionCallback(null, null)
                CameraService.stopPreview(null)
                CameraService.setPreviewCallback(null, false, null)
                CameraService.closeCamera(null)
            } else if (mCameraState != CameraState.CAMERA_IDLE) {
                CameraService.setPreviewCallback(null, false, null)
                CameraService.closeCamera(null)
            }
            val oldHolder = mHolder
            val oldCallback = mSurfaceCallback
            if (oldHolder != null && oldCallback != null) {
                oldHolder.removeCallback(oldCallback)
            }
            mSurfaceCallback = null
            mHolder = null
            mSurfaceTexture?.release()
            mSurfaceTexture = null
            mSurfaceCreated = false
            mPreviewStarted = false
            mCameraState = CameraState.CAMERA_IDLE
            mCameraParams = null
            mPreviewSize = null
            mFrame = null
            mHandling = false
        }
    }

    private fun handleCameraStateUpdate() {
        synchronized(mStateLock) {
            if (mStop) return
            when (mCameraState) {
                CameraState.CAMERA_IDLE -> {
                    if (mCameraId != -1) {
                        CameraService.openCamera(mCameraId, mErrorCallbackListener, mCameraListener)
                        mCameraState = CameraState.CAMERA_OPENED
                    } else {
                        Log.d(TAG, "No front camera, stop face unlock")
                        mHandler.sendEmptyMessage(MSG_CAMERA_ERROR)
                    }
                }
                CameraState.CAMERA_OPENED -> {
                    mCameraState = CameraState.CAMERA_PARAM_READ
                    CameraService.readParameters(mReadParamListener, mCameraListener)
                }
                CameraState.CAMERA_PARAM_READ -> {
                    val params = mCameraParams ?: run {
                        mHandler.sendEmptyMessage(MSG_CAMERA_ERROR)
                        return
                    }
                    mCameraState = CameraState.CAMERA_PARAM_SET
                    val previewSize = CameraUtil.getBestPreviewSize(params, 480, 640)
                    mPreviewSize = previewSize
                    val width = previewSize.width
                    val height = previewSize.height
                    params.setPreviewSize(width, height)
                    params.previewFormat = ImageFormat.NV21
                    mFrame = ByteBuffer.allocateDirect(getPreviewBufferSize(width, height))
                    CameraService.writeParameters(mCameraListener)
                    Log.d(TAG, "preview size ${previewSize.height} ${previewSize.width}")
                    mFaceUnlockHandler?.sendEmptyMessage(MSG_FACE_UNLOCK_DETECT_AREA)
                }
                CameraState.CAMERA_PARAM_SET -> {
                    val frame = mFrame ?: run {
                        mHandler.sendEmptyMessage(MSG_CAMERA_ERROR)
                        return
                    }
                    mCameraState = CameraState.CAMERA_PREVIEW_STARTED
                    CameraService.addCallbackBuffer(frame.array(), null)
                    CameraService.setDisplayOrientationCallback(cameraAngle, null)
                    CameraService.setPreviewCallback(mByteBufferListener, true, null)
                    val holder = mHolder
                    if (holder != null) {
                        if (mSurfaceCreated) {
                            CameraService.startPreview(holder, mCameraListener)
                            mPreviewStarted = true
                        }
                    } else {
                        mSurfaceTexture?.release()
                        val surfaceTexture = SurfaceTexture(10)
                        mSurfaceTexture = surfaceTexture
                        CameraService.startPreview(surfaceTexture, mCameraListener)
                        mPreviewStarted = true
                    }
                }
                CameraState.CAMERA_PREVIEW_STARTED -> {
                    CameraService.setFaceDetectionCallback({ faceArr: Array<Camera.Face?>, _: Camera? ->
                        if (faceArr.isNotEmpty()) {
                            val callbacks = synchronized(mCameraCallbacks) {
                                ArrayList(mCameraCallbacks)
                            }
                            for (cb in callbacks) {
                                cb.onFaceDetected()
                            }
                        }
                    }, null)
                }
                CameraState.CAMERA_PREVIEW_STOPPING -> {
                    CameraService.setPreviewCallback(null, false, null)
                    CameraService.closeCamera(null)
                }
            }
        }
    }

    private fun initWorkHandler() {
        if (mFaceUnlockThread == null) {
            mFaceUnlockThread = HandlerThread("Camera Face unlock")
            mFaceUnlockThread!!.priority = Process.THREAD_PRIORITY_BACKGROUND
            mFaceUnlockThread!!.start()
        }
        mFaceUnlockHandler = FaceHandler(mFaceUnlockThread!!.looper)
    }

    private fun getPreviewBufferSize(i: Int, i2: Int): Int {
        return i2 * i * ImageFormat.getBitsPerPixel(ImageFormat.NV21) / 8 + 32
    }

    private val cameraAngle: Int
        get() {
            val cameraInfo = Camera.CameraInfo()
            Camera.getCameraInfo(mCameraId, cameraInfo)
            val rotation =
                mContext?.getSystemService(WindowManager::class.java)?.defaultDisplay?.rotation ?: 0
            var orientation = 0
            if (rotation != 0) {
                when (rotation) {
                    1 -> orientation = 90
                    2 -> orientation = 180
                    3 -> orientation = 270
                }
            }
            return if (cameraInfo.facing == 1) {
                (360 - (cameraInfo.orientation + orientation) % 360) % 360
            } else (cameraInfo.orientation - orientation + 360) % 360
        }

    private enum class CameraState {
        CAMERA_IDLE, CAMERA_OPENED, CAMERA_PARAM_READ, CAMERA_PARAM_SET, CAMERA_PREVIEW_STARTED, CAMERA_PREVIEW_STOPPING
    }

    interface CameraCallback {
        fun handleSaveFeature(data: ByteArray?, width: Int, height: Int, angle: Int): Int
        fun handleSaveFeatureResult(result: Int)
        fun onCameraError()
        fun onFaceDetected()
        fun onTimeout()
        fun setDetectArea(size: Camera.Size?)
    }

    internal inner class HandlerCallback : Handler.Callback {
        override fun handleMessage(message: Message): Boolean {
            if (Util.IS_DEBUG_LOGGING) {
                Log.i(TAG, "handleMessage : $message")
            }
            when (message.what) {
                MSG_CAMERA_ERROR -> {
                    val callbacks = synchronized(mCameraCallbacks) {
                        ArrayList(mCameraCallbacks)
                    }
                    for (cb in callbacks) {
                        cb.onCameraError()
                    }
                }
                MSG_CAMERA_UPDATE_STATE -> handleCameraStateUpdate()
                MSG_CAMERA_SURFACE_CREATED -> {
                    synchronized(mStateLock) {
                        val holder = mHolder
                        if (!mStop && mCameraState == CameraState.CAMERA_PREVIEW_STARTED &&
                            !mPreviewStarted && holder != null
                        ) {
                            mPreviewStarted = true
                            CameraService.startPreview(holder, mCameraListener)
                        }
                    }
                }
            }
            return true
        }
    }

    private inner class FaceHandler(looper: Looper?) : Handler(
        looper!!
    ) {
        override fun handleMessage(message: Message) {
            if (mStop) return
            if (Util.IS_DEBUG_LOGGING) {
                Log.i(TAG, "FaceHandler handle msg : $message")
            }
            val what = message.what
            if (what == MSG_HANDLE_FACE_DATA) {
                val previewSize = synchronized(mStateLock) {
                    if (mStop) return
                    mPreviewSize
                } ?: return
                val byteBuffer = message.obj as? ByteBuffer ?: return
                val callbacks = synchronized(mCameraCallbacks) {
                    ArrayList(mCameraCallbacks)
                }
                var result = -1
                for (cb in callbacks) {
                    val featureResult = cb.handleSaveFeature(
                        byteBuffer.array(),
                        previewSize.width,
                        previewSize.height,
                        0
                    )
                    if (featureResult != -1) {
                        result = featureResult
                    }
                }
                for (cb in callbacks) {
                    cb.handleSaveFeatureResult(result)
                }
                synchronized(mStateLock) {
                    val frame = mFrame
                    if (!mStop && frame != null) {
                        CameraService.addCallbackBuffer(frame.array(), null)
                        mHandling = false
                    }
                }
            } else if (what == MSG_FACE_UNLOCK_DETECT_AREA) {
                val previewSize = synchronized(mStateLock) {
                    if (mStop) return
                    mPreviewSize
                } ?: return
                val callbacks = synchronized(mCameraCallbacks) {
                    ArrayList(mCameraCallbacks)
                }
                for (cb in callbacks) {
                    cb.setDetectArea(previewSize)
                }
            }
        }
    }

    companion object {
        private const val MSG_CAMERA_ERROR = 101
        private const val MSG_CAMERA_UPDATE_STATE = 102
        private const val MSG_CAMERA_SURFACE_CREATED = 103
        private const val MSG_HANDLE_FACE_DATA = 1003
        private const val MSG_FACE_UNLOCK_DETECT_AREA = 1004
        private val TAG = FaceEnrollController::class.java.simpleName
        private var mFaceUnlockThread: HandlerThread? = null

        @SuppressLint("StaticFieldLeak")
        private var sInstance: FaceEnrollController? = null
        val instance: FaceEnrollController?
            get() {
                if (sInstance == null) {
                    sInstance = FaceEnrollController(app)
                }
                return sInstance
            }
    }

    init {
        initWorkHandler()
    }
}
