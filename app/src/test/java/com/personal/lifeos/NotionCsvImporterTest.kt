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

    @Test
    fun importsActualUserExpenseCsvFormatAccurately() {
        val userCsv = """
            Tanggal,Transaksi,Kategori,Jumlah,Metode,Catatan
            2026-11-29,Laundry,Laundry & Kebersihan,70000,,
            2026-11-29,Wingstop,Makanan,129000,,
            2026-12-06,Cukur,Perawatan Diri,30000,,
            2026-12-09,Selada,Makanan,15000,,sarapan
            2026-12-15,Kabel data,Belanja,55000,,
        """.trimIndent()

        val result = NotionCsvImporter.parseCsv(
            rawContent = userCsv,
            availableWallets = LifeOsDatabase.DEFAULT_WALLETS,
            fallbackWalletId = "cash"
        )

        assertEquals(5, result.imported.size)
        assertEquals(0, result.skippedRows)

        assertEquals("Laundry", result.imported[0].merchant)
        assertEquals("cat_laundry", result.imported[0].categoryId)
        assertEquals(70_000L, result.imported[0].amount)
        assertEquals("cash", result.imported[0].walletId)

        assertEquals("Wingstop", result.imported[1].merchant)
        assertEquals("cat_food", result.imported[1].categoryId)

        assertEquals("Cukur", result.imported[2].merchant)
        assertEquals("cat_personal_care", result.imported[2].categoryId)

        assertEquals("Selada", result.imported[3].merchant)
        assertEquals("sarapan", result.imported[3].note)
    }
}
