package com.calicoledger.app.data

/**
 * Resolves and manages selectable account options for manual transaction entry.
 *
 * Merges preset default accounts, persisted user-added custom accounts, and
 * distinct non-blank accounts observed from existing ledger transactions while
 * preserving ordering and deduplicating after whitespace/case normalization.
 */
object ManualAccountOptions {
    val DEFAULT_ACCOUNTS: List<String> = listOf(
        "微信零钱",
        "支付宝余额",
        "银行卡",
        "现金",
    )

    const val MAX_CUSTOM_ACCOUNTS: Int = 100

    private val whitespaceRegex = Regex("\\s+")

    fun normalize(raw: String?): String? {
        if (raw == null) return null
        val collapsed = raw.trim().replace(whitespaceRegex, " ")
        return collapsed.takeIf { it.isNotEmpty() }
    }

    private fun dedupKey(normalized: String): String = normalized.lowercase()

    fun resolve(
        customAccounts: List<String>,
        transactionAccounts: Iterable<String>,
        defaults: List<String> = DEFAULT_ACCOUNTS,
    ): List<String> {
        val result = ArrayList<String>()
        val seenKeys = HashSet<String>()

        fun appendAll(source: Iterable<String>) {
            for (raw in source) {
                val normalized = normalize(raw) ?: continue
                if (seenKeys.add(dedupKey(normalized))) {
                    result.add(normalized)
                }
            }
        }

        appendAll(defaults)
        appendAll(customAccounts)
        appendAll(transactionAccounts)
        return result
    }

    fun addCustomAccount(
        existing: List<String>,
        candidate: String,
        defaults: List<String> = DEFAULT_ACCOUNTS,
        maxCount: Int = MAX_CUSTOM_ACCOUNTS,
    ): List<String> {
        val normalized = normalize(candidate) ?: return existing
        val candidateKey = dedupKey(normalized)

        val defaultKeys = defaults.mapNotNull { normalize(it)?.let(::dedupKey) }.toHashSet()
        val sanitizedExisting = ArrayList<String>(existing.size + 1)
        val seenKeys = HashSet<String>()

        for (item in existing) {
            val clean = normalize(item) ?: continue
            val key = dedupKey(clean)
            if (key !in defaultKeys && seenKeys.add(key)) {
                sanitizedExisting.add(clean)
            }
        }

        if (candidateKey in defaultKeys || candidateKey in seenKeys) {
            return sanitizedExisting
        }

        sanitizedExisting.add(normalized)
        while (sanitizedExisting.size > maxCount && sanitizedExisting.isNotEmpty()) {
            sanitizedExisting.removeAt(0)
        }
        return sanitizedExisting
    }

    fun findCanonicalOrNormalized(
        availableAccounts: List<String>,
        candidate: String,
    ): String? {
        val normalized = normalize(candidate) ?: return null
        val targetKey = dedupKey(normalized)
        return availableAccounts.firstOrNull { option ->
            normalize(option)?.let(::dedupKey) == targetKey
        } ?: normalized
    }

    fun defaultSelectedAccount(availableAccounts: List<String>): String =
        availableAccounts.firstOrNull { normalize(it) != null } ?: DEFAULT_ACCOUNTS.first()
}
