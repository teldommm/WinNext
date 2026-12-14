package com.winlator.cmod.core

fun interface Callback<T> {
    fun call(value: T)
}
