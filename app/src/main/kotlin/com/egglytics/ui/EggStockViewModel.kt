package com.egglytics.ui

import androidx.lifecycle.ViewModel
import com.egglytics.data.repository.*
import com.egglytics.domain.usecase.GetAvailableEggsUseCase
import com.egglytics.domain.model.EggClassification
import com.egglytics.domain.model.OperationalDate
import com.egglytics.domain.model.ReversalTargetCollection
import java.time.Clock
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import javax.inject.Inject

data class EggStockState(val coops: List<Coop> = emptyList(), val opening: EggOpening? = null,
    val available: Long? = null, val ready: Boolean = false, val error: String? = null,
    val soldToday: Map<EggClassification, Long> = emptyMap())

@HiltViewModel
class EggStockViewModel @Inject constructor(
    val repository: EggStockRepository, harvests: HarvestRepository, sales: SaleRepository, reversals: ReversalRepository,
    clock: Clock,
) : ViewModel() {
    val stock = combine(repository.observeCoops(), repository.observeOpening(), harvests.observeHarvests(),
        sales.observeSales(), reversals.observeReversals()) { coops, opening, collections, orders, voids ->
        val available = opening?.let { GetAvailableEggsUseCase()(it.quantity, it.date,
            collections.map { row -> row.harvest }, orders.map { row -> row.sale }, voids.map { row -> row.reversal }) }
        val reversed = voids.filter { it.reversal.targetCollection == ReversalTargetCollection.SALES }.map { it.reversal.targetId }.toSet()
        val today = OperationalDate.today(clock)
        val sold = orders.filter { it.sale.fechaOperativa == today && it.sale.id !in reversed }
            .flatMap { it.sale.lines }.groupBy { it.classification }.mapValues { (_, lines) -> lines.sumOf { it.eggs } }
        EggStockState(coops, opening, available, ready = true, soldToday = sold)
    }.catch { emit(EggStockState(error = "No se pudo consultar el inventario de huevos.")) }
}
