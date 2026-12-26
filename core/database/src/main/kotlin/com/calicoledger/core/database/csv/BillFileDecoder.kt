package com.calicoledger.core.database.csv

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * Decodes exported bill text bytes automatically:
 * - Strips UTF-8 BOM (`EF BB BF`) when present.
 * - Tries strict UTF-8 decoding first.
 * - Falls back to `GB18030` (superset of GBK/GB2312) for official Alipay CSV exports.
 */
object BillFileDecoder {
    private val GB18030: Charset = Charset.forName("GB18030")

    fun decodeTextAuto(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        val hasUtf8Bom = bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte()
        if (hasUtf8Bom) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }

        val strictUtf8 = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return try {
            strictUtf8.decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: CharacterCodingException) {
            String(bytes, GB18030)
        }
    }
}
