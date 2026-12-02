package com.egglytics.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import com.egglytics.R
import com.egglytics.domain.model.SaleLine
import java.math.BigInteger
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.egglytics.data.repository.ObservedHarvest
import com.egglytics.data.repository.SessionState
import com.egglytics.domain.model.EggClassification
import com.egglytics.domain.model.OperationalDate
import com.egglytics.ui.components.SyncStatusBadge
import com.egglytics.ui.components.VoidReasonDialog

@Composable
internal fun HarvestRoute(
    session: SessionState.Authenticated,
    harvestViewModel: HarvestViewModel,
    stock: EggStockState,
    repository: com.egglytics.data.repository.EggStockRepository,
    onBack: () -> Unit,
) {
    val harvestUi by harvestViewModel.uiState.collectAsStateWithLifecycle()
    HarvestScreen(
        businessName = session.business.name,
        state = harvestUi,
        onBack = onBack,
        register = { manage -> CoopRegister(session, stock, repository, harvestUi, harvestViewModel::onHarvestDateChange, manage) },
        onVoidHarvest = { item, reason ->
            harvestViewModel.voidHarvest(session, item, reason)
        },
    )
}

@Composable
fun HarvestScreen(
    businessName: String,
    state: HarvestUiState,
    onBack: () -> Unit,
    register: @Composable (Boolean) -> Unit,
    onVoidHarvest: (ObservedHarvest, String) -> Unit,
) {
    var harvestToVoid by remember { mutableStateOf<ObservedHarvest?>(null) }

    var page by rememberSaveable { mutableStateOf("Registro") }
    val pages = if (state.canVoid) listOf("Registro", "Galpones y apertura", "Historial") else listOf("Registro", "Historial")
    val selected = page.takeIf { it in pages } ?: "Registro"
    val target = harvestToVoid
    if (target != null) {
        VoidReasonDialog(
            title = "Anular recolección",
            description = "Se registrará un reverso para la recolección del ${OperationalDate.format(target.harvest.fechaOperativa)}.",
            onDismiss = { harvestToVoid = null },
            onConfirm = { reason ->
                harvestToVoid = null
                onVoidHarvest(target, reason)
            },
        )
    }
    Scaffold(containerColor = egglyticsColors.background) { insets ->
        Column(Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets).imePadding()) {
            ModuleHeader("Recolección", businessName, onBack)
            TabRow(selectedTabIndex = pages.indexOf(selected), containerColor = egglyticsColors.background) {
                pages.forEach { tab ->
                    Tab(selected = selected == tab, onClick = { page = tab },
                        text = { Text(if (tab == "Historial") "Historial (${state.harvests.size})" else tab) })
                }
            }
            if (selected == "Historial") {
                LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    state.harvestsError?.let { item { Text(it, color = egglyticsColors.error) } }
                    if (state.harvests.isEmpty() && state.harvestsError == null) {
                        item {
                            Surface(shape = panelShape, modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Icon(painterResource(R.drawable.login_egg), null, tint = egglyticsColors.primary)
                                    Text("Sin recolecciones registradas", style = MaterialTheme.typography.titleMedium)
                                    Button(onClick = { page = "Registro" }) { Text("Registrar primera recolección") }
                                }
                            }
                        }
                    }
                    items(state.harvests, key = { it.harvest.id }) { item ->
                        val reason = state.reversedHarvestReasons[item.harvest.id]
                        HarvestRowCard(item, reason, state.canVoid && !item.isPendingWrite && reason == null,
                            item.harvest.id in state.voidingHarvestIds, onVoidClick = { harvestToVoid = item })
                    }
                }
            } else {
                register(selected == "Galpones y apertura")
            }
        }
    }
}

internal data class GradedEggSummary(val fullBuckets: BigInteger, val looseEggs: Long) {
    val total = fullBuckets * SaleLine.EGGS_PER_BUCKET.toBigInteger() + looseEggs.toBigInteger()
}

internal fun summarizeGradedEggs(inputs: Map<EggClassification, String>): GradedEggSummary? {
    var fullBuckets = BigInteger.ZERO
    var looseEggs = 0L
    for (raw in inputs.values) {
        if (raw.isBlank()) continue
        val count = raw.trim().toLongOrNull()?.takeIf { it >= 0 } ?: return null
        fullBuckets += (count / SaleLine.EGGS_PER_BUCKET).toBigInteger()
        looseEggs += count % SaleLine.EGGS_PER_BUCKET
    }
    return GradedEggSummary(fullBuckets, looseEggs)
}

@Composable
private fun QuantityField(label: String, value: String, onChange: (String) -> Unit) {
    val count = if (value.isBlank()) 0L else value.trim().toLongOrNull()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedTextField(
            value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.weight(1f), shape = fieldShape,
        )
        IconButton(enabled = count != null && count > 0, onClick = { count?.let { onChange((it - 1).toString()) } },
            modifier = Modifier.semantics { contentDescription = "Restar un huevo: $label" }) { Text("−") }
        IconButton(enabled = count != null && count in 0 until Long.MAX_VALUE, onClick = { count?.let { onChange((it + 1).toString()) } },
            modifier = Modifier.semantics { contentDescription = "Sumar un huevo: $label" }) { Text("+") }
    }
}

@Composable
private fun HarvestRowCard(
    observed: ObservedHarvest,
    voidReason: String?,
    canVoid: Boolean,
    isVoiding: Boolean,
    onVoidClick: () -> Unit,
) {
    val harvest = observed.harvest
    val summary = EggClassification.entries
        .mapNotNull { cls -> harvest.graded[cls]?.takeIf { it > 0L }?.let { "${cls.name}: $it" } }
        .joinToString(" · ")
        .ifEmpty { "Aptos: 0" }

    Surface(modifier = Modifier.fillMaxWidth(), shape = panelShape) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                val dateLabel = OperationalDate.format(harvest.fechaOperativa)
                Text(
                    text = if (voidReason != null) "$dateLabel · Anulada" else dateLabel,
                    style = MaterialTheme.typography.titleSmall,
                )
                SyncStatusBadge(isPendingWrite = observed.isPendingWrite)
            }
            Text(
                text = (harvest.collected?.let { "${harvest.coopName ?: harvest.coopId} · $it recolectados" } ?: summary) + " · Descartados: ${harvest.discarded}",
                style = MaterialTheme.typography.bodyMedium,
            )
            if (!harvest.note.isNullOrBlank()) {
                Text(
                    text = harvest.note.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (voidReason != null) {
                Text(
                    text = "Anulada · Motivo: $voidReason",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            } else if (canVoid) {
                OutlinedButton(
                    onClick = onVoidClick,
                    enabled = !isVoiding,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (isVoiding) "Anulando..." else "Anular recolección")
                }
            }
        }
    }
}
