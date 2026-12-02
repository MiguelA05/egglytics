package com.egglytics.domain.model

import java.time.YearMonth
import java.time.LocalDate

enum class Funding(val label: String) {
    BUSINESS("Negocio"), PERSONAL("Dinero personal"), UNKNOWN("Sin identificar")
}

const val MAX_LEDGER_LABEL = 120
const val MAX_LEDGER_AMOUNT = 999_999_999_999L
const val MAX_BUCKETS_PER_ROW = 99_999_999L
const val MAX_PAGE_REFERENCE = 100

data class NotebookEntry(
    val id: String,
    val month: YearMonth,
    val sale: Boolean,
    val label: String,
    val amount: Long,
    val buckets: Long,
    val funding: Funding,
    val reference: String = "",
    val voidReason: String = "",
) {
    init {
        require(label.isNotBlank() && label.length <= MAX_LEDGER_LABEL) { "Ingresa un nombre de hasta 120 caracteres." }
        require(amount in 1..MAX_LEDGER_AMOUNT) { "Ingresa un valor positivo en pesos enteros." }
        require(if (sale) buckets in 1..MAX_BUCKETS_PER_ROW && funding == Funding.BUSINESS else buckets == 0L)
        require(reference.length <= MAX_PAGE_REFERENCE)
    }
}

data class NotebookTotals(
    val buckets: Long, val collected: Long, val businessPaid: Long, val personalPaid: Long, val unknownPaid: Long,
) {
    val flow: Long get() = collected - businessPaid

    companion object {
        fun from(entries: List<NotebookEntry>): NotebookTotals {
            val active = entries.filter { it.voidReason.isEmpty() }
            val sales = active.filter { it.sale }
            val expenses = active.filterNot { it.sale }
            fun paid(by: Funding) = expenses.filter { it.funding == by }.sumOf { it.amount }
            return NotebookTotals(sales.sumOf { it.buckets }, sales.sumOf { it.amount },
                paid(Funding.BUSINESS), paid(Funding.PERSONAL), paid(Funding.UNKNOWN))
        }
    }
}

data class InvestmentSource(
    val key: String, val month: YearMonth, val label: String, val amount: Long, val funding: Funding,
    val date: LocalDate? = null,
)

fun InvestmentSource.inReport(start: LocalDate, end: LocalDate, reviewed: Set<YearMonth>): Boolean =
    date?.let { it in start..end } ?: (month in reviewed && month.atDay(1) >= start && month.atEndOfMonth() <= end)

data class InvestmentLot(val id: String, val name: String, val month: YearMonth, val coop: String)
data class LotLink(val key: String, val lotId: String, val concept: String)

fun assignedSources(lotId: String, links: List<LotLink>, sources: List<InvestmentSource>): List<InvestmentSource> {
    val keys = links.filter { it.lotId == lotId }.map { it.key }.toSet()
    return sources.filter { it.key in keys }.distinctBy { it.key }
}

