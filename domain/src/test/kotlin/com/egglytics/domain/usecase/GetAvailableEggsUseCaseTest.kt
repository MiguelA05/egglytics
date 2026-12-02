package com.egglytics.domain.usecase

import com.egglytics.domain.model.DeliveryStatus
import com.egglytics.domain.model.EggClassification
import com.egglytics.domain.model.Harvest
import com.egglytics.domain.model.Reversal
import com.egglytics.domain.model.ReversalTargetCollection
import com.egglytics.domain.model.Sale
import com.egglytics.domain.model.SaleLine
import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class GetAvailableEggsUseCaseTest {
    @Test
    fun mixedSaleAndReversalsRespectOpeningAndDelivery() {
        val date = LocalDate.parse("2026-12-01")
        val now = Instant.EPOCH
        val first = Harvest("1", date, now, "op", emptyMap(), 2, coopId = "east", collected = 72)
        val second = first.copy(id = "2", coopId = "west", collected = 48, discarded = 0)
        val old = first.copy(id = "old", fechaOperativa = date.minusDays(1))
        val lines = listOf(
            SaleLine.create(EggClassification.AA, 2, 18000),
            SaleLine.create(EggClassification.A, 1, 16000),
        )
        val sale = Sale("s", date, now, "op", lines, 52000, DeliveryStatus.PENDING)
        val calc = GetAvailableEggsUseCase()
        val harvests = listOf(first, second, old)
        assertEquals(78L, calc(50, date, harvests, listOf(sale), emptyList()))
        val delivered = sale.copy(deliveryStatus = DeliveryStatus.DELIVERED, deliveredAt = now, deliveredBy = "op")
        assertEquals(78L, calc(50, date, harvests, listOf(delivered), emptyList()))
        val reversal = Reversal("r", date, now, "admin", ReversalTargetCollection.SALES, "s", "Error")
        assertEquals(168L, calc(50, date, harvests, listOf(sale), listOf(reversal)))
        assertEquals(-40L, calc(50, date, emptyList(), listOf(sale), emptyList()))
    }
}
