package com.iqra.app.data

/**
 * قواعد تعدد الحسابات على جهاز واحد.
 *
 * الأصل حساب واحد بس. الأدمن يقدر يدي شخصًا محددًا حدًا أكبر
 * لجهازه الحالي، والخادم هو اللي ينفذ الحد ذريًا. الحسابات
 * الإضافية لا ترث المنحة، ولو فيه أكتر من منحة على نفس الجهاز
 * الحد الفعلي هو أكبر منحة لا مجموع المنح، عشان المنح ما تتجمعش
 * وتفتح باب استغلال.
 */
object MultiAccountPolicy {
    const val DEFAULT_LIMIT = 1
    const val MIN_GRANTED_LIMIT = 2
    const val MAX_GRANTED_LIMIT = 1_000

    fun normalizeGrantedLimit(limit: Int): Int =
        limit.coerceIn(MIN_GRANTED_LIMIT, MAX_GRANTED_LIMIT)

    /**
     * أكبر حد سارٍ على الجهاز، وبحد أدنى حساب واحد.
     * null في أي منحة يعني بلا حد، فيرجع null.
     */
    fun effectiveDeviceLimit(grantedLimits: Collection<Int?>): Int? {
        if (grantedLimits.any { it == null }) return null
        return (grantedLimits.filterNotNull().maxOrNull() ?: DEFAULT_LIMIT)
            .coerceIn(DEFAULT_LIMIT, MAX_GRANTED_LIMIT)
    }

    /**
     * حساب مرتبط قبل كده يقدر يدخل لو ترتيبه داخل الحد. حساب جديد
     * يدخل بس لو عدد الحسابات المرتبطة أقل من الحد الفعلي.
     */
    fun canUseDevice(
        linkedUsernamesInOrder: List<String>,
        username: String,
        grantedLimits: Collection<Int?>,
    ): Boolean {
        val limit = effectiveDeviceLimit(grantedLimits) ?: return true
        val existingIndex = linkedUsernamesInOrder.indexOf(username)
        return if (existingIndex >= 0) {
            existingIndex < limit
        } else {
            linkedUsernamesInOrder.distinct().size < limit
        }
    }

    /** الأحدث فوق الحد يتوقف على الجهاز بعد الإلغاء أو خفض الحد. */
    fun suspendedOnDevice(
        linkedUsernamesInOrder: List<String>,
        grantedLimits: Collection<Int?>,
    ): List<String> {
        val limit = effectiveDeviceLimit(grantedLimits) ?: return emptyList()
        return linkedUsernamesInOrder.distinct().drop(limit)
    }
}
