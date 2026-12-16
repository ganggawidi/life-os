package com.personal.lifeos

import com.personal.lifeos.data.NotionCsvImporter
import com.personal.lifeos.data.local.LifeOsDatabase
import com.personal.lifeos.data.local.TxType
import org.junit.Assert.assertEquals
import org.junit.Test

class NotionCsvImporterTest {

    @Test
    fun importsQuotedNotionCsvAcrossAllWallets() {
        val csv = "\uFEFF" + """
            Tanggal,Nama,Nominal,Tipe,Kategori,Dompet,Catatan
            2026-12-01,"Kopi, Roti Pagi","Rp 42.000",Pengeluaran,Makanan,GoPay,"Sarapan, kantor"
            02/12/2026,Gaji Desember,"Rp 12,500,000.00",Pemasukan,Gaji,myBCA,Gaji pokok
            2026-12-03,Langganan Gym,350000,Expense,Gym,Jago,Membership bulanan
            2026-12-04,Listrik Token,Rp 200.000,Keluar,Tagihan,wondr,Token rumah
        """.trimIndent()

        val result = NotionCsvImporter.parseCsv(csv, LifeOsDatabase.DEFAULT_WALLETS)
        assertEquals(4, result.imported.size)
        assertEquals(0, result.skippedRows)

        assertEquals("Kopi, Roti Pagi", result.imported[0].merchant)
        assertEquals(42_000L, result.imported[0].amount)
        assertEquals("gopay", result.imported[0].walletId)
        assertEquals(TxType.EXPENSE, result.imported[0].type)

        assertEquals(12_500_000L, result.imported[1].amount)
        assertEquals("mybca", result.imported[1].walletId)
        assertEquals(TxType.INCOME, result.imported[1].type)

        assertEquals("jago", result.imported[2].walletId)
        assertEquals("cat_health", result.imported[2].categoryId)

        assertEquals("wondr", result.imported[3].walletId)
        assertEquals("cat_bills", result.imported[3].categoryId)
    }
}
