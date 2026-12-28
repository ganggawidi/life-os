package com.personal.lifeos.work

import java.util.Locale
import java.util.UUID

object EmployeeCsvImporter {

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
