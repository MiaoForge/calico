package com.calicoledger.core.ai

internal object LlmJsonCleaner {
    private val THINK_BLOCK_REGEX = Regex(
        pattern = "<think>.*?</think>",
        options = setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )

    private val CODE_FENCE_REGEX = Regex(
        pattern = "```(?:json)?\\s*(.*?)\\s*```",
        options = setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )

    fun stripReasoningAndFences(raw: String): String {
        var cleaned = THINK_BLOCK_REGEX.replace(raw, "").trim()
        val fenceMatch = CODE_FENCE_REGEX.find(cleaned)
        if (fenceMatch != null) {
            cleaned = fenceMatch.groupValues[1].trim()
        }
        return cleaned
    }

    fun extractJsonObject(raw: String): String? {
        val cleaned = stripReasoningAndFences(raw)
        val start = cleaned.indexOf('{')
        if (start < 0) return null

        var depth = 0
        var inString = false
        var escaped = false

        for (i in start until cleaned.length) {
            val ch = cleaned[i]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == '"') {
                    inString = false
                }
            } else {
                when (ch) {
                    '"' -> inString = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) {
                            return cleaned.substring(start, i + 1)
                        }
                    }
                }
            }
        }
        return null
    }
}
