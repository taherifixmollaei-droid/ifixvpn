package com.ifixvpn.android.data

data class ServerItem(val id: Int, val name: String, val link: String)

data class Session(
    val token: String,
    val licenseExpiresAt: String,
    val maxDevices: Int,
    val devicesUsed: Int,
)

data class UpdateInfo(val version: String, val downloadUrl: String, val notes: String, val mandatory: Boolean)

data class AppConfig(val storeUrl: String, val supportUrl: String)

class ApiException(val code: String, override val message: String) : Exception(message)

/** Persian messages for server error codes. */
fun errorMessage(code: String, fallback: String): String = when (code) {
    "invalid_license" -> "کد لایسنس نامعتبر است"
    "expired" -> "لایسنس منقضی شده است"
    "revoked" -> "این لایسنس غیرفعال شده است"
    "device_limit" -> "تعداد دستگاه‌های مجاز این لایسنس تکمیل شده است"
    "device_revoked" -> "این دستگاه از لایسنس حذف شده است"
    "rate_limited" -> "تعداد تلاش‌ها زیاد است، کمی بعد دوباره امتحان کنید"
    "network" -> "ارتباط با سرور برقرار نشد"
    else -> fallback
}

/** Local custom share-link server (not from API). */
const val CUSTOM_SERVER_ID = -100
