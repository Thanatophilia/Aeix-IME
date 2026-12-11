package org.aeix.ime

internal enum class ClipboardCategory(val label: String) {
    ALL("全部"),
    TEXT("文本"),
    LINK("链接"),
    PHONE("电话"),
    EMAIL("邮箱"),
    ADDRESS("地址")
}

internal object ClipboardClassifier {
    private val email = Regex(
        "^[A-Z0-9.!#$%&'*+/=?^_`{|}~-]+@(?:[A-Z0-9](?:[A-Z0-9-]{0,61}[A-Z0-9])?\\.)+[A-Z]{2,63}$",
        RegexOption.IGNORE_CASE
    )
    private val url = Regex(
        "^(?:(?:https?|ftp)://|www\\.)\\S+$|^(?:[\\p{L}0-9](?:[\\p{L}0-9-]{0,61}[\\p{L}0-9])?\\.)+[\\p{L}]{2,63}(?::[0-9]{1,5})?(?:[/#?][^\\s]*)?$",
        RegexOption.IGNORE_CASE
    )
    private val phone = Regex("^[+0-9().\\s-]+$")
    private val chineseArea = Regex("(?:省|自治区|市|自治州|地区|区|县|旗|镇|乡|街道)")
    private val chineseStreet = Regex("(?:路|街|巷|道|弄).{0,16}\\d+号")
    private val chineseNumberedPlace = Regex("\\d+号(?:\\d+室|\\d+楼)?")
    private val englishStreet = Regex(
        "(?:^|\\s|,)(?:street|st\\.?|road|rd\\.?|avenue|ave\\.?|boulevard|blvd\\.?|lane|ln\\.?|drive|dr\\.?|court|ct\\.?|highway|hwy\\.?|way|place|pl\\.?|parkway|pkwy\\.?)(?:\\s|,|$)",
        RegexOption.IGNORE_CASE
    )
    private val englishNumberedAddress = Regex("^\\d+[A-Za-z]?(?:[-\\s]+[A-Za-z0-9.'#-]+){1,10}(?:,\\s*.*)?$")

    fun classify(text: String): ClipboardCategory {
        val value = text.trim()
        if (value.isEmpty()) return ClipboardCategory.TEXT
        if (email.matches(value)) return ClipboardCategory.EMAIL
        if (url.matches(value)) return ClipboardCategory.LINK
        if (phone.matches(value)) {
            val digits = value.count(Char::isDigit)
            if (digits in 7..15) return ClipboardCategory.PHONE
        }
        if (isAddress(value)) return ClipboardCategory.ADDRESS
        return ClipboardCategory.TEXT
    }

    private fun isAddress(value: String): Boolean {
        if (chineseArea.containsMatchIn(value) &&
            (chineseStreet.containsMatchIn(value) || chineseNumberedPlace.containsMatchIn(value))) return true
        return englishNumberedAddress.matches(value) && englishStreet.containsMatchIn(value)
    }
}
