package com.winlator.cmod.components

/** The installed identifier or an error to display. */
class InstallOutcome private constructor(val id: String?, private val error: String?) {
    fun failureText(fallback: String): String = error?.takeUnless {
        it.trim { char -> char <= ' ' }.isEmpty()
    } ?: fallback

    companion object {
        @JvmStatic
        fun ok(id: String): InstallOutcome = InstallOutcome(id, null)

        @JvmStatic
        fun failed(error: String?): InstallOutcome = InstallOutcome(null, error)
    }
}
