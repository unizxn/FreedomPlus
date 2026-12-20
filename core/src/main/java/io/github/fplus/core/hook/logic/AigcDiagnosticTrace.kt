package io.github.fplus.core.hook.logic

import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale

/** 诊断用进程内环形记录：崩溃报告会附带最近记录，便于随机复现后定位。 */
object AigcDiagnosticTrace {
    private const val MAX_LINES = 120
    private val lines = ArrayDeque<String>()
    private val timeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    @Synchronized
    fun add(tag: String, message: String) {
        val line = timeFormat.format(Date()) + " [" + tag + "] " + message
        lines.addLast(line)
        while (lines.size > MAX_LINES) lines.removeFirst()
    }

    @Synchronized
    fun dump(): String = lines.joinToString("\n")
}
