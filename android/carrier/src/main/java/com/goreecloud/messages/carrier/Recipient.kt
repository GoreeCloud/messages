package com.goreecloud.messages.carrier

/** One phone number, cleaned of spaces and punctuation. */
@JvmInline
value class Recipient private constructor(val number: String) {
    /** Keeps a number out of logs. */
    override fun toString() = "Recipient([hidden])"

    companion object {
        private const val SEPARATORS = " -.()/\u00A0\u202F\u2011"
        private val NUMBER = Regex("\\+?[0-9*#]{1,32}")

        /** Null for anything that is not exactly one number. A list such as "1, 2" is refused, never cut short. */
        fun parse(text: String): Recipient? =
            text.trim().filterNot { it in SEPARATORS }.takeIf(NUMBER::matches)?.let(::Recipient)
    }
}
