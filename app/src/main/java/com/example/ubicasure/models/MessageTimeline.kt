package com.example.ubicasure.models

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.GregorianCalendar
import java.util.Locale
import java.util.TimeZone

/** Interpreta el texto es-GT del servidor. Nunca ordena fechas como cadenas. */
object MessageTimeline {
    private val zone = TimeZone.getTimeZone("America/Guatemala")
    private val locale = Locale("es", "GT")
    private val months = listOf("enero", "febrero", "marzo", "abril", "mayo", "junio",
        "julio", "agosto", "septiembre", "octubre", "noviembre", "diciembre")
    private val spaces = Regex("[\\s\\u00a0\\u202f\\u2007]+")
    private val meridiem = Regex("([ap])\\s*\\.?\\s*m\\.?")
    private val longDate = Regex("^(\\d{1,2}) de ([\\p{L}]+) de (\\d{4}),? (?:a las )?(\\d{1,2}):(\\d{2})(?::(\\d{2}))? ?(am|pm)?$")
    private val numericDate = Regex("^(\\d{1,2})[/.-](\\d{1,2})[/.-](\\d{4}),? (\\d{1,2}):(\\d{2})(?::(\\d{2}))? ?(am|pm)?$")
    private val isoDate = Regex("^(\\d{4})-(\\d{2})-(\\d{2})[t ](\\d{1,2}):(\\d{2})(?::(\\d{2}))?(?:\\.(\\d{1,9}))?(z|[+-]\\d{2}:?\\d{2})?$")

    fun parseTimestamp(value: String?): Long? {
        if (value.isNullOrBlank()) return null
        val normalized = spaces.replace(value.lowercase(Locale.ROOT).trim(), " ")
            .replace(meridiem, "$1m")
        longDate.matchEntire(normalized)?.groupValues?.let { parts ->
            val month = if (parts[2] == "setiembre") 9 else months.indexOf(parts[2]) + 1
            if (month == 0) return null
            return date(parts[3].toInt(), month, parts[1].toInt(), parts[4].toInt(),
                parts[5].toInt(), parts[6].toIntOrNull() ?: 0, parts[7])
        }
        numericDate.matchEntire(normalized)?.groupValues?.let { parts ->
            return date(parts[3].toInt(), parts[2].toInt(), parts[1].toInt(), parts[4].toInt(),
                parts[5].toInt(), parts[6].toIntOrNull() ?: 0, parts[7])
        }
        isoDate.matchEntire(normalized)?.groupValues?.let { parts ->
            val offset = parts[8]
            val timeZone = when {
                offset == "z" -> TimeZone.getTimeZone("UTC")
                offset.isEmpty() -> zone
                else -> {
                    val digits = offset.drop(1).replace(":", "")
                    if (digits.take(2).toInt() > 23 || digits.takeLast(2).toInt() > 59) return null
                    TimeZone.getTimeZone("GMT${offset[0]}${digits.take(2)}:${digits.takeLast(2)}")
                }
            }
            val millis = parts[7].take(3).padEnd(3, '0').toInt()
            return date(parts[1].toInt(), parts[2].toInt(), parts[3].toInt(), parts[4].toInt(),
                parts[5].toInt(), parts[6].toIntOrNull() ?: 0, "", timeZone, millis)
        }
        return null
    }

    private fun date(year: Int, month: Int, day: Int, hour: Int, minute: Int, second: Int,
        period: String, timeZone: TimeZone = zone, millis: Int = 0): Long? {
        if (year !in 1900..9999 || month !in 1..12 || day !in 1..31 || minute !in 0..59 || second !in 0..59) return null
        if (period.isNotEmpty() && hour !in 1..12 || period.isEmpty() && hour !in 0..23) return null
        val hour24 = if (period.isEmpty()) hour else hour % 12 + if (period == "pm") 12 else 0
        return runCatching {
            GregorianCalendar(timeZone, Locale.US).apply {
                isLenient = false
                clear()
                set(year, month - 1, day, hour24, minute, second)
                set(Calendar.MILLISECOND, millis)
            }.timeInMillis
        }.getOrNull()
    }

    fun sequence(message: Message): Long? = message.sequence?.takeIf { it >= 0L }
        ?: message.id.takeIf { message.chatId.isNotBlank() && it.startsWith(message.chatId + "_") }
            ?.removePrefix(message.chatId + "_")?.takeIf { it.matches(Regex("[0-9]+")) }?.toLongOrNull()

    fun ordered(messages: List<Message>): List<Message> = messages.distinctBy { it.id }
        .map { TimedMessage(it, parseTimestamp(it.timestamp), sequence(it)) }
        .sortedWith(compareBy<TimedMessage> { it.time ?: Long.MAX_VALUE }
            .thenBy { it.sequence ?: Long.MAX_VALUE }.thenBy { it.message.id })
        .map { it.message }

    fun orderedChats(chats: List<Chat>, username: String): List<Chat> = chats.distinctBy { it.id }
        .sortedWith(compareByDescending<Chat> { parseTimestamp(it.lastMessage?.timestamp) ?: Long.MIN_VALUE }
            .thenBy { it.stationName(username).lowercase(locale) }.thenBy { it.id })

    fun dayKey(timestamp: String): String? = parseTimestamp(timestamp)?.let { format("yyyy-MM-dd", it) }
    fun timeLabel(timestamp: String): String = parseTimestamp(timestamp)?.let { format("HH:mm", it) }
        ?: timestamp.trim()

    fun dayLabel(timestamp: String, now: Long = System.currentTimeMillis()): String {
        val time = parseTimestamp(timestamp) ?: return "Fecha no disponible"
        val yesterday = GregorianCalendar(zone).apply { timeInMillis = now; add(Calendar.DAY_OF_YEAR, -1) }
        return when (format("yyyy-MM-dd", time)) {
            format("yyyy-MM-dd", now) -> "Hoy"
            format("yyyy-MM-dd", yesterday.timeInMillis) -> "Ayer"
            else -> format("d 'de' MMMM 'de' yyyy", time)
        }
    }

    fun chatTimeLabel(timestamp: String?, now: Long = System.currentTimeMillis()): String {
        val time = parseTimestamp(timestamp) ?: return ""
        return if (format("yyyy-MM-dd", time) == format("yyyy-MM-dd", now)) format("HH:mm", time)
            else format("dd/MM/yy", time)
    }

    private fun format(pattern: String, millis: Long): String = SimpleDateFormat(pattern, locale)
        .apply { timeZone = zone }.format(Date(millis))

    private data class TimedMessage(val message: Message, val time: Long?, val sequence: Long?)
}
