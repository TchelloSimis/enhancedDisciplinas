package com.tchello.edisciplinas.ui

internal enum class Appearance(val code: Int, val label: String) {
    System(0, "Sistema"), Light(1, "Claro"), Dark(2, "Escuro");

    fun dark(systemDark: Boolean) = when (this) {
        System -> systemDark
        Light -> false
        Dark -> true
    }

    companion object {
        fun read(raw: Any?) = entries.firstOrNull { it.code == raw } ?: System
    }
}
