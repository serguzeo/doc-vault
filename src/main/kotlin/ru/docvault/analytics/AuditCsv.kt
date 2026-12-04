package ru.docvault.analytics

internal data class AuditRow(val owner: String, val type: String, val sizeBytes: Long)

internal object AuditCsv {
    fun encode(rows: Sequence<AuditRow>): ByteArray = buildString {
        appendLine("owner,type,size_bytes")
        for (row in rows) {
            append(escape(row.owner))
            append(',')
            append(escape(row.type))
            append(',')
            appendLine(row.sizeBytes.toString())
        }
    }.encodeToByteArray()

    private fun escape(value: String): String =
        if (value.any { it == ',' || it == '"' || it == '\r' || it == '\n' }) {
            "\"${value.replace("\"", "\"\"")}\""
        } else {
            value
        }
}
