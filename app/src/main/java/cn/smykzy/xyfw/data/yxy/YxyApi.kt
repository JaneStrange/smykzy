package cn.smykzy.xyfw.data.yxy

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.spec.X509EncodedKeySpec
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher

/**
 * 易校园（xiaofubao / 正元智慧）站内接口。
 *
 * 服务器只认 `compus.xiaofubao.com`（App 里写的 app.yunmazhihui.com 早已停用）。
 * 登录密码的算法是黑盒逆推出来的：`base64(RSA/ECB/PKCS1Padding(md5hex(密码)))`，
 * 公钥每次登录前现取（按 deviceId 关联，取公钥和登录必须用同一个 deviceId），
 * 缺少 deviceId 会报「签名秘钥已过期」，padding 换成 OAEP 会报 `Padding error in decryption`。
 */
object YxyApi {

    const val HOST = "https://compus.xiaofubao.com"
    /** 服务端只接受整数版本号，字符串会直接 NPE */
    const val APP_VERSION = "792"

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    /** 服务端业务错误，message 原样透出给用户 */
    /** code 是给界面做流程判断用的（如 204 登录失效）；serverCode 保留服务端原始码（10010 / 10011 等） */
    class ApiException(
        val code: Int,
        override val message: String,
        val serverCode: Int = 0,
    ) : Exception(message)

    data class Session(
        val token: String,
        val uuToken: String? = null,
        val userId: String? = null,
        val schoolCode: String? = null,
        val cardNo: String? = null,
        val name: String? = null,
        val school: String? = null,
        val studentNo: String? = null,
        val className: String? = null,
        val bindCard: Boolean? = null,
        val raw: String = "",
    )

    data class CardInfo(
        val balance: Double?,
        val cardNo: String?,
        val name: String?,
        val raw: String,
    )

    // ---------------------------------------------------------------- 登录

    suspend fun login(mobile: String, password: String, deviceId: String): Session =
        withContext(Dispatchers.IO) {
            val publicKey = getPublicKey(deviceId)
            val encrypted = rsaEncrypt(publicKey, md5Hex(password))
            val body = FormBody.Builder()
                .add("mobilePhone", mobile)
                .add("deviceId", deviceId)
                .add("appVersion", APP_VERSION)
                .add("password", encrypted)
                .build()
            sessionOf(post("/login/doLoginByPwd", body))
        }

    // ------------------------------------------------ 短信验证码登录（绕开 205）

    /**
     * 图形验证码会话凭证。发短信验证码前必须先取，它和 deviceId 绑在一起；
     * 少了它服务端直接回「securityToken已失效」。
     */
    suspend fun securityToken(deviceId: String): String = withContext(Dispatchers.IO) {
        val body = FormBody.Builder()
            .add("deviceId", deviceId)
            .add("appVersion", APP_VERSION)
            .build()
        val root = parse(post("/common/security/token", body))
        val st = (root["data"] as? JsonObject)
            ?.let { findString(it, "securityToken", "token") }
        if (st.isNullOrBlank()) {
            throw ApiException(int(root, "statusCode"), string(root, "message") ?: "取不到安全凭证")
        }
        st
    }

    /** 图形验证码原图（JPEG 字节），返回的是 160×60 的四位红字 */
    suspend fun imageCaptcha(deviceId: String, mobile: String, securityToken: String): ByteArray =
        withContext(Dispatchers.IO) {
            val body = FormBody.Builder()
                // securityToken 必须放 body，放 header 会报「token不能为空」
                .add("mobilePhone", mobile)
                .add("deviceId", deviceId)
                .add("appVersion", APP_VERSION)
                .add("securityToken", securityToken)
                .build()
            val root = parse(post("/common/security/imageCaptcha", body))
            val data = string(root, "data")
            if (data.isNullOrBlank()) {
                throw ApiException(int(root, "statusCode"), string(root, "message") ?: "取不到图形验证码")
            }
            Base64.decode(data.substringAfter("base64,", data), Base64.DEFAULT)
        }

    /** 发短信验证码，字段名必须是 imageCaptchaValue，写错会报「验证码不能为空」 */
    suspend fun sendLoginCode(deviceId: String, mobile: String, securityToken: String, captcha: String) =
        withContext(Dispatchers.IO) {
            val body = FormBody.Builder()
                .add("mobilePhone", mobile)
                .add("deviceId", deviceId)
                .add("appVersion", APP_VERSION)
                .add("securityToken", securityToken)
                .add("imageCaptchaValue", captcha)
                .build()
            val root = parse(post("/compus/user/sendLoginVerificationCode", body))
            val code = int(root, "statusCode")
            if (code != 0 && code != 200) {
                throw ApiException(code, string(root, "message").orEmpty())
            }
        }

    suspend fun loginByCode(deviceId: String, mobile: String, code: String): Session =
        withContext(Dispatchers.IO) {
            val body = FormBody.Builder()
                .add("mobilePhone", mobile)
                .add("deviceId", deviceId)
                .add("appVersion", APP_VERSION)
                .add("verificationCode", code)
                .build()
            sessionOf(post("/login/doLoginByVerificationCode", body))
        }

    /** 把登录响应统一解析成 Session，密码与验证码两条路共用 */
    private fun sessionOf(raw: String): Session {
        val root = parse(raw)
        val code = int(root, "statusCode")
        val msg = string(root, "message").orEmpty()
        if (code != 0 && code != 200) throw ApiException(code, msg)
        val data = root["data"] as? JsonObject
        val token = data?.let {
            findString(it, "token", "accessToken", "authToken", "compusToken", "loginToken", "authorization")
        } ?: findString(root, "token", "accessToken", "authToken")
        if (token.isNullOrBlank()) throw ApiException(-2, "登录成功但没拿到 token")
        return Session(
            token = token,
            uuToken = data?.let { findString(it, "uuToken", "uu_token") },
            userId = data?.let { findString(it, "id", "userId", "userid") },
            schoolCode = data?.let { findString(it, "schoolCode", "schoolcode") },
            cardNo = data?.let { findString(it, "cardNo", "cardNum", "cardNumber") },
            name = data?.let { findString(it, "userName", "name", "realName") },
            school = data?.let { findString(it, "schoolName", "schoolname") },
            studentNo = data?.let { findString(it, "jobNo", "userIdcard", "studentNo", "studentId") },
            className = data?.let { findString(it, "userClass", "className") },
            bindCard = data?.let { runCatching { it["bindCardStatus"]?.jsonPrimitive?.content?.toInt() }.getOrNull() }
                ?.let { it > 0 },
            raw = raw,
        )
    }

    private fun getPublicKey(deviceId: String): String {
        val body = FormBody.Builder()
            .add("deviceId", deviceId)
            .add("appVersion", APP_VERSION)
            .build()
        val root = parse(post("/login/getPublicKey", body))
        val key = (root["data"] as? JsonObject)?.let { findString(it, "publicKey", "key", "rsaPublicKey") }
            ?: throw ApiException(-3, "取不到登录公钥")
        return key
    }

    // ---------------------------------------------------------------- 校园卡

    /**
     * 余额。
     *
     * 关键：compus 前缀的接口要在 **form body** 里带 `token`，并且同时带 `id`(用户 id)、
     * `schoolCode`、`platform=YUNMA_APP`，少一个都会被当成未登录（10010 登录已过期）。
     * 放在 header / query 里它一律不认 —— 这是从 2.0.1 版前端 app.js 的 webCall2() 里读出来的。
     * 10011「账号已被登出」说明身份已经被识别，只是 token 失效，重登即可。
     */
    suspend fun cardMoney(
        token: String,
        deviceId: String,
        uuToken: String? = null,
        userId: String? = null,
        schoolCode: String? = null,
    ): CardInfo = withContext(Dispatchers.IO) {
        val creds = buildList {
            add("token" to token)
            if (!uuToken.isNullOrBlank()) add("uuToken" to uuToken)
        }
        val trail = StringBuilder()
        var serverMessage = ""
        var serverCode = 0
        for ((label, cred) in creds) {
            val root = runCatching { parse(cardMoneyRaw(cred, deviceId, userId, schoolCode)) }.getOrNull()
                ?: continue
            val code = int(root, "statusCode")
            if (code == 0 || code == 200) {
                // 这个接口的 data 直接就是余额数字（旧版前端：var r = data.data ? data.data : 0.00），
                // 不是对象，所以两种形态都要认。
                val node = root["data"]
                val balance = when (node) {
                    is JsonPrimitive -> node.content.toDoubleOrNull()
                    is JsonObject -> findMoney(node)
                    else -> null
                }
                val obj = node as? JsonObject
                return@withContext CardInfo(
                    balance = balance,
                    cardNo = obj?.let { findString(it, "cardNo", "cardNum", "cardNumber", "cardId") },
                    name = obj?.let { findString(it, "name", "userName", "realName") },
                    raw = root.toString(),
                )
            }
            val message = string(root, "message").orEmpty()
            if (message.isNotBlank()) serverMessage = message
            if (serverCode == 0) serverCode = code
            if (trail.isNotEmpty()) trail.append(" · ")
            trail.append(label).append('=').append(code).append('(')
                .append(message).append(')')
        }
        // 界面只显示服务端原话（如「您的账号已被登出，请重新登录」），探测明细只进日志
        val detail = trail.toString()
        val idInfo = "id=" + (userId ?: "空") + " school=" + (schoolCode ?: "空") +
            " token=" + token.take(8) + "…(" + token.length + ")"
        android.util.Log.d("YxyApi", "cardMoney 失败：$detail｜$idInfo")
        throw ApiException(204, serverMessage.ifBlank { "登录已过期，请重新登录" }, serverCode)
    }

    private fun cardMoneyRaw(
        token: String,
        deviceId: String,
        userId: String?,
        schoolCode: String?,
    ): String {
        val body = FormBody.Builder()
            .add("token", token)
            .add("deviceId", deviceId)
            .add("appVersion", APP_VERSION)
            .add("platform", "YUNMA_APP")
            .add("testAccount", "1")
            .apply {
                if (!userId.isNullOrBlank()) add("id", userId)
                if (!schoolCode.isNullOrBlank()) add("schoolCode", schoolCode)
            }
            .build()
        return post("/compus/user/getCardMoney", body)
    }

    suspend fun userInfo(token: String, deviceId: String): JsonObject? = withContext(Dispatchers.IO) {
        runCatching {
            val body = FormBody.Builder()
                .add("deviceId", deviceId)
                .add("appVersion", APP_VERSION)
                .build()
            val root = parse(post("/compus/user/getUserById", body, token))
            root["data"] as? JsonObject
        }.getOrNull()
    }

    // ---------------------------------------------------------------- 底层

    private fun base(mobile: String, deviceId: String) = FormBody.Builder()
        .add("mobilePhone", mobile)
        .add("deviceId", deviceId)
        .add("appVersion", APP_VERSION)

    private fun post(
        path: String,
        body: FormBody,
        token: String? = null,
        extra: Map<String, String> = emptyMap(),
    ): String {
        val builder = Request.Builder().url(HOST + path).post(body)
        // 服务端同时接受 header 与 query 两种带法，两个都带上最稳。
        if (!token.isNullOrBlank()) {
            builder.header("token", token)
            builder.header("Authorization", token)
            builder.header("accessToken", token)
        }
        for ((k, v) in extra) builder.header(k, v)
        client.newCall(builder.build()).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (text.isBlank()) throw ApiException(resp.code, "服务器没有返回内容（HTTP ${resp.code}）")
            return text
        }
    }

    private fun parse(raw: String): JsonObject =
        runCatching { json.parseToJsonElement(raw).jsonObject }
            .getOrElse { throw ApiException(-1, "服务器返回了无法解析的内容") }

    private fun int(o: JsonObject, key: String): Int =
        runCatching { o[key]?.jsonPrimitive?.content?.toInt() }.getOrNull() ?: -1

    private fun string(o: JsonObject, key: String): String? =
        runCatching { o[key]?.jsonPrimitive?.content }.getOrNull()

    private fun findString(o: JsonObject, vararg keys: String): String? {
        for (k in keys) {
            val v = string(o, k)
            if (!v.isNullOrBlank()) return v
        }
        return null
    }

    private fun findMoney(o: JsonObject): Double? {
        val preferred = listOf(
            "cardMoney", "cardBalance", "balance", "money", "surplusMoney",
            "remainMoney", "accountBalance", "availableMoney", "yue",
        )
        for (k in preferred) {
            val v = runCatching { o[k]?.jsonPrimitive?.content?.toDoubleOrNull() }.getOrNull()
            if (v != null) return v
        }
        for ((k, v) in o) {
            val prim = v as? JsonPrimitive ?: continue
            if (prim.isString) continue
            val lower = k.lowercase()
            if (!lower.contains("money") && !lower.contains("balance")) continue
            prim.content.toDoubleOrNull()?.let { return it }
        }
        return null
    }

    // ---------------------------------------------------------------- 加密

    fun md5Hex(text: String): String =
        MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    fun rsaEncrypt(publicKeyBase64: String, plain: String): String {
        val keyBytes = Base64.decode(publicKeyBase64, Base64.DEFAULT)
        val key = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(keyBytes))
        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        return Base64.encodeToString(cipher.doFinal(plain.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
    }
}
