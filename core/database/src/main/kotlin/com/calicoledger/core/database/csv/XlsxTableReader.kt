package com.calicoledger.core.database.csv

import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Lightweight, zero-external-dependency OpenXML `.xlsx` reader for the first worksheet.
 * Uses JDK `ZipInputStream` and XXE-hardened DOM parsing to support official WeChat Pay
 * `.xlsx` bill exports on Android and JVM without pulling Apache POI.
 */
object XlsxTableReader {

    fun isXlsxZip(bytes: ByteArray): Boolean =
        bytes.size >= 4 &&
            bytes[0] == 0x50.toByte() && // 'P'
            bytes[1] == 0x4B.toByte() && // 'K'
            bytes[2] == 0x03.toByte() &&
            bytes[3] == 0x04.toByte()

    fun readFirstSheetRows(bytes: ByteArray): List<List<String>> {
        if (!isXlsxZip(bytes)) return emptyList()

        var sharedStringsXml: ByteArray? = null
        val worksheets = sortedMapOf<String, ByteArray>()

        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                val name = entry.name.replace('\\', '/')
                if (!entry.isDirectory) {
                    when {
                        name.equals("xl/sharedStrings.xml", ignoreCase = true) -> {
                            sharedStringsXml = zis.readBytes()
                        }

                        name.startsWith("xl/worksheets/", ignoreCase = true) &&
                            name.endsWith(".xml", ignoreCase = true) -> {
                            worksheets[name] = zis.readBytes()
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

    private fun parseSharedStrings(xmlBytes: ByteArray): List<String> {
        val doc = parseXmlSecure(xmlBytes)
        val siNodes = doc.getElementsByTagName("si")
        val result = ArrayList<String>(siNodes.length)
        for (i in 0 until siNodes.length) {
            val siElement = siNodes.item(i) as? Element ?: continue
            val textRuns = siElement.getElementsByTagName("t")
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
        val rowNodes = doc.getElementsByTagName("row")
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
                val tNodes = isNode.getElementsByTagName("t")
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
            isNamespaceAware = false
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
