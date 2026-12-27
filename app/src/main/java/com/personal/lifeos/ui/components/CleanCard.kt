package com.personal.lifeos.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.personal.lifeos.data.local.TransactionEntity
import com.personal.lifeos.data.local.TxSource
import com.personal.lifeos.data.local.TxType
import com.personal.lifeos.ui.theme.EmeraldPositiveDark
import com.personal.lifeos.ui.theme.EmeraldPositiveLight
import com.personal.lifeos.ui.theme.RedNegativeDark
import com.personal.lifeos.ui.theme.RedNegativeLight
import com.personal.lifeos.ui.util.Formatters

@Composable
fun CleanCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = if (onClick != null) modifier.clickable(onClick = onClick) else modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            content = content
        )
    }
}

@Composable
fun TransactionRowItem(
    tx: TransactionEntity,
    walletMap: Map<String, String>,
    categoryMap: Map<String, String>,
    hideBalances: Boolean,
    onClick: () -> Unit
) {
    val dark = isSystemInDarkTheme()
    val positiveColor = if (dark) EmeraldPositiveDark else EmeraldPositiveLight
    val negativeColor = if (dark) RedNegativeDark else RedNegativeLight

    val walletLabel = when (tx.type) {
        TxType.TRANSFER -> {
            val src = walletMap[tx.walletId] ?: tx.walletId
            val dst = walletMap[tx.targetWalletId] ?: tx.targetWalletId ?: "-"
            "$src -> $dst"
        }
        else -> walletMap[tx.walletId] ?: tx.walletId
    }

    val categoryLabel = when (tx.type) {
        TxType.TRANSFER -> "Pindah Saldo"
        TxType.RECEIVABLE -> "Talangan"
        TxType.REIMBURSE -> "Pelunasan Talangan"
        else -> {
            val normId = com.personal.lifeos.data.FinanceCategoryCatalog.normalizeCategoryId(tx.categoryId)
            when (normId) {
                "cat_subscription" -> "Langganan"
                else -> categoryMap[normId] ?: categoryMap[tx.categoryId] ?: "Makan & Minum"
            }
        }
    }

    val amountPrefix = when (tx.type) {
        TxType.EXPENSE, TxType.RECEIVABLE -> "-"
        TxType.INCOME, TxType.REIMBURSE -> "+"
        else -> ""
    }
    val amountColor: Color = when (tx.type) {
        TxType.EXPENSE -> negativeColor
        TxType.INCOME, TxType.REIMBURSE -> positiveColor
        else -> MaterialTheme.colorScheme.onSurface
    }

    // Tampilkan keterangan pembelian yang jelas (bukan nama bank/merchant generik)
    val displayTitle = tx.merchant.ifBlank { tx.note }.ifBlank { categoryLabel }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = displayTitle,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "$categoryLabel · ${Formatters.timeOnly(tx.occurredAt)}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = if (hideBalances) "Rp •••••••" else "$amountPrefix${Formatters.rupiah(tx.amount)}",
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            color = amountColor
        )
    }
}
