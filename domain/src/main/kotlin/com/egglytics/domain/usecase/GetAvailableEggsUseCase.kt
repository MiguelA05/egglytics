package com.egglytics.domain.usecase

import com.egglytics.domain.model.Harvest
import com.egglytics.domain.model.Reversal
import com.egglytics.domain.model.ReversalTargetCollection
import com.egglytics.domain.model.Sale
import java.time.LocalDate

/** The opening is the stock before the first movement on the cutover day. */
class GetAvailableEggsUseCase {
    operator fun invoke(
        opening: Long,
        cutover: LocalDate,
        harvests: List<Harvest>,
        sales: List<Sale>,
        reversals: List<Reversal>,
    ): Long {
        require(opening >= 0)
        val reversed = reversals.map { it.targetCollection to it.targetId }.toSet()
        var balance = opening
        for (harvest in harvests) {
            if (harvest.fechaOperativa >= cutover && (ReversalTargetCollection.HARVESTS to harvest.id) !in reversed) {
                balance = Math.addExact(balance, harvest.usableEggs)
            }
        }
        for (sale in sales) {
            if (sale.fechaOperativa >= cutover && (ReversalTargetCollection.SALES to sale.id) !in reversed) {
                for (line in sale.lines) balance = Math.subtractExact(balance, line.eggs)
            }
        }
        return balance
    }
}
