package com.personal.lifeos.work

import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.w3c.dom.Node

object EmployeeCsvImporter {

    /**
     * Mengimpor daftar pegawai dari file mentah (ByteArray):
     * - Mendukung langsung file Excel modern (.xlsx / OOXML ZIP) tanpa library eksternal.
     * - Mendukung file teks .csv / .tsv (UTF-8 / UTF-16).
     * - Menolak file biner tidak valid atau .xls lama agar tidak menghasilkan karakter rusak.
     */
    fun parseBytes(bytes: ByteArray): Result<List<WorkEmployeeEntity>> {
        if (bytes.isEmpty()) {
            return Result.failure(IllegalArgumentException("Berkas kosong dan tidak memiliki data pegawai."))
        }

        // 1. Deteksi file .xlsx (ZIP magic bytes: PK\x03\x04)
        if (bytes.size >= 4 &&
            bytes[0] == 0x50.toByte() &&
            bytes[1] == 0x4B.toByte() &&
            bytes[2] == 0x03.toByte() &&
            bytes[3] == 0x04.toByte()
        ) {
            return parseXlsxBytes(bytes)
        }

        // 2. Deteksi file .xls lama (OLE2 Compound Binary: D0 CF 11 E0)
        if (bytes.size >= 4 &&
            bytes[0] == 0xD0.toByte() &&
            bytes[1] == 0xCF.toByte() &&
            bytes[2] == 0x11.toByte() &&
            bytes[3] == 0xE0.toByte()
        ) {
            return Result.failure(
                IllegalArgumentException(
                    "Format Excel lama (.xls) belum didukung langsung. Buka di Excel lalu 'Save As' sebagai .xlsx atau .csv, kemudian impor ulang."
                )
            )
        }

        // 3. Deteksi BOM UTF-16 vs UTF-8
        val text = when {
            bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() ->
                String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16LE)
            bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() ->
                String(bytes, 2, bytes.size - 2, StandardCharsets.UTF_16BE)
            else -> {
                // Tolak file biner non-teks (PDF, gambar, arsip lain) sebelum dibaca sebagai CSV
                val sampleLen = minOf(bytes.size, 4096)
                var nulCount = 0
                for (i in 0 until sampleLen) {
                    if (bytes[i] == 0.toByte()) nulCount++
                }
                if (nulCount > 0) {
                    return Result.failure(
                        IllegalArgumentException(
                            "Berkas yang dipilih adalah file biner yang tidak didukung. Gunakan file Excel (.xlsx) atau CSV."
                        )
                    )
                }
                String(bytes, StandardCharsets.UTF_8)
            }
        }

        // Tolak teks yang korup / banyak karakter replacement (\uFFFD)
        val sampleText = text.take(4000)
        val replacementCount = sampleText.count { it == '\uFFFD' }
        if (sampleText.isNotEmpty() && replacementCount * 20 > sampleText.length) {
            return Result.failure(
                IllegalArgumentException(
                    "Berkas tidak terbaca sebagai teks CSV maupun Excel (.xlsx) yang valid."
                )
            )
        }

        val parsed = parseCsvOrTsv(text)
        return if (parsed.isEmpty()) {
            Result.failure(
                IllegalArgumentException(
                    "Tidak ditemukan baris pegawai valid. Pastikan file memiliki kolom NAMA."
                )
            )
        } else {
            Result.success(parsed)
        }
    }

    /**
     * Parser native Excel (.xlsx / ECMA-376 OpenXML) menggunakan ZipInputStream + DOM XML bawaan Android/JVM.
     */
    private fun parseXlsxBytes(bytes: ByteArray): Result<List<WorkEmployeeEntity>> = runCatching {
        var sharedStringsXml: ByteArray? = null
        val sheetEntries = linkedMapOf<String, ByteArray>()

        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val name = entry.name.lowercase(Locale.ROOT)
                when {
                    name == "xl/sharedstrings.xml" -> sharedStringsXml = zis.readBytes()
                    name.startsWith("xl/worksheets/sheet") && name.endsWith(".xml") -> {
                        sheetEntries[name] = zis.readBytes()
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        if (sheetEntries.isEmpty()) {
            throw IllegalArgumentException(
                "Berkas ZIP ini bukan file Excel (.xlsx) yang valid (worksheet tidak ditemukan)."
            )
        }

        val sharedStrings = sharedStringsXml?.let { parseSharedStrings(it) } ?: emptyList()

        // Urutkan sheet1.xml, sheet2.xml, dst. dan pilih sheet pertama yang memiliki data pegawai valid
        val sortedSheets = sheetEntries.entries.sortedBy { (name, _) ->
            Regex("sheet(\\d+)\\.xml").find(name)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: Int.MAX_VALUE
        }

        var bestRows: List<List<String>> = emptyList()
        var bestResult: List<WorkEmployeeEntity> = emptyList()

        for ((_, sheetBytes) in sortedSheets) {
            val rows = parseWorksheetRows(sheetBytes, sharedStrings)
            if (rows.isEmpty()) continue
            val parsed = parseRows(rows)
            val hasNamaHeader = rows.take(15).any { cols ->
                cols.any {
                    val h = normalizeHeader(it)
                    h == "nama" || h == "namapegawai" || h == "namalengkap"
                }
            }
            if (hasNamaHeader && parsed.isNotEmpty()) {
                return@runCatching parsed
            }
            if (parsed.size > bestResult.size) {
                bestResult = parsed
                bestRows = rows
            }
        }

        if (bestResult.isEmpty() && bestRows.isNotEmpty()) {
            bestResult = parseRows(bestRows)
        }
        if (bestResult.isEmpty()) {
            throw IllegalArgumentException(
                "File Excel (.xlsx) terbaca, tetapi tidak ditemukan data pegawai dengan kolom NAMA."
            )
        }
        bestResult
    }

    private fun newXmlDocumentBuilder(): javax.xml.parsers.DocumentBuilder {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            isExpandEntityReferences = false
        }
        return factory.newDocumentBuilder()
    }

    private fun parseSharedStrings(xmlBytes: ByteArray): List<String> {
        val doc = newXmlDocumentBuilder().parse(ByteArrayInputStream(xmlBytes))
        val siNodes = doc.getElementsByTagNameNS("*", "si")
        val result = ArrayList<String>(siNodes.length)
        for (i in 0 until siNodes.length) {
            val siElem = siNodes.item(i) as? Element ?: continue
            result.add(extractAllTText(siElem))
        }
        return result
    }

    private fun extractAllTText(parent: Element): String {
        val sb = StringBuilder()
        val tNodes = parent.getElementsByTagNameNS("*", "t")
        for (j in 0 until tNodes.length) {
            val text = tNodes.item(j)?.textContent
            if (!text.isNullOrEmpty()) sb.append(text)
        }
        return sb.toString()
    }

    private fun parseWorksheetRows(xmlBytes: ByteArray, sharedStrings: List<String>): List<List<String>> {
        val doc = newXmlDocumentBuilder().parse(ByteArrayInputStream(xmlBytes))
        val rowNodes = doc.getElementsByTagNameNS("*", "row")
        val rows = ArrayList<List<String>>(rowNodes.length)

        for (i in 0 until rowNodes.length) {
            val rowElem = rowNodes.item(i) as? Element ?: continue
            val cellsMap = sortedMapOf<Int, String>()
            var fallbackCol = 0

            val children = rowElem.childNodes
            for (j in 0 until children.length) {
                val node = children.item(j)
                if (node.nodeType != Node.ELEMENT_NODE) continue
                val cellElem = node as Element
                val cellLocalName = cellElem.localName ?: cellElem.tagName
                if (cellLocalName != "c") continue

                val cellRef = cellElem.getAttribute("r").orEmpty()
                val colIdx = parseExcelColumnIndex(cellRef) ?: fallbackCol
                fallbackCol = colIdx + 1

                val cellType = cellElem.getAttribute("t").orEmpty()
                val rawValue = when (cellType) {
                    "s" -> {
                        val idx = firstChildText(cellElem, "v")?.trim()?.toIntOrNull()
                        if (idx != null && idx in sharedStrings.indices) sharedStrings[idx] else ""
                    }
                    "inlineStr" -> {
                        val isElem = firstChildElement(cellElem, "is")
                        if (isElem != null) extractAllTText(isElem) else ""
                    }
                    "b" -> {
                        val v = firstChildText(cellElem, "v")?.trim()
                        if (v == "1") "TRUE" else if (v == "0") "FALSE" else v.orEmpty()
                    }
                    else -> {
                        val v = firstChildText(cellElem, "v")?.trim().orEmpty()
                        cleanExcelNumericText(v)
                    }
                }
                cellsMap[colIdx] = rawValue.trim()
            }

            if (cellsMap.isEmpty()) continue
            val maxCol = cellsMap.lastKey()
            val rowList = MutableList(maxCol + 1) { idx -> cellsMap[idx].orEmpty() }
            if (rowList.any { it.isNotBlank() }) {
                rows.add(rowList)
            }
        }
        return rows
    }

    private fun firstChildElement(parent: Element, tagName: String): Element? {
        val children = parent.childNodes
        for (i in 0 until children.length) {
            val n = children.item(i)
            if (n.nodeType == Node.ELEMENT_NODE) {
                val elem = n as Element
                val name = elem.localName ?: elem.tagName
                if (name == tagName) return elem
            }
        }
        return null
    }

    private fun firstChildText(parent: Element, tagName: String): String? =
        firstChildElement(parent, tagName)?.textContent

    private fun parseExcelColumnIndex(cellRef: String): Int? {
        if (cellRef.isBlank()) return null
        var col = 0
        var hasLetters = false
        for (ch in cellRef) {
            if (ch in 'A'..'Z') {
                col = col * 26 + (ch - 'A' + 1)
                hasLetters = true
            } else if (ch in 'a'..'z') {
                col = col * 26 + (ch - 'a' + 1)
                hasLetters = true
            } else {
                break
            }
        }
        return if (hasLetters && col > 0) col - 1 else null
    }

    private fun cleanExcelNumericText(value: String): String {
        if (value.isBlank()) return ""
        // Hilangkan ".0" pada angka bulat yang disimpan sebagai float oleh Excel (misal "1.0" -> "1")
        return if (value.endsWith(".0") && value.dropLast(2).all { it.isDigit() || it == '-' }) {
            value.dropLast(2)
        } else {
            value
        }
    }

    /**
     * Mengimpor daftar pegawai dari file CSV (pemisah koma atau titik-koma Excel Indonesia)
     * maupun hasil copy-paste tabel Excel (pemisah Tab).
     * Otomatis mendeteksi baris header NO, NAMA, KEDUDUKAN, KATEGORI, RUMPUN, TINGKAT, KEL UKER, STATUS
     * serta melewati baris indeks nomor kolom (misal: 1 | 2 | 8 | 9 | 10 | 11 | 12 | 13).
     */
    fun parseCsvOrTsv(rawText: String): List<WorkEmployeeEntity> {
        val lines = rawText
            .removePrefix("\uFEFF")
            .lines()
            .map { it.trimEnd('\r') }
            .filter { it.isNotBlank() }
        if (lines.isEmpty()) return emptyList()

        val delimiter = detectDelimiter(lines.take(8))
        val rows = lines.map { splitCsvLine(it, delimiter) }
        return parseRows(rows)
    }

    private fun parseRows(rows: List<List<String>>): List<WorkEmployeeEntity> {
        if (rows.isEmpty()) return emptyList()

        // Cari baris header yang memuat kolom "NAMA"
        var headerRowIdx = rows.indexOfFirst { cols ->
            cols.any { normalizeHeader(it) == "nama" || normalizeHeader(it) == "namapegawai" || normalizeHeader(it) == "namalengkap" }
        }
        val hasExplicitHeader = headerRowIdx >= 0
        if (!hasExplicitHeader) headerRowIdx = -1

        val headers = if (hasExplicitHeader) rows[headerRowIdx].map(::normalizeHeader) else emptyList()

        fun findCol(vararg candidates: String, fallbackIdx: Int = -1): Int {
            if (hasExplicitHeader) {
                val exact = headers.indexOfFirst { h -> candidates.any { h == it } }
                if (exact >= 0) return exact
                val partial = headers.indexOfFirst { h -> candidates.any { c -> c.length >= 4 && h.contains(c) } }
                if (partial >= 0) return partial
                return -1
            }
            return fallbackIdx
        }

        val idxNo = findCol("no", "nomor", "urut", fallbackIdx = 0)
        val idxNama = findCol("nama", "namapegawai", "namalengkap", fallbackIdx = 1)
        val idxKedudukan = findCol("kedudukan", fallbackIdx = 2)
        val idxKategori = findCol("kategori", fallbackIdx = 3)
        val idxRumpun = findCol("rumpun", fallbackIdx = 4)
        val idxTingkat = findCol("tingkat", fallbackIdx = 5)
        val idxKelUker = findCol("keluker", "kelompokuker", "uker", "unitkerja", fallbackIdx = 6)
        val idxStatus = findCol("status", "statuspegawai", fallbackIdx = 7)

        val mappedIndices = setOf(idxNo, idxNama, idxKedudukan, idxKategori, idxRumpun, idxTingkat, idxKelUker, idxStatus)
            .filter { it >= 0 }

        val dataStartIdx = if (hasExplicitHeader) headerRowIdx + 1 else 0
        val results = mutableListOf<WorkEmployeeEntity>()
        var autoNo = 1

        for (r in dataStartIdx until rows.size) {
            val cols = rows[r]
            if (cols.all { it.isBlank() }) continue
            val rawNama = cols.getOrNull(idxNama)?.trim().orEmpty()
            if (rawNama.isBlank()) continue
            if (rawNama.contains('\uFFFD')) continue

            // Lewati baris sub-header angka nomor kolom Excel (misal: 1 | 2 | 8 | 9 | 10 | 11 | 12 | 13)
            if (rawNama.all { it.isDigit() } && cols.count { it.trim().isNotEmpty() && it.trim().all(Char::isDigit) } >= 3) {
                continue
            }
            if (normalizeHeader(rawNama) == "nama") continue

            val parsedNo = cols.getOrNull(idxNo)?.trim()?.filter { it.isDigit() }?.toIntOrNull() ?: autoNo
            autoNo = maxOf(autoNo + 1, parsedNo + 1)

            // Simpan kolom ekstra lain (misal NIP/Jabatan di kolom 3..7) jika ada
            val extraParts = mutableListOf<String>()
            cols.forEachIndexed { colIdx, value ->
                val v = value.trim()
                if (v.isNotBlank() && colIdx !in mappedIndices) {
                    val colTitle = if (hasExplicitHeader) {
                        rows[headerRowIdx].getOrNull(colIdx)?.trim().orEmpty()
                    } else "Kolom ${colIdx + 1}"
                    if (colTitle.isNotBlank()) {
                        extraParts.add("$colTitle: $v")
                    } else {
                        extraParts.add(v)
                    }
                }
            }

            results.add(
                WorkEmployeeEntity(
                    id = UUID.randomUUID().toString(),
                    orderNo = parsedNo,
                    nama = rawNama,
                    kedudukan = cols.getOrNull(idxKedudukan)?.trim().orEmpty(),
                    kategori = cols.getOrNull(idxKategori)?.trim().orEmpty(),
                    rumpun = cols.getOrNull(idxRumpun)?.trim().orEmpty(),
                    tingkat = cols.getOrNull(idxTingkat)?.trim().orEmpty(),
                    kelUker = cols.getOrNull(idxKelUker)?.trim().orEmpty(),
                    status = cols.getOrNull(idxStatus)?.trim().orEmpty(),
                    extraInfo = extraParts.joinToString(" · ")
                )
            )
        }
        return results
    }

    private fun normalizeHeader(raw: String): String =
        raw.trim().lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "")

    private fun detectDelimiter(sampleLines: List<String>): Char {
        val tabScore = sampleLines.sumOf { it.count { c -> c == '\t' } }
        val semiScore = sampleLines.sumOf { it.count { c -> c == ';' } }
        val commaScore = sampleLines.sumOf { it.count { c -> c == ',' } }
        return when {
            tabScore >= semiScore && tabScore >= commaScore && tabScore > 0 -> '\t'
            semiScore >= commaScore && semiScore > 0 -> ';'
            else -> ','
        }
    }

    internal fun splitCsvLine(line: String, delimiter: Char): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                c == '"' -> {
                    if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                        current.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                c == delimiter && !inQuotes -> {
                    result.add(current.toString().trim())
                    current.clear()
                }
                else -> current.append(c)
            }
            i++
        }
        result.add(current.toString().trim())
        return result
    }
}
