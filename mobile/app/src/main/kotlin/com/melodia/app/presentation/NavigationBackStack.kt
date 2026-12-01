package com.melodia.app.presentation

import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateListOf

@Stable
class NavigationBackStack<T>(initialRoot: T) {
    private val stack = mutableStateListOf(initialRoot)

    val current: T
        get() = stack.last()

    val canPop: Boolean
        get() = stack.size > 1

    val size: Int
        get() = stack.size

    fun push(screen: T) {
        if (stack.lastOrNull() == screen) return
        stack.add(screen)
    }

    fun switchRoot(tab: T) {
        if (stack.size == 1 && stack.first() == tab) return
        stack.clear()
        stack.add(tab)
    }

    fun replaceAll(screen: T) {
        if (stack.size == 1 && stack.first() == screen) return
        stack.clear()
        stack.add(screen)
    }

    fun pop(): Boolean {
        if (stack.size <= 1) return false
        stack.removeAt(stack.lastIndex)
        return true
    }
}
