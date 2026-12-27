package com.calicoledger.core.database.csv

import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.charset.Charset
import java.util.zip.ZipInputStream
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Lightweight, zero-external-dependency OpenXML `.xlsx` reader for the first worksheet.
 * Uses JDK `ZipInputStream` and XXE-hardened DOM parsing to support official WeChat Pay
 * `.xlsx` bill exports on Android and JVM without pulling Apache POI.
 */
object XlsxTableReader {

    private const val MAX_ZIP_ENTRIES = 500
    private const val MAX_XML_ENTRY_BYTES = 20 * 1024 * 1024
    private val GB18030: Charset = Charset.forName("GB18030")

    fun isZipArchive(bytes: ByteArray): Boolean {
        if (bytes.size < 4) return false
        if (bytes[0] != 0x50.toByte() || bytes[1] != 0x4B.toByte()) return false
        val b2 = bytes[2].toInt() and 0xFF
        val b3 = bytes[3].toInt() and 0xFF
        return (b2 == 0x03 && b3 == 0x04) ||
            (b2 == 0x05 && b3 == 0x06) ||
            (b2 == 0x07 && b3 == 0x08)
    }

    internal fun hasEncryptedFirstLocalHeader(bytes: ByteArray): Boolean =
        bytes.size >= 8 &&
            bytes[0] == 0x50.toByte() &&
            bytes[1] == 0x4B.toByte() &&
            bytes[2] == 0x03.toByte() &&
            bytes[3] == 0x04.toByte() &&
            (bytes[6].toInt() and 0x01) != 0

    /**
     * Returns true only when [bytes] is an unencrypted OpenXML `.xlsx` spreadsheet package
     * (containing `xl/workbook.xml`, `xl/worksheets/sheet*.xml`, or `[Content_Types].xml` + `xl/...`),
     * distinguishing it from plain `.zip` archives and `.docx`/`.pptx` files.
     */
    fun isXlsxZip(bytes: ByteArray): Boolean {
        if (bytes.size < 4 ||
            bytes[0] != 0x50.toByte() ||
            bytes[1] != 0x4B.toByte() ||
            bytes[2] != 0x03.toByte() ||
            bytes[3] != 0x04.toByte()
        ) {
            return false
        }
        if (hasEncryptedFirstLocalHeader(bytes)) return false

        return inspectXlsxStructure(bytes, Charsets.UTF_8)
            ?: inspectXlsxStructure(bytes, GB18030)
            ?: false
    }

    private fun inspectXlsxStructure(bytes: ByteArray, charset: Charset): Boolean? {
        var hasContentTypes = false
        var hasXlEntry = false
        var entryCount = 0
        return try {
            ZipInputStream(ByteArrayInputStream(bytes), charset).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    entryCount++
                    if (entryCount > MAX_ZIP_ENTRIES) return false
                    val name = entry.name.replace('\\', '/').trimStart('/')
                    if (!entry.isDirectory) {
                        if (name.equals("xl/workbook.xml", ignoreCase = true) ||
                            (name.startsWith("xl/worksheets/", ignoreCase = true) &&
                                name.endsWith(".xml", ignoreCase = true))
                        ) {
                            return true
                        }
                        if (name.equals("[Content_Types].xml", ignoreCase = true)) {
                            hasContentTypes = true
                        }
                        if (name.startsWith("xl/", ignoreCase = true)) {
                            hasXlEntry = true
                        }
                        if (hasContentTypes && hasXlEntry) {
                            return true
                        }
                    }
                    zis.closeEntry()
                }
            }
            false
        } catch (_: IllegalArgumentException) {
            // Non-UTF-8 (e.g., GBK) entry filename in a regular ZIP archive; caller may retry with GB18030.
            null
        } catch (_: Exception) {
            false
        }
    }

    fun readFirstSheetRows(bytes: ByteArray): List<List<String>> {
        if (!isXlsxZip(bytes)) return emptyList()

        var sharedStringsXml: ByteArray? = null
        val worksheets = sortedMapOf<String, ByteArray>()
        var entryCount = 0

        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                entryCount++
                if (entryCount > MAX_ZIP_ENTRIES) {
                    throw IllegalArgumentException("XLSX archive exceeds maximum entry limit")
                }
                val name = entry.name.replace('\\', '/').trimStart('/')
                if (!entry.isDirectory) {
                    when {
                        name.equals("xl/sharedStrings.xml", ignoreCase = true) -> {
                            sharedStringsXml = readBounded(zis, MAX_XML_ENTRY_BYTES)
                                ?: throw IllegalArgumentException("XLSX sharedStrings exceeds size limit")
                        }

                        name.startsWith("xl/worksheets/", ignoreCase = true) &&
                            name.endsWith(".xml", ignoreCase = true) -> {
                            worksheets[name] = readBounded(zis, MAX_XML_ENTRY_BYTES)
                                ?: throw IllegalArgumentException("XLSX worksheet exceeds size limit")
                        }
                    }
                }
                zis.closeEntry()
            }
        }

        val sheetBytes = worksheets.entries.firstOrNull { (k, _) ->
            k.equals("xl/worksheets/sheet1.xml", ignoreCase = true)
        }?.value ?: worksheets.values.firstOrNull() ?: return emptyList()

        val sharedStrings = sharedStringsXml?.let(::parseSharedStrings).orEmpty()
        return parseWorksheet(sheetBytes, sharedStrings)
    }

    internal fun readBounded(input: InputStream, maxBytes: Int): ByteArray? {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > maxBytes) return null
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }

    private fun parseSharedStrings(xmlBytes: ByteArray): List<String> {
        val doc = parseXmlSecure(xmlBytes)
        val siNodes = doc.getElementsByTagNameNS("*", "si")
        val result = ArrayList<String>(siNodes.length)
        for (i in 0 until siNodes.length) {
            val siElement = siNodes.item(i) as? Element ?: continue
            val textRuns = siElement.getElementsByTagNameNS("*", "t")
            val sb = StringBuilder()
            for (j in 0 until textRuns.length) {
                sb.append(textRuns.item(j).textContent.orEmpty())
            }
            result.add(sb.toString())
        }
        return result
    }

    private fun parseWorksheet(xmlBytes: ByteArray, sharedStrings: List<String>): List<List<String>> {
        val doc = parseXmlSecure(xmlBytes)
        val rowNodes = doc.getElementsByTagNameNS("*", "row")
        val rows = ArrayList<List<String>>(rowNodes.length)

        for (i in 0 until rowNodes.length) {
            val rowElement = rowNodes.item(i) as? Element ?: continue
            val cellMap = sortedMapOf<Int, String>()
            var fallbackColIndex = 0
            val children = rowElement.childNodes
            for (j in 0 until children.length) {
                val node = children.item(j)
                if (node.nodeType != Node.ELEMENT_NODE) continue
                val cellElement = node as Element
                if (localNameOf(cellElement) != "c") continue

                val ref = cellElement.getAttribute("r")
                val colIndex = parseColumnIndex(ref) ?: fallbackColIndex
                fallbackColIndex = colIndex + 1

                val value = extractCellValue(cellElement, sharedStrings)
                if (value.isNotEmpty()) {
                    cellMap[colIndex] = value
                }
            }

            if (cellMap.isEmpty()) continue
            val maxCol = cellMap.lastKey()
            val rowList = MutableList(maxCol + 1) { "" }
            cellMap.forEach { (col, text) -> rowList[col] = text }
            if (rowList.any { it.isNotBlank() }) {
                rows.add(rowList)
            }
        }
        return rows
    }

    private fun extractCellValue(cell: Element, sharedStrings: List<String>): String {
        val cellType = cell.getAttribute("t")
        return when (cellType) {
            "s" -> {
                val idx = firstChildText(cell, "v")?.trim()?.toIntOrNull() ?: return ""
                sharedStrings.getOrNull(idx).orEmpty()
            }

            "inlineStr" -> {
                val isNode = firstChildElement(cell, "is") ?: return ""
                val tNodes = isNode.getElementsByTagNameNS("*", "t")
                buildString {
                    for (k in 0 until tNodes.length) {
                        append(tNodes.item(k).textContent.orEmpty())
                    }
                }
            }

            "b" -> if (firstChildText(cell, "v")?.trim() == "1") "true" else "false"

            else -> firstChildText(cell, "v").orEmpty()
        }
    }

    private fun firstChildElement(parent: Element, targetLocalName: String): Element? {
        val children = parent.childNodes
        for (i in 0 until children.length) {
            val child = children.item(i)
            if (child.nodeType == Node.ELEMENT_NODE && localNameOf(child as Element) == targetLocalName) {
                return child
            }
        }
        return null
    }

    private fun firstChildText(parent: Element, targetLocalName: String): String? =
        firstChildElement(parent, targetLocalName)?.textContent

    private fun localNameOf(element: Element): String =
        element.localName ?: element.tagName.substringAfter(':')

    /**
     * Converts Excel column letters (e.g. "A16" -> 0, "K16" -> 10, "AA2" -> 26) to 0-based index.
     */
    internal fun parseColumnIndex(cellRef: String): Int? {
        if (cellRef.isEmpty()) return null
        var result = 0
        var foundLetter = false
        for (ch in cellRef) {
            val upper = ch.uppercaseChar()
            if (upper in 'A'..'Z') {
                result = result * 26 + (upper - 'A' + 1)
                foundLetter = true
            } else {
                break
            }
        }
        return if (foundLetter) result - 1 else null
    }

    private fun parseXmlSecure(xmlBytes: ByteArray): Document {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            setFeatureSafe("http://apache.org/xml/features/disallow-doctype-decl", true)
            setFeatureSafe("http://xml.org/sax/features/external-general-entities", false)
            setFeatureSafe("http://xml.org/sax/features/external-parameter-entities", false)
            setFeatureSafe("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
            setFeatureSafe(XMLConstants.FEATURE_SECURE_PROCESSING, true)
            runCatching { isXIncludeAware = false }
            runCatching { isExpandEntityReferences = false }
        }
        return factory.newDocumentBuilder().parse(ByteArrayInputStream(xmlBytes))
    }

    private fun DocumentBuilderFactory.setFeatureSafe(name: String, value: Boolean) {
        runCatching { setFeature(name, value) }
    }
}
