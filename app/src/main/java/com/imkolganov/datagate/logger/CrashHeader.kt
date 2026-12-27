package com.imkolganov.datagate.logger

// CrashReportParser rejects the entire report for a single empty value or broken header line.
internal fun StringBuilder.appendCrashField(key: String, value: String?) {
    if (key.isBlank() || key.any { it == '=' || it == '\r' || it == '\n' }) return
    val line = value?.replace('\r', ' ')?.replace('\n', ' ')?.trim().orEmpty()
    if (line.isNotEmpty()) appendLine("$key=$line")
}
