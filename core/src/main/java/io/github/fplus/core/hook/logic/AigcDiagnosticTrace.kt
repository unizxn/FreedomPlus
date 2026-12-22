package io.github.fplus.core.hook.logic

import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale

/** 诊断用进程内环形记录：崩溃报告会附带最近记录，便于随机复现后定位。 */
object AigcDiagnosticTrace {
    private const val MAX_LINES = 300
    private const val MAX_CHARS = 64000
    private var seq = 0L
    private val lines = ArrayDeque<String>()
    private val timeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    @Synchronized
    fun add(tag: String, message: String) {
        runCatching {
            seq++
            val thread = Thread.currentThread().name
            val raw = timeFormat.format(Date()) + " #" + seq + " [" + thread + "][" + tag + "] " + message
            lines.addLast(raw)
            var total = lines.sumOf { it.length }
            while (lines.size > MAX_LINES || (lines.isNotEmpty() && total > MAX_CHARS)) {
                val removed = lines.removeFirst()
                total -= removed.length
            }
        }
    }

    @Synchronized
    fun dump(): String = runCatching {
        val text = lines.joinToString("\n")
        if (text.length <= MAX_CHARS) text else text.takeLast(MAX_CHARS)
    }.getOrDefault("")
}
