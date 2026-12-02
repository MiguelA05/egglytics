package com.egglytics.domain.usecase

import com.egglytics.domain.model.Expense
import com.egglytics.domain.model.FeedIngredient
import com.egglytics.domain.model.FeedPurchase
import com.egglytics.domain.model.Funding
import com.egglytics.domain.model.InvestmentSource
import com.egglytics.domain.model.LotLink
import com.egglytics.domain.model.NotebookEntry
import com.egglytics.domain.model.NotebookTotals
import com.egglytics.domain.model.Payment
import com.egglytics.domain.model.PaymentMethod
import com.egglytics.domain.model.PaymentType
import com.egglytics.domain.model.assignedSources
import com.egglytics.domain.model.inReport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth

class InvestmentLedgerTest {
    private val april = YearMonth.of(2026, 4)
    private val entries = listOf(
        NotebookEntry("a", april, true, "Ana", 54000, 3, Funding.BUSINESS),
        NotebookEntry("b", april, true, "Luis", 36000, 2, Funding.BUSINESS),
        NotebookEntry("m", april, false, "Mantenimiento", 20000, 0, Funding.BUSINESS),
        NotebookEntry("f", april, false, "Alimento", 30000, 0, Funding.BUSINESS),
        NotebookEntry("p", april, false, "Aves", 100000, 0, Funding.PERSONAL),
    )

    @Test
    fun `allocation uses the original payment and voids affect every report once`() {
        val totals = NotebookTotals.from(entries)
        assertEquals(NotebookTotals(5,90000,50000,100000,0),totals)
        assertEquals(40000L,totals.flow)
        val sources = entries.filterNot { it.sale }
            .map { InvestmentSource(it.id,it.month,it.label,it.amount,it.funding) } +
            listOf(InvestmentSource("two",april,"Aves",70000,Funding.PERSONAL),
                InvestmentSource("three",april,"Aves",50000,Funding.PERSONAL))
        val links = listOf(LotLink("p","1","Aves"), LotLink("f","1","Alimento"),
            LotLink("two","2","Aves"), LotLink("three","3","Aves"))
        fun cost(id: String, active: List<InvestmentSource>) = assignedSources(id,links,active).sumOf { it.amount }
        assertEquals(130000L,cost("1",sources))
        assertEquals(250000L,listOf("1","2","3").sumOf { cost(it,sources) })
        val after = sources.filterNot { it.key == "f" }
        assertEquals(220000L,listOf("1","2","3").sumOf { cost(it,after) })
        val corrected = entries.map { if (it.id == "f") it.copy(voidReason = "Duplicado") else it }
        assertEquals(70000L,NotebookTotals.from(corrected).flow)
        assertFalse(sources.first().inReport(april.atDay(2),april.atEndOfMonth(),setOf(april)))
        assertFalse(sources.first().inReport(april.atDay(1),april.atEndOfMonth(),emptySet()))
        assertTrue(sources.first().inReport(april.atDay(1),april.atEndOfMonth(),setOf(april)))
    }

    @Test
    fun `december cash is independent of april and capital purchases agree with closing`() {
        val day = LocalDate.of(2026,12,1)
        val now = Instant.parse("2026-12-01T17:00:00Z")
        val expense = Expense("maintenance",day,now,"op","maintenance",8000,"nequi")
        val purchase = FeedPurchase("food",day,now,"op",FeedIngredient.CONCENTRATE,1,
            totalCost = 10000,methodId = "cash")
        val payment = Payment("paid",day,now,"op","sale",amount = 18000,methodId = "cash",type = PaymentType.PAYMENT)
        val methods = listOf(PaymentMethod("cash","Efectivo",true),PaymentMethod("nequi","Nequi",true))
        val request = CashAndResultRequest(methods,
            baseByMethod = mapOf("cash" to 180000L,"nequi" to 50000L), payments = listOf(payment),
            expenses = listOf(expense),feedPurchases = listOf(purchase),periodStart = day,periodEnd = day)
        val calculate = GetCashAndResultUseCase()
        val base = calculate(request)
        assertEquals(listOf(188000L,42000L),base.balancesByMethod.map { it.balance })
        assertEquals(230000L,base.totalCashBalance)
        assertEquals(base.totalCashBalance,calculate(request.copy(periodStart = april.atDay(1))).totalCashBalance)
        val capital = expense.copy(id = "birds",categoryId = Expense.INVESTMENT_CATEGORY,amount = 30000)
        val result = calculate(request.copy(expenses = listOf(expense,capital)))
        assertEquals(200000L,result.totalCashBalance)
        assertEquals(base.resultSummary.approximateResult,result.resultSummary.approximateResult)
        assertEquals(30000L,result.resultSummary.invested)
        val closing = buildClosingSummary(ClosingInputs(expenses = listOf(expense,capital)),day,emptyMap(),emptyMap(),0)
        assertEquals(8000L,closing.getValue("operatingExpensesTotal"))
        assertEquals(30000L,closing.getValue("investmentOutflows"))
    }
}

