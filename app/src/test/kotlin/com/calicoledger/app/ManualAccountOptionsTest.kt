package com.calicoledger.app

import com.calicoledger.app.data.ManualAccountOptions
import com.calicoledger.app.data.UserPreferencesRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ManualAccountOptionsTest {

    @Test
    fun mergesDefaultsCustomAndTransactionAccountsInOrderWithDeduplication() {
        val resolved = ManualAccountOptions.resolve(
            customAccounts = listOf(
                "  招行信用卡 ",
                "微信零钱", // already in defaults
                "HSBC  Pulse",
                "   ",
                "hsbc pulse", // case/whitespace duplicate of custom account
            ),
            transactionAccounts = listOf(
                "",
                "   ",
                "支付宝余额", // duplicate of default
                "招行信用卡", // duplicate of custom
                "花呗",
                "  汇丰银行信用卡   ****3319  ",
                "花呗", // duplicate within transactions
                "hsbc pulse", // duplicate of custom
            ),
        )

        assertEquals(
            listOf(
                "微信零钱",
                "支付宝余额",
                "银行卡",
                "现金",
                "招行信用卡",
                "HSBC Pulse",
                "花呗",
                "汇丰银行信用卡 ****3319",
            ),
            resolved,
        )
    }

    @Test
    fun addCustomAccountSkipsBlankDefaultsDuplicatesAndEnforcesCap() {
        var custom = emptyList<String>()

        // Blank and default names are ignored
        custom = ManualAccountOptions.addCustomAccount(custom, "")
        custom = ManualAccountOptions.addCustomAccount(custom, "   ")
        custom = ManualAccountOptions.addCustomAccount(custom, " 微信零钱 ")
        assertEquals(emptyList<String>(), custom)

        // Adds normalized new accounts and deduplicates case/whitespace variants
        custom = ManualAccountOptions.addCustomAccount(custom, "  招行   信用卡  ")
        custom = ManualAccountOptions.addCustomAccount(custom, "招行 信用卡")
        custom = ManualAccountOptions.addCustomAccount(custom, "Octopus")
        custom = ManualAccountOptions.addCustomAccount(custom, "  octopus  ")
        assertEquals(listOf("招行 信用卡", "Octopus"), custom)

        // Caps at maxCount and evicts oldest entry
        var capped = emptyList<String>()
        for (i in 1..(ManualAccountOptions.MAX_CUSTOM_ACCOUNTS + 5)) {
            capped = ManualAccountOptions.addCustomAccount(capped, "自定义账户$i")
        }
        assertEquals(ManualAccountOptions.MAX_CUSTOM_ACCOUNTS, capped.size)
        assertEquals("自定义账户6", capped.first())
        assertEquals("自定义账户${ManualAccountOptions.MAX_CUSTOM_ACCOUNTS + 5}", capped.last())
    }

    @Test
    fun findCanonicalOrNormalizedReturnsExistingMatchOrNormalizedNewValue() {
        val available = listOf("微信零钱", "支付宝余额", "HSBC Pulse")

        assertEquals("HSBC Pulse", ManualAccountOptions.findCanonicalOrNormalized(available, "  hsbc   pulse "))
        assertEquals("微信零钱", ManualAccountOptions.findCanonicalOrNormalized(available, "微信零钱"))
        assertEquals("八达通", ManualAccountOptions.findCanonicalOrNormalized(available, "  八达通  "))
        assertNull(ManualAccountOptions.findCanonicalOrNormalized(available, "   "))
    }

    @Test
    fun defaultSelectedAccountFallsBackGracefully() {
        assertEquals("微信零钱", ManualAccountOptions.defaultSelectedAccount(emptyList()))
        assertEquals("微信零钱", ManualAccountOptions.defaultSelectedAccount(listOf("", "   ")))
        assertEquals("现金", ManualAccountOptions.defaultSelectedAccount(listOf("现金", "银行卡")))
    }

    @Test
    fun userPreferencesJsonCodecRoundTripsAndRecoversFromInvalidPayload() {
        val encoded = UserPreferencesRepository.encodeCustomAccounts(listOf("招行信用卡", "八达通"))
        assertEquals(listOf("招行信用卡", "八达通"), UserPreferencesRepository.decodeCustomAccounts(encoded))

        // Deduplicates defaults, blanks, and duplicates on decode
        val dirtyJson = """["  微信零钱 ", "  招行信用卡 ", "", "招行信用卡", "八达通"]"""
        assertEquals(listOf("招行信用卡", "八达通"), UserPreferencesRepository.decodeCustomAccounts(dirtyJson))

        // Invalid JSON degrades safely to empty list
        assertEquals(emptyList<String>(), UserPreferencesRepository.decodeCustomAccounts("{not-a-json-array"))
        assertEquals(emptyList<String>(), UserPreferencesRepository.decodeCustomAccounts(null))
    }
}
