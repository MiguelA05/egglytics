package com.egglytics.domain.usecase

import com.egglytics.domain.model.DeliveryStatus
import com.egglytics.domain.model.Harvest
import com.egglytics.domain.model.Payment
import com.egglytics.domain.model.PaymentType
import com.egglytics.domain.model.Reversal
import com.egglytics.domain.model.ReversalTargetCollection
import com.egglytics.domain.model.Sale
import java.time.LocalDate

data class DailySummary(
    val operationalDate: LocalDate,
    val gradedEggs: Long = 0L,
    val discardedEggs: Long = 0L,
    val totalSold: Long = 0L,
    val totalCollected: Long = 0L,
    val creditBuckets: Long = 0L,
    val receivable: Long = 0L,
    val pendingDeliveryBuckets: Long = 0L,
)

class GetDailySummaryUseCase {
    operator fun invoke(
        operationalDate: LocalDate,
        harvests: List<Harvest>,
        sales: List<Sale>,
        payments: List<Payment>,
        reversals: List<Reversal> = emptyList(),
    ): DailySummary {
        val reversedHarvestIds = reversals
            .asSequence()
            .filter { it.targetCollection == ReversalTargetCollection.HARVESTS }
            .map { it.targetId }
            .toSet()
        val reversedSaleIds = reversals
            .asSequence()
            .filter { it.targetCollection == ReversalTargetCollection.SALES }
            .map { it.targetId }
            .toSet()
        val reversedPaymentIds = reversals
            .asSequence()
            .filter { it.targetCollection == ReversalTargetCollection.PAYMENTS }
            .map { it.targetId }
            .toSet()

        var gradedEggs = 0L
        var discardedEggs = 0L
        harvests.forEach { harvest ->
            if (harvest.id !in reversedHarvestIds && harvest.fechaOperativa == operationalDate) {
                gradedEggs += harvest.usableEggs
                discardedEggs += harvest.discarded
            }
        }

        var totalSold = 0L
        val outstanding = receivables(
            sales.filter { it.id !in reversedSaleIds },
            payments.filter { it.id !in reversedPaymentIds },
        )
        var pendingDeliveryBuckets = 0L
        sales.forEach { sale ->
            if (sale.id !in reversedSaleIds) {
                if (sale.fechaOperativa == operationalDate) {
                    totalSold += sale.total
                }
                if (sale.deliveryStatus == DeliveryStatus.PENDING) {
                    pendingDeliveryBuckets += sale.lines.sumOf { it.buckets }
                }
            }
        }

        val totalCollected = payments
            .asSequence()
            .filter {
                it.id !in reversedPaymentIds &&
                    it.fechaOperativa == operationalDate &&
                    it.type == PaymentType.PAYMENT
            }
            .sumOf { it.amount }

        return DailySummary(
            operationalDate = operationalDate,
            gradedEggs = gradedEggs,
            discardedEggs = discardedEggs,
            totalSold = totalSold,
            totalCollected = totalCollected,
            pendingDeliveryBuckets = pendingDeliveryBuckets,
            creditBuckets = outstanding.buckets,
            receivable = outstanding.amount,
        )
    }
}
