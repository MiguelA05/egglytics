package com.egglytics.domain.usecase

import com.egglytics.domain.model.Payment
import com.egglytics.domain.model.PaymentType
import com.egglytics.domain.model.Sale

internal data class Receivables(val buckets: Long, val amount: Long)

internal fun receivables(activeSales: List<Sale>, activePayments: List<Payment>): Receivables {
    val paid = activePayments.filter { it.type == PaymentType.PAYMENT }
        .groupBy { it.saleId }.mapValues { (_, payments) -> payments.sumOf { it.amount } }
    var buckets = 0L
    var amount = 0L
    for (sale in activeSales) {
        val balance = sale.total - (paid[sale.id] ?: 0L)
        if (sale.paymentTerms == "credit" && balance > 0) {
            amount += balance
            buckets += sale.lines.sumOf { it.buckets }
        }
    }
    return Receivables(buckets, amount)
}
