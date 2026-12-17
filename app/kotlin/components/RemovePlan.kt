package com.winlator.cmod.components

/** The message to show before removing a component. */
class RemovePlan private constructor(
    @JvmField val blocked: Boolean,
    @JvmField val title: String,
    @JvmField val message: String,
) {
    companion object {
        @JvmStatic
        fun blocked(title: String, message: String): RemovePlan = RemovePlan(true, title, message)

        @JvmStatic
        fun confirm(title: String, message: String): RemovePlan = RemovePlan(false, title, message)
    }
}
