package cn.smykzy.xyfw.data.yxy

import android.content.Context
import cn.smykzy.xyfw.data.local.Crypto
import java.util.UUID

/**
 * 易校园的本地状态：设备号、登录 token、记住的手机号与密码。
 *
 * 设备号必须长期不变 —— 服务端把公钥、登录态、校园卡都挂在这个 deviceId 上，
 * 换一次就相当于换一台手机。密码与 token 用 Android Keystore 的 AES-GCM 加密后落盘。
 */
class YxyStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences("yxy_state", Context.MODE_PRIVATE)

    /** 16 位十六进制设备号，首次生成后固定 */
    val deviceId: String
        get() = prefs.getString(KEY_DEVICE, null) ?: newDeviceId().also {
            prefs.edit().putString(KEY_DEVICE, it).apply()
        }

    private fun newDeviceId(): String =
        UUID.randomUUID().toString().replace("-", "").substring(0, 16)

    var token: String?
        get() = prefs.getString(KEY_TOKEN, null)?.let { runCatching { Crypto.decrypt(it) }.getOrNull() }
        set(value) {
            prefs.edit().apply {
                if (value.isNullOrBlank()) remove(KEY_TOKEN)
                else putString(KEY_TOKEN, runCatching { Crypto.encrypt(value) }.getOrDefault(""))
            }.apply()
        }

    /** 登录响应里的第二个令牌（uuToken），compus 接口有可能认的是它而不是 token */
    var uuToken: String?
        get() = prefs.getString(KEY_UU_TOKEN, null)?.let { runCatching { Crypto.decrypt(it) }.getOrNull() }
        set(value) {
            prefs.edit().apply {
                if (value.isNullOrBlank()) remove(KEY_UU_TOKEN)
                else putString(KEY_UU_TOKEN, runCatching { Crypto.encrypt(value) }.getOrDefault(""))
            }.apply()
        }

    var userId: String?
        get() = prefs.getString(KEY_USER_ID, null)
        set(value) { prefs.edit().apply {
            if (value.isNullOrBlank()) remove(KEY_USER_ID) else putString(KEY_USER_ID, value)
        }.apply() }

    var schoolCode: String?
        get() = prefs.getString(KEY_SCHOOL_CODE, null)
        set(value) { prefs.edit().apply {
            if (value.isNullOrBlank()) remove(KEY_SCHOOL_CODE) else putString(KEY_SCHOOL_CODE, value)
        }.apply() }

    var mobile: String
        get() = prefs.getString(KEY_MOBILE, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_MOBILE, value).apply()

    var password: String?
        get() = prefs.getString(KEY_PWD, null)?.let { runCatching { Crypto.decrypt(it) }.getOrNull() }
        set(value) {
            prefs.edit().apply {
                if (value.isNullOrBlank()) remove(KEY_PWD)
                else putString(KEY_PWD, runCatching { Crypto.encrypt(value) }.getOrDefault(""))
            }.apply()
        }

    var cardNo: String?
        get() = prefs.getString(KEY_CARD_NO, null)
        set(value) { prefs.edit().apply {
            if (value.isNullOrBlank()) remove(KEY_CARD_NO) else putString(KEY_CARD_NO, value)
        }.apply() }

    var holderName: String?
        get() = prefs.getString(KEY_NAME, null)
        set(value) { prefs.edit().apply {
            if (value.isNullOrBlank()) remove(KEY_NAME) else putString(KEY_NAME, value)
        }.apply() }

    /** 学号（易校园档案里的 jobNo / 身份证号位） */
    var studentNo: String?
        get() = prefs.getString(KEY_STUDENT_NO, null)
        set(value) { prefs.edit().apply {
            if (value.isNullOrBlank()) remove(KEY_STUDENT_NO) else putString(KEY_STUDENT_NO, value)
        }.apply() }

    var className: String?
        get() = prefs.getString(KEY_CLASS, null)
        set(value) { prefs.edit().apply {
            if (value.isNullOrBlank()) remove(KEY_CLASS) else putString(KEY_CLASS, value)
        }.apply() }

    var schoolName: String?
        get() = prefs.getString(KEY_SCHOOL, null)
        set(value) { prefs.edit().apply {
            if (value.isNullOrBlank()) remove(KEY_SCHOOL) else putString(KEY_SCHOOL, value)
        }.apply() }

    var balance: Double
        get() = prefs.getFloat(KEY_BALANCE, Float.NaN).let { if (it.isNaN()) -1.0 else it.toDouble() }
        set(value) = prefs.edit().putFloat(KEY_BALANCE, value.toFloat()).apply()

    var balanceAt: Long
        get() = prefs.getLong(KEY_BALANCE_AT, 0L)
        set(value) = prefs.edit().putLong(KEY_BALANCE_AT, value).apply()

    val loggedIn: Boolean get() = !token.isNullOrBlank()

    /** 退出登录：只清 token 与缓存余额，手机号密码留着方便再登 */
    fun logout() = prefs.edit()
        .remove(KEY_TOKEN)
        .remove(KEY_BALANCE)
        .remove(KEY_BALANCE_AT)
        .apply()

    private companion object {
        const val KEY_DEVICE = "device_id"
        const val KEY_TOKEN = "token_enc"
        const val KEY_UU_TOKEN = "uu_token_enc"
        const val KEY_USER_ID = "user_id"
        const val KEY_SCHOOL_CODE = "school_code"
        const val KEY_MOBILE = "mobile"
        const val KEY_PWD = "pwd_enc"
        const val KEY_CARD_NO = "card_no"
        const val KEY_NAME = "holder_name"
        const val KEY_STUDENT_NO = "student_no"
        const val KEY_CLASS = "class_name"
        const val KEY_SCHOOL = "school_name"
        const val KEY_BALANCE = "balance"
        const val KEY_BALANCE_AT = "balance_at"
    }
}
