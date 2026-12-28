package co.aospa.sense.controller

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
import co.aospa.sense.camera.CameraService
import co.aospa.sense.camera.CameraUtil
import co.aospa.sense.camera.listeners.*
import co.aospa.sense.util.Constants.MSG_UNLOCK_FACE_NOT_FOUND
import co.aospa.sense.util.Util
import java.lang.Exception
import java.nio.ByteBuffer

open class FaceAuthenticationController(
    mContext: Context,
    private var mCallback: ServiceCallback?
) {
    private val mLock = Any()
    private val mHandler: Handler = Handler(Looper.getMainLooper(), HandlerCallback())
    private val mCameraListener: CameraListener = object :
        CameraListener {
        override fun onComplete(obj: Any?) {
            mHandler.sendEmptyMessage(MSG_CAMERA_STATE_UPDATE)
        }

        override fun onError(e: Exception?) {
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
                synchronized(mLock) {
                    mCameraParams = value as Camera.Parameters
                }
            }
        }
    private var mCameraState = CameraState.CAMERA_IDLE
    private var mCompareSuccess = false
    private var mComparing = false
    private var mFaceUnlockHandler: Handler? = null
    private val mByteBufferListener =
        object : CameraEventListener {
            override fun onEventCallback(data: Int, value: Any?) {
                val shouldDispatch = synchronized(mLock) {
                    if (!mStop && !mComparing) {
                        mComparing = true
                        true
                    } else {
                        false
                    }
                }
                if (shouldDispatch) {
                    if (Util.IS_DEBUG_LOGGING) {
                        Log.d(TAG, "Camera frame arrival")
                    }
                    val handler = mFaceUnlockHandler ?: return
                    val obtain = Message.obtain(handler, MSG_FACE_UNLOCK_COMPARE)
                    obtain.obj = value
                    handler.sendMessage(obtain)
                }
            }
        }
    private var mFrame: ByteBuffer? = null
    private var mPreviewSize: Camera.Size? = null
    @Volatile
    private var mStop = false
    private var mTexture: SurfaceTexture? = null

    fun start() {
        Log.i(TAG, "start enter")
        mHandler.sendEmptyMessageDelayed(MSG_CAMERA_OPEN, 0)
    }

    private fun handleCameraOpen() {
        Log.i(TAG, "start enter")
        if (mCameraId == -1) {
            Log.d(TAG, "No front camera, stop face unlock")
            mHandler.sendEmptyMessage(MSG_CAMERA_ERROR)
            return
        }
        synchronized(mLock) {
            if (mStop) return
            initWorkHandler()
            CameraService.openCamera(mCameraId, mErrorCallbackListener, mCameraListener)
            mCameraState = CameraState.CAMERA_OPENED
            resetTimeout(0L)
            mStop = false
        }
        Log.i(TAG, "start exit")
    }

    private fun stopSelf() {
        mHandler.post { stop() }
    }

    fun stop() {
        Log.i(TAG, "stop enter")
        synchronized(mLock) {
            mStop = true
            mFaceUnlockHandler?.removeCallbacksAndMessages(null)
            mHandler.removeCallbacksAndMessages(null)
            CameraService.clearQueue()
            if (mCameraState == CameraState.CAMERA_PREVIEW_STARTED) {
                CameraService.addCallbackBuffer(null, null)
                mFrame = null
                mCameraState = CameraState.CAMERA_PREVIEW_STOPPING
                CameraService.stopPreview(null)
                CameraService.closeCamera(null)
            } else if (mCameraState != CameraState.CAMERA_IDLE) {
                CameraService.closeCamera(null)
            }
            mTexture?.release()
            mTexture = null
            mCameraState = CameraState.CAMERA_IDLE
            mCameraParams = null
            mPreviewSize = null
            mFrame = null
            mComparing = false
            mCallback = null
            mCompareSuccess = false
        }
        Log.i(TAG, "stop exit")
    }

    private fun resetTimeout(timeout: Long) {
        mHandler.removeMessages(MSG_TIME_OUT_NO_FACE)
        mHandler.removeMessages(MSG_TIME_OUT_WITH_FACE)
        mHandler.sendEmptyMessageDelayed(
            MSG_TIME_OUT_NO_FACE,
            (if (timeout > 0L) timeout else MATCH_TIME_OUT_NO_FACE_MS)
        )
        mHandler.sendEmptyMessageDelayed(
            MSG_TIME_OUT_WITH_FACE,
            (if (timeout > 0L) timeout else MATCH_TIME_OUT_WITH_FACE_MS)
        )
    }

    private fun initWorkHandler() {
        if (mFaceUnlockThread == null) {
            mFaceUnlockThread = HandlerThread("Camera Face unlock")
            mFaceUnlockThread!!.priority = Process.THREAD_PRIORITY_BACKGROUND
            mFaceUnlockThread!!.start()
        }
        mFaceUnlockHandler = FaceHandler(mFaceUnlockThread!!.looper)
    }

    private fun handleCameraStateUpdate() {
        synchronized(mLock) {
            if (mStop) return
            when (mCameraState) {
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
                    if (mTexture == null) {
                        mTexture = SurfaceTexture(10)
                    }
                    CameraService.addCallbackBuffer(frame.array(), null)
                    CameraService.setPreviewCallback(mByteBufferListener, true, null)
                    CameraService.startPreview(mTexture, mCameraListener)
                }
                CameraState.CAMERA_PREVIEW_STOPPING -> {
                    CameraService.closeCamera(null)
                }
                else -> {}
            }
        }
    }

    private fun getPreviewBufferSize(width: Int, height: Int): Int {
        return height * width * ImageFormat.getBitsPerPixel(ImageFormat.NV21) / 8 + 32
    }

    private enum class CameraState {
        CAMERA_IDLE, CAMERA_OPENED, CAMERA_PARAM_READ, CAMERA_PARAM_SET, CAMERA_PREVIEW_STARTED, CAMERA_PREVIEW_STOPPING
    }

    interface ServiceCallback {
        fun handlePreviewData(data: ByteArray?, width: Int, height: Int): Int
        fun onCameraError()
        fun onTimeout(shouldTimeout: Boolean)
        fun setDetectArea(size: Camera.Size?)
    }

    internal inner class HandlerCallback : Handler.Callback {
        override fun handleMessage(message: Message): Boolean {
            if (Util.IS_DEBUG_LOGGING) {
                Log.i(TAG, "handleMessage : $message")
            }
            if (message.what == MSG_TIME_OUT_NO_FACE || message.what == MSG_TIME_OUT_WITH_FACE) {
                val shouldTimeout = message.what == MSG_TIME_OUT_WITH_FACE
                if (Util.IS_DEBUG_LOGGING) {
                    Log.d(TAG, "timeout, sendBroadcast faceId stop")
                }
                val callback = synchronized(mLock) { mCallback }
                stopSelf()
                callback?.onTimeout(shouldTimeout)
            } else if (message.what == MSG_CAMERA_ERROR) {
                val callback = synchronized(mLock) { mCallback }
                stopSelf()
                callback?.onCameraError()
            } else if (message.what == MSG_CAMERA_STATE_UPDATE) {
                handleCameraStateUpdate()
            } else if (message.what == MSG_CAMERA_OPEN) {
                handleCameraOpen()
            }
            return true
        }
    }

    private inner class FaceHandler(looper: Looper?) : Handler(
        looper!!
    ) {
        override fun handleMessage(message: Message) {
            if (Util.IS_DEBUG_LOGGING) {
                Log.i(TAG, "FaceHandler handle msg : $message")
            }
            if (message.what == MSG_FACE_UNLOCK_COMPARE) {
                val (callback, previewSize) = synchronized(mLock) {
                    if (mStop) return
                    mCallback to mPreviewSize
                }
                val byteBuffer = message.obj as? ByteBuffer ?: return
                if (callback == null || previewSize == null) {
                    return
                }
                val result = callback.handlePreviewData(
                    byteBuffer.array(),
                    previewSize.width,
                    previewSize.height
                )
                if (result == 0) {
                    synchronized(mLock) {
                        mCompareSuccess = true
                    }
                    return
                }
                if (result != MSG_UNLOCK_FACE_NOT_FOUND) {
                    mHandler.removeMessages(MSG_TIME_OUT_NO_FACE)
                }
                synchronized(mLock) {
                    val frame = mFrame
                    if (!mStop && frame != null) {
                        CameraService.addCallbackBuffer(frame.array(), null)
                        mComparing = false
                    }
                }
            } else if (message.what == MSG_FACE_UNLOCK_DETECT_AREA) {
                val (callback, previewSize) = synchronized(mLock) {
                    if (mStop) return
                    mCallback to mPreviewSize
                }
                if (callback != null && previewSize != null) {
                    callback.setDetectArea(previewSize)
                }
            }
        }
    }

    companion object {
        private const val MSG_CAMERA_ERROR = 101
        private const val MSG_CAMERA_STATE_UPDATE = 102
        private const val MSG_CAMERA_OPEN = 103
        private const val MSG_FACE_UNLOCK_COMPARE = 1003
        private const val MSG_FACE_UNLOCK_DETECT_AREA = 1004
        private const val MSG_TIME_OUT_NO_FACE = 1
        private const val MSG_TIME_OUT_WITH_FACE = 2
        private const val MATCH_TIME_OUT_NO_FACE_MS = 3000L
        private const val MATCH_TIME_OUT_WITH_FACE_MS = 4800L
        private val TAG = FaceAuthenticationController::class.java.simpleName
        private var mFaceUnlockThread: HandlerThread? = null
    }
}
