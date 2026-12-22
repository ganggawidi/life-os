package com.personal.lifeos.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VaultImporterTest {

    @Test
    fun importsBitwardenJsonWithFoldersTotpCardAndNote() {
        val bwJson = """
            {
              "encrypted": false,
              "folders": [
                {"id": "f1", "name": "Kerja"}
              ],
              "items": [
                {
                  "type": 1,
                  "folderId": "f1",
                  "favorite": true,
                  "name": "GitHub",
                  "notes": "Akun utama",
                  "login": {
                    "uris": [{"uri": "https://github.com"}],
                    "username": "dev@example.com",
                    "password": "SuperStrongPassword!2026",
                    "totp": "otpauth://totp/GitHub:dev?secret=JBSWY3DPEHPK3PXP&issuer=GitHub"
                  }
                },
                {
                  "type": 2,
                  "name": "Kode Pemulihan Server",
                  "notes": "Simpan offline"
                },
                {
                  "type": 3,
                  "name": "Kartu Debit BCA",
                  "card": {
                    "cardholderName": "Gangga",
                    "brand": "Mastercard",
                    "number": "5200123456789012",
                    "expMonth": "08",
                    "expYear": "2029",
                    "code": "123"
                  }
                }
              ]
            }
        """.trimIndent()

        val res = VaultImporter.parseExportText(bwJson)
        assertEquals("Bitwarden JSON", res.sourceFormat)
        assertEquals(3, res.items.size)

        val gh = res.items[0]
        assertEquals(VaultItemType.LOGIN, gh.itemType)
        assertEquals("Kerja", gh.folder)
        assertTrue(gh.isFavorite)
        assertEquals("https://github.com", gh.url)
        assertEquals("JBSWY3DPEHPK3PXP", gh.totpSeed)

        val note = res.items[1]
        assertEquals(VaultItemType.NOTE, note.itemType)
        assertEquals("Simpan offline", note.notes)

        val card = res.items[2]
        assertEquals(VaultItemType.CARD, card.itemType)
        assertEquals("5200123456789012", card.username)
        assertEquals("123", card.password)
    }

    @Test
    fun importsChromeCsvAndDeduplicatesExistingItems() {
        val chromeCsv = """
            name,url,username,password,note
            Tokopedia,https://tokopedia.com,user@mail.com,"Pass,With,Comma123",Belanja
            Shopee,https://shopee.co.id,user@mail.com,AnotherStrongPass!99,
        """.trimIndent()

        val parsed = VaultImporter.parseExportText(chromeCsv)
        assertEquals("Chrome / Browser CSV", parsed.sourceFormat)
        assertEquals(2, parsed.items.size)
        assertEquals("Pass,With,Comma123", parsed.items[0].password)

        val existing = listOf(parsed.items[0])
        val merged = VaultImporter.mergeImportedLogins(existing, parsed.items)
        assertEquals(1, merged.addedCount)
        assertEquals(1, merged.duplicateCount)
        assertEquals(2, merged.merged.size)
    }

    @Test
    fun generatesPassphraseAndPreservesExtendedFieldsInCodec() {
        val phrase = generatePassphrase(wordCount = 4, separator = "-", includeNumber = true)
        assertEquals(5, phrase.split('-').size)

        val extended = listOf(
            Login(
                label = "Wi-Fi Rumah",
                username = "",
                password = phrase,
                itemType = VaultItemType.WIFI,
                url = "WPA3",
                notes = "Router lantai 2",
                folder = "Pribadi",
                isFavorite = true,
                passwordHistory = listOf("old-password-12345")
            )
        )
        val decoded = decodeLogins(encodeLogins(extended))
        assertEquals(extended, decoded)
    }
}
