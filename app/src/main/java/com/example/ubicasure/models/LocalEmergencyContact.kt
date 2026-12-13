package com.example.ubicasure.models

data class LocalEmergencyContact(val id: String, val name: String, val number: String)

/** Acepta números cortos, locales e internacionales y elimina separadores habituales. */
fun normalizeContactNumber(value: String): String? = value.trim()
    .replace(Regex("[\\s().-]"), "")
    .takeIf { it.matches(Regex("\\+?[0-9]{3,15}")) }
