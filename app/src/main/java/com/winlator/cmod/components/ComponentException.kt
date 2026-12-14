package com.winlator.cmod.components

/** A component operation failed with a user-facing message. */
class ComponentException : Exception {
    constructor(userMessage: String) : super(userMessage)
    constructor(userMessage: String, cause: Throwable) : super(userMessage, cause)
}
