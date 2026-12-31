package com.demircantv.core.util

/**
 * Turkish access providers answer requests to a blocked site with a redirect to the notice pages of
 * the Erişim Sağlayıcıları Birliği (esb.org.tr) or, earlier, the BTK. Seeing one means the network
 * blocks the server: no player setting will change that.
 */
object AccessBlock {
    private val NOTICE_DOMAINS = listOf("esb.org.tr", "btk.gov.tr")

    fun isNotice(host: String?): Boolean {
        val h = host?.lowercase()?.trimEnd('.') ?: return false
        return NOTICE_DOMAINS.any { h == it || h.endsWith(".$it") }
    }

    /** What the user sees: the cause and that it is not the app's doing. */
    fun message(noticeHost: String): String =
        "İnternet sağlayıcın bu sunucuya erişimi engellemiş (yönlendirme: $noticeHost). Uygulamayla ilgili değil."
}
