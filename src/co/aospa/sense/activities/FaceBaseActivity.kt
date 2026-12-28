package co.aospa.sense.activities

import android.content.Intent
import android.content.res.Resources
import android.os.Bundle
import android.os.UserHandle
import android.text.TextUtils
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import co.aospa.sense.R
import co.aospa.sense.util.Constants
import com.google.android.setupdesign.GlifLayout
import com.google.android.setupdesign.util.ThemeHelper

abstract class FaceBaseActivity : AppCompatActivity() {

    private var mLaunchedConfirmLock = false
    @JvmField
    protected var mToken: ByteArray? = null
    protected var mUserId = 0

    override fun onCreate(bundle: Bundle?) {
        setTheme(com.google.android.setupdesign.R.style.SudThemeGlifExpressive_DayNight)
        ThemeHelper.trySetDynamicColor(this)
        if (ThemeHelper.shouldApplyGlifExpressiveStyle(applicationContext)) {
            ThemeHelper.trySetSuwTheme(this)
        }
        enableEdgeToEdge()
        super.onCreate(bundle)

        mToken = intent.getByteArrayExtra(Constants.EXTRA_KEY_CHALLENGE_TOKEN)
        mUserId = intent.getIntExtra(Intent.EXTRA_USER_ID, UserHandle.myUserId())
        if (bundle != null) {
            mUserId = bundle.getInt(Intent.EXTRA_USER_ID, mUserId)
            if (mToken == null) {
                mLaunchedConfirmLock = bundle.getBoolean(Constants.EXTRA_KEY_LAUNCHED_CONFIRM)
                mToken = bundle.getByteArray(Constants.EXTRA_KEY_CHALLENGE_TOKEN)
            }
        }
    }

    override fun onApplyThemeResource(theme: Resources.Theme, resid: Int, first: Boolean) {
        theme.applyStyle(R.style.SetupWizardPartnerResource, true)
        super.onApplyThemeResource(theme, resid, first)
    }

    override fun onSaveInstanceState(bundle: Bundle) {
        super.onSaveInstanceState(bundle)
        bundle.putBoolean(Constants.EXTRA_KEY_LAUNCHED_CONFIRM, mLaunchedConfirmLock)
        bundle.putByteArray(Constants.EXTRA_KEY_CHALLENGE_TOKEN, mToken)
        bundle.putInt(Intent.EXTRA_USER_ID, mUserId)
    }

    protected fun parseIntent(intent: Intent) {
        intent.putExtra(Constants.EXTRA_KEY_CHALLENGE_TOKEN, mToken)
        intent.putExtra(Intent.EXTRA_USER_ID, mUserId)
    }

    abstract fun getLayout(): GlifLayout

    open fun setHeaderText(res: Int) {
        val header: TextView = getLayout().headerTextView
        val previous: CharSequence = header.text
        val current = getText(res)
        if (previous !== current) {
            if (!TextUtils.isEmpty(current)) {
                header.accessibilityLiveRegion = 1
            }
            getLayout().headerText = current
            title = current
        }
    }

}
