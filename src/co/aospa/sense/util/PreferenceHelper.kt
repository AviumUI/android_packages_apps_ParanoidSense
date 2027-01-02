package co.aospa.sense.util

import android.annotation.SuppressLint
import android.content.Context
import android.preference.PreferenceManager
import android.text.TextUtils
import android.util.Base64

class PreferenceHelper(context: Context) {

    private val mContext: Context

    @SuppressLint("ApplySharedPref")
    fun saveIntValue(key: String?, value: Int) {
        val edit = PreferenceManager.getDefaultSharedPreferences(mContext).edit()
        edit.putInt(key, value)
        edit.commit()
    }

    @SuppressLint("ApplySharedPref")
    fun saveBooleanValue(key: String?, value: Boolean) {
        val edit = PreferenceManager.getDefaultSharedPreferences(mContext).edit()
        edit.putBoolean(key, value)
        edit.commit()
    }

    @SuppressLint("ApplySharedPref")
    fun removeSharePreferences(value: String?) {
        val edit = PreferenceManager.getDefaultSharedPreferences(mContext).edit()
        edit.remove(value)
        edit.commit()
    }

    fun getIntValueByKey(key: String?, value: Int): Int {
        return PreferenceManager.getDefaultSharedPreferences(mContext).getInt(key, value)
    }

    fun getIntValueByKey(key: String?): Int {
        return getIntValueByKey(key, -1)
    }

    @SuppressLint("ApplySharedPref")
    fun saveStringValue(key: String?, value: String?) {
        val edit = PreferenceManager.getDefaultSharedPreferences(mContext).edit()
        edit.putString(key, value)
        edit.commit()
    }

    fun getStringValueByKey(key: String?): String? {
        return PreferenceManager.getDefaultSharedPreferences(mContext).getString(key, null)
    }

    @SuppressLint("ApplySharedPref")
    fun saveByteArrayValue(key: String?, value: ByteArray?) {
        val edit = PreferenceManager.getDefaultSharedPreferences(mContext).edit()
        if (value == null) {
            edit.remove(key)
        } else {
            edit.putString(key, Base64.encodeToString(value, Base64.NO_WRAP))
        }
        edit.commit()
    }

    fun getByteArrayValueByKey(key: String?): ByteArray? {
        val string = PreferenceManager.getDefaultSharedPreferences(mContext).getString(key, null)
        if (TextUtils.isEmpty(string)) {
            return null
        }
        return try {
            val decoded = Base64.decode(string, Base64.NO_WRAP)
            if (decoded.size >= 69) decoded else ByteArray(0)
        } catch (_: IllegalArgumentException) {
            // Legacy versions stored ByteArray.toString() ("[B@..."), which is not a valid
            // 69-byte hw_auth_token_t. Return empty bytes to keep enrollment state valid
            // without crashing Keystore token parsing.
            ByteArray(0)
        }
    }

    fun getBooleanValueByKey(key: String?): Boolean {
        return PreferenceManager.getDefaultSharedPreferences(mContext).getBoolean(key, false)
    }

    init {
        mContext = context.applicationContext
    }
}