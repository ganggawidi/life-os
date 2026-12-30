package com.personal.lifeos.work

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkOsCoreTest {

    @Test
    fun employeeImporter_parsesNativeXlsxWorkbookWithSharedStringsAndSparseColumns() {
        val sharedStringsXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" count="15" uniqueCount="15">
              <si><t>NO</t></si>
              <si><t>NAMA</t></si>
              <si><t>KEDUDUKAN</t></si>
              <si><t>KATEGORI</t></si>
              <si><t>RUMPUN</t></si>
              <si><t>TINGKAT</t></si>
              <si><t>KEL UKER</t></si>
              <si><t>STATUS</t></si>
              <si><t>Gangga Widi</t></si>
              <si><t>Aktif</t></si>
              <si><t>Fungsional</t></si>
              <si><t>Sandi &amp; Siber</t></si>
              <si><t>Ahli Pertama</t></si>
              <si><t>D1</t></si>
              <si><t>PNS</t></si>
            </sst>
        """.trimIndent()

        val sheet1Xml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
              <sheetData>
                <row r="1">
                  <c r="A1" t="s"><v>0</v></c>
                  <c r="B1" t="s"><v>1</v></c>
                  <c r="C1" t="s"><v>2</v></c>
                  <c r="D1" t="s"><v>3</v></c>
                  <c r="E1" t="s"><v>4</v></c>
                  <c r="F1" t="s"><v>5</v></c>
                  <c r="G1" t="s"><v>6</v></c>
                  <c r="H1" t="s"><v>7</v></c>
                </row>
                <row r="2">
                  <c r="A2"><v>1</v></c>
                  <c r="B2"><v>2</v></c>
                  <c r="C2"><v>8</v></c>
                  <c r="D2"><v>9</v></c>
                  <c r="E2"><v>10</v></c>
                  <c r="F2"><v>11</v></c>
                  <c r="G2"><v>12</v></c>
                  <c r="H2"><v>13</v></c>
                </row>
                <row r="3">
                  <c r="A3"><v>1.0</v></c>
                  <c r="B3" t="s"><v>8</v></c>
                  <c r="C3" t="s"><v>9</v></c>
                  <c r="D3" t="s"><v>10</v></c>
                  <c r="E3" t="s"><v>11</v></c>
                  <c r="F3" t="s"><v>12</v></c>
                  <c r="G3" t="s"><v>13</v></c>
                  <c r="H3" t="s"><v>14</v></c>
                </row>
              </sheetData>
            </worksheet>
        """.trimIndent()

        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(ZipEntry("xl/sharedStrings.xml"))
            zos.write(sharedStringsXml.toByteArray(StandardCharsets.UTF_8))
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("xl/worksheets/sheet1.xml"))
            zos.write(sheet1Xml.toByteArray(StandardCharsets.UTF_8))
            zos.closeEntry()
        }

        val res = EmployeeCsvImporter.parseBytes(baos.toByteArray())
        assertTrue(res.isSuccess)
        val employees = res.getOrThrow()
        assertEquals(1, employees.size)
        val emp = employees.first()
        assertEquals(1, emp.orderNo)
        assertEquals("Gangga Widi", emp.nama)
        assertEquals("Aktif", emp.kedudukan)
        assertEquals("Fungsional", emp.kategori)
        assertEquals("Sandi & Siber", emp.rumpun)
        assertEquals("Ahli Pertama", emp.tingkat)
        assertEquals("D1", emp.kelUker)
        assertEquals("PNS", emp.status)
    }

    @Test
    fun employeeImporter_rejectsLegacyXlsAndBinaryGarbageCleanly() {
        val fakeXls = byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11.toByte(), 0xE0.toByte(), 0x00, 0x01)
        val xlsRes = EmployeeCsvImporter.parseBytes(fakeXls)
        assertTrue(xlsRes.isFailure)
        assertTrue(xlsRes.exceptionOrNull()?.message?.contains(".xls") == true)

        val binaryGarbage = byteArrayOf(0x25, 0x50, 0x44, 0x46, 0x00, 0x01, 0x02, 0x03)
        val binRes = EmployeeCsvImporter.parseBytes(binaryGarbage)
        assertTrue(binRes.isFailure)
    }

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
