package com.winlite.platform

fun interface Callback<T> {
    fun call(value: T)
}
