package com.winlite.ui.settings.graphics

object RendererOptions {
    private const val VK_PRESENT_MODE_MAILBOX = 1
    private const val VK_PRESENT_MODE_FIFO = 2

    @JvmStatic
    fun toVkPresentMode(mode: String?): Int =
        if (mode == "mailbox") VK_PRESENT_MODE_MAILBOX else VK_PRESENT_MODE_FIFO
}
