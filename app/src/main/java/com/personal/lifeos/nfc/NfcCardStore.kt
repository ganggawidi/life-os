package com.personal.lifeos.nfc

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class NfcCardStore(context: Context) {
    private val prefs = context.getSharedPreferences("lifeos_nfc_cards", Context.MODE_PRIVATE)

    fun loadAll(): List<SavedNfcCard> {
        val raw = prefs.getString("cards_json", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            List(arr.length()) { idx ->
                val o = arr.getJSONObject(idx)
                val histArr = o.optJSONArray("tapHistory")
                val history = if (histArr != null) {
                    List(histArr.length()) { hIdx ->
                        val h = histArr.getJSONObject(hIdx)
                        NfcTapHistoryEntry(
                            timestampMs = h.optLong("timestampMs", 0L),
                            previousBalance = h.optLong("previousBalance", 0L),
                            newBalance = h.optLong("newBalance", 0L),
                            signedDelta = h.optLong("signedDelta", 0L),
                            note = h.optString("note")
                        )
                    }
                } else emptyList()

                SavedNfcCard(
                    uidHex = o.optString("uidHex"),
                    alias = o.optString("alias"),
                    category = runCatching { NfcCardCategory.valueOf(o.optString("category")) }
                        .getOrDefault(NfcCardCategory.EMONEY),
                    issuerName = o.optString("issuerName"),
                    networkLabel = o.optString("networkLabel"),
                    cardNumberMasked = o.optString("cardNumberMasked"),
                    expiryMmYy = o.optString("expiryMmYy"),
                    lastBalanceRupiah = if (o.has("lastBalanceRupiah") && !o.isNull("lastBalanceRupiah")) {
                        o.optLong("lastBalanceRupiah")
                    } else null,
                    linkedWalletId = o.optString("linkedWalletId"),
                    autoLogExpense = o.optBoolean("autoLogExpense", false),
                    tapHistory = history,
                    lastTappedAtMs = o.optLong("lastTappedAtMs", System.currentTimeMillis())
                )
            }.filter { it.uidHex.isNotBlank() }
        }.getOrDefault(emptyList())
    }

    fun findByUid(uidHex: String): SavedNfcCard? =
        loadAll().firstOrNull { it.uidHex.equals(uidHex, ignoreCase = true) }

    fun upsert(card: SavedNfcCard): List<SavedNfcCard> {
        val current = loadAll().toMutableList()
        val idx = current.indexOfFirst { it.uidHex.equals(card.uidHex, ignoreCase = true) }
        if (idx >= 0) current[idx] = card else current.add(0, card)
        persist(current)
        return current
    }

    fun delete(uidHex: String): List<SavedNfcCard> {
        val updated = loadAll().filterNot { it.uidHex.equals(uidHex, ignoreCase = true) }
        persist(updated)
        return updated
    }

    private fun persist(cards: List<SavedNfcCard>) {
        val arr = JSONArray()
        cards.forEach { c ->
            val obj = JSONObject()
                .put("uidHex", c.uidHex)
                .put("alias", c.alias)
                .put("category", c.category.name)
                .put("issuerName", c.issuerName)
                .put("networkLabel", c.networkLabel)
                .put("cardNumberMasked", c.cardNumberMasked)
                .put("expiryMmYy", c.expiryMmYy)
                .put("linkedWalletId", c.linkedWalletId)
                .put("autoLogExpense", c.autoLogExpense)
                .put("lastTappedAtMs", c.lastTappedAtMs)
            if (c.lastBalanceRupiah != null) {
                obj.put("lastBalanceRupiah", c.lastBalanceRupiah)
            }
            val histArr = JSONArray()
            c.tapHistory.take(10).forEach { h ->
                histArr.put(
                    JSONObject()
                        .put("timestampMs", h.timestampMs)
                        .put("previousBalance", h.previousBalance)
                        .put("newBalance", h.newBalance)
                        .put("signedDelta", h.signedDelta)
                        .put("note", h.note)
                )
            }
            obj.put("tapHistory", histArr)
            arr.put(obj)
        }
        prefs.edit().putString("cards_json", arr.toString()).apply()
    }
}
