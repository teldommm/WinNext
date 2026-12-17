package com.winlite.core

fun interface Callback<T> {
    fun call(value: T)
}
