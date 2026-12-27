package com.calicoledger.core.database.csv

internal object Rfc4180Csv {
    private const val UTF8_BOM = '\uFEFF'

    fun escape(value: String): String {
        val needsQuotes = value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        if (!needsQuotes) return value
        return buildString(value.length + 4) {
            append('"')
            value.forEach { ch ->
                if (ch == '"') append("\"\"") else append(ch)
            }
            append('"')
        }
    }

    fun formatRow(fields: List<String>): String = fields.joinToString(",") { escape(it) }

    fun parseRows(rawCsv: String): List<List<String>> {
        val content = rawCsv.trimStart(UTF8_BOM)
        if (content.isEmpty()) return emptyList()

        val rows = mutableListOf<List<String>>()
        val currentRow = mutableListOf<String>()
        val currentField = StringBuilder()
        var inQuotes = false
        var index = 0

        while (index < content.length) {
            val ch = content[index]
            if (inQuotes) {
                if (ch == '"') {
                    if (index + 1 < content.length && content[index + 1] == '"') {
                        currentField.append('"')
                        index += 2
                        continue
                    } else {
                        inQuotes = false
                    }
                } else {
                    currentField.append(ch)
                }
            } else {
                when (ch) {
                    '"' -> if (currentField.isEmpty()) {
                        inQuotes = true
                    } else {
                        currentField.append(ch)
                    }
                    ',' -> {
                        currentRow.add(currentField.toString())
                        currentField.setLength(0)
                    }
                    '\r' -> {
                        currentRow.add(currentField.toString())
                        currentField.setLength(0)
                        rows.add(currentRow.toList())
                        currentRow.clear()
                        if (index + 1 < content.length && content[index + 1] == '\n') {
                            index++
                        }
                    }
                    '\n' -> {
                        currentRow.add(currentField.toString())
                        currentField.setLength(0)
                        rows.add(currentRow.toList())
                        currentRow.clear()
                    }
                    else -> currentField.append(ch)
                }
            }
            index++
        }

        if (currentField.isNotEmpty() || currentRow.isNotEmpty()) {
            currentRow.add(currentField.toString())
            rows.add(currentRow.toList())
        }

        return rows.filter { row -> row.any { it.isNotBlank() } }
    }
}
