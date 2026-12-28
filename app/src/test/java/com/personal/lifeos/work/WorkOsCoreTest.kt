package com.personal.lifeos.work

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkOsCoreTest {

    @Test
    fun employeeImporter_parsesExact8ColumnsAndSkipsExcelNumberIndexRow() {
        val sampleExcelCsv = """
            NO;NAMA;KEDUDUKAN;KATEGORI;RUMPUN;TINGKAT;KEL UKER;STATUS
            1;2;8;9;10;11;12;13
            1;Budi Santoso;Aktif Dinas;Fungsional;Sandi & Siber;Ahli Muda;D1;PNS
            2;Siti Rahma;Tugas Belajar;Struktural;Manajemen;III/c;Setama;PNS
        """.trimIndent()

        val parsed = EmployeeCsvImporter.parseCsvOrTsv(sampleExcelCsv)
        assertEquals(2, parsed.size)

        val first = parsed[0]
        assertEquals(1, first.orderNo)
        assertEquals("Budi Santoso", first.nama)
        assertEquals("Aktif Dinas", first.kedudukan)
        assertEquals("Fungsional", first.kategori)
        assertEquals("Sandi & Siber", first.rumpun)
        assertEquals("Ahli Muda", first.tingkat)
        assertEquals("D1", first.kelUker)
        assertEquals("PNS", first.status)

        val second = parsed[1]
        assertEquals(2, second.orderNo)
        assertEquals("Siti Rahma", second.nama)
        assertEquals("Setama", second.kelUker)
    }

    @Test
    fun employeeImporter_parsesTabSeparatedExcelCopyPasteWithHiddenExtraColumns() {
        val tsv = "NO\tNAMA\tNIP\tKEDUDUKAN\tKATEGORI\tRUMPUN\tTINGKAT\tKEL UKER\tSTATUS\n" +
            "5\tAndi Pratama\t199501012020121001\tAktif\tJF\tKeamanan Informasi\tPertama\tPusdiklat\tCPNS"

        val parsed = EmployeeCsvImporter.parseCsvOrTsv(tsv)
        assertEquals(1, parsed.size)
        assertEquals("Andi Pratama", parsed[0].nama)
        assertEquals("Pusdiklat", parsed[0].kelUker)
        assertTrue(parsed[0].extraInfo.contains("NIP: 199501012020121001"))
    }

    @Test
    fun jdihProcessor_chunksByPasalAndRetrievesExactArticleForRag() {
        val docText = """
            PERATURAN BADAN NOMOR 14 TAHUN 2026 TENTANG DISIPLIN DAN CUTI PEGAWAI
            BAB I KETENTUAN UMUM
            Pasal 1
            Dalam Peraturan ini yang dimaksud dengan Pegawai adalah ASN di lingkungan instansi.
            Pasal 2
            Jam kerja efektif pegawai adalah 37,5 jam dalam satu minggu.
            Pasal 12
            Cuti tahunan diberikan paling lama 12 hari kerja setelah pegawai bekerja paling singkat 1 tahun secara terus menerus.
        """.trimIndent()

        val doc = JdihDocumentEntity(
            id = "doc-14",
            docType = "Permen / Perban",
            docNumber = "14",
            docYear = 2026,
            title = "Disiplin dan Cuti Pegawai",
            fullText = docText
        )
        val chunks = JdihDocumentProcessor.chunkDocumentText(doc.id, docText)
        assertTrue(chunks.size >= 3)
        assertTrue(chunks.any { it.heading.contains("Pasal 12", ignoreCase = true) })

        val hits = JdihDocumentProcessor.searchRelevantChunks(
            query = "berapa hari hak cuti tahunan pegawai?",
            documents = listOf(doc),
            chunks = chunks,
            limit = 3
        )
        assertTrue(hits.isNotEmpty())
        assertTrue(hits.first().chunk.heading.contains("Pasal 12", ignoreCase = true))
        assertTrue(hits.first().chunk.content.contains("12 hari kerja"))
    }

    @Test
    fun notionUuidFormatter_formats32HexCleanly() {
        val raw = "a8aec43384f447ed84390e8e42c2e089"
        assertEquals("a8aec433-84f4-47ed-8439-0e8e42c2e089", NotionSyncManager.formatUuidIf32(raw))
    }
}
