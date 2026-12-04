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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import com.egglytics.domain.model.SaleLine
import java.text.NumberFormat
import java.util.Locale
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.egglytics.data.repository.ObservedSale
import com.egglytics.data.repository.SessionState
import com.egglytics.domain.model.DeliveryStatus
import com.egglytics.domain.model.EggClassification
import com.egglytics.domain.model.OperationalDate
import com.egglytics.domain.model.Price
import com.egglytics.domain.usecase.GetActivePriceUseCase
import com.egglytics.domain.usecase.ActivePriceResult
import com.egglytics.domain.usecase.SaleReversalEligibility
import com.egglytics.ui.components.SyncStatusBadge
import com.egglytics.ui.components.VoidReasonDialog

@Composable
internal fun SaleRoute(
    session: SessionState.Authenticated,
    saleViewModel: SaleViewModel,
    available: Long?,
    receivables: Boolean,
    catalog: List<Price>,
    configurePayments: () -> Unit,
    onBack: () -> Unit,
) {
    val saleUi by saleViewModel.uiState.collectAsStateWithLifecycle()
    val activePrices = remember(catalog, saleUi.form.saleDateInput) {
        val date = runCatching { OperationalDate.parse(saleUi.form.saleDateInput.trim()) }.getOrNull()
        if (date == null) emptyMap() else EggClassification.entries.associateWith {
            GetActivePriceUseCase()(catalog, it, date)
        }
    }
    SaleScreen(
        businessName = session.business.name,
        currency = session.business.currency,
        activePrices = activePrices,
        available = available,
        configurePayments = configurePayments.takeIf { session.member.role == com.egglytics.domain.model.MemberRole.ADMIN },
        state = saleUi,
        onBack = onBack,
        onSaleClassificationChange = saleViewModel::onSaleClassificationChange,
        onPaymentMethodSelect = saleViewModel::onPaymentMethodSelect,
        onSaleBucketsChange = saleViewModel::onSaleBucketsChange,
        onSaleDateChange = saleViewModel::onSaleDateChange,
        onCustomerNameChange = saleViewModel::onCustomerNameChange,
        onSaleNoteChange = saleViewModel::onSaleNoteChange,
        onSubmitSale = {
            saleViewModel.submitSale(session, activePrices)
        },
        receivables = receivables,
        onCredit = saleViewModel::selectCredit,
        onCollect = saleViewModel::collect,
        onCorrect = saleViewModel::correct,
        onLegacyDelivery = saleViewModel::markSaleDelivered,
        onVoidSale = { item, reason ->
            saleViewModel.voidSale(session, item, reason)
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SaleScreen(
    businessName: String,
    configurePayments: (() -> Unit)?,
    available: Long?,
    currency: String,
    activePrices: Map<EggClassification, ActivePriceResult>,
    state: SaleUiState,
    onBack: () -> Unit,
    onSaleClassificationChange: (EggClassification) -> Unit,
    onPaymentMethodSelect: (String) -> Unit,
    onSaleBucketsChange: (String) -> Unit,
    onSaleDateChange: (String) -> Unit,
    onCustomerNameChange: (String) -> Unit,
    onSaleNoteChange: (String) -> Unit,
    onSubmitSale: () -> Unit,
    receivables: Boolean,
    onCredit: (Boolean) -> Unit,
    onCollect: (com.egglytics.domain.model.Sale, String, String) -> Unit,
    onCorrect: (com.egglytics.domain.model.Sale, String, String) -> Unit,
    onLegacyDelivery: (String) -> Unit,
    onVoidSale: (ObservedSale, String) -> Unit,
) {
    val form = state.form
    val numbers = remember { NumberFormat.getIntegerInstance(Locale.forLanguageTag("es-CO")) }
    val price = (activePrices[form.saleClassification] as? ActivePriceResult.Found)?.price?.pricePerBucket
    val count = form.saleBucketsInput.trim().toLongOrNull()
    val eggs = count?.takeIf { it > 0 && it <= Long.MAX_VALUE / SaleLine.EGGS_PER_BUCKET }
        ?.times(SaleLine.EGGS_PER_BUCKET)
    val preview = runCatching { form.pricedLines(activePrices) }
    val lines = preview.getOrDefault(emptyList())
    val total = runCatching { lines.takeIf { it.isNotEmpty() }?.fold(0L) { sum, line -> Math.addExact(sum, line.subtotal) } }.getOrNull()
    val method = state.paymentMethods.find { it.id == form.selectedMethodId }
    var history by rememberSaveable { mutableStateOf(receivables) }
    var onlyCredit by rememberSaveable { mutableStateOf(receivables) }
    var collecting by remember { mutableStateOf<ObservedSale?>(null) }
    var correcting by remember { mutableStateOf<ObservedSale?>(null) }
    correcting?.let { item ->
        var customer by rememberSaveable(item.sale.id) { mutableStateOf(item.sale.customerName.orEmpty()) }
        var reason by rememberSaveable(item.sale.id) { mutableStateOf("") }
        AlertDialog(onDismissRequest = { correcting = null }, title = { Text("Corregir venta a fiada") },
            text = { Column {
                Text("Se descontará el cobro original de ${numbers.format(item.sale.total)} $currency. Si ya cerraste esa fecha, revisa la diferencia en caja.")
                OutlinedTextField(customer, { customer = it }, label = { Text("Cliente") })
                OutlinedTextField(reason, { reason = it }, label = { Text("Motivo de la corrección") })
            } }, confirmButton = { TextButton(enabled = customer.isNotBlank() && reason.isNotBlank(), onClick = {
                onCorrect(item.sale, customer, reason); correcting = null
            }) { Text("Corregir") } }, dismissButton = { TextButton(onClick = { correcting = null }) { Text("Cancelar") } })
    }
    collecting?.let { target ->
        var date by rememberSaveable(target.sale.id) { mutableStateOf(java.time.LocalDate.now(OperationalDate.BOGOTA_ZONE).toString()) }
        var selected by rememberSaveable(target.sale.id) { mutableStateOf(state.paymentMethods.firstOrNull()?.id) }
        AlertDialog(onDismissRequest = { collecting = null }, title = { Text("Registrar cobro") },
            text = { Column {
                Text("${target.sale.customerName} · ${numbers.format(target.sale.total)} $currency")
                CalendarField("Fecha del cobro", date, { date = it })
                FlowRow { state.paymentMethods.forEach { m ->
                    FilterChip(selected == m.id, { selected = m.id }, { Text(m.name) })
                } }
                if (state.paymentMethods.isEmpty()) Text("Activa un medio de pago en Configuración.")
            } }, confirmButton = { TextButton(enabled = state.paymentMethods.any { it.id == selected },
                onClick = { selected?.let { onCollect(target.sale, it, date) }; collecting = null }) { Text("Confirmar cobro") } },
            dismissButton = { TextButton(onClick = { collecting = null }) { Text("Cancelar") } })
    }
    var saleToVoid by remember { mutableStateOf<ObservedSale?>(null) }

    saleToVoid?.let { target ->
        VoidReasonDialog(
            title = "Anular venta",
            description = "Se anulará la venta y cualquier cobro vinculado por un total de ${numbers.format(target.sale.total)} $currency.",
            onDismiss = { saleToVoid = null },
            onConfirm = { reason ->
                saleToVoid = null
                onVoidSale(target, reason)
            },
        )
    }
    Scaffold(containerColor = egglyticsColors.background) { insets ->
        Column(Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets).imePadding()) {
            ModuleHeader("Ventas", businessName, onBack)
            TabRow(selectedTabIndex = if (history) 1 else 0, containerColor = egglyticsColors.background) {
                Tab(selected = !history, onClick = { history = false }, text = { Text("Nueva venta") })
                Tab(selected = history, onClick = { history = true }, text = { Text("Historial (${state.sales.size})") })
            }
            if (history) {
                LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    state.salesError?.let { item { Text(it, color = egglyticsColors.error) } }
                    if (state.sales.isEmpty() && state.salesError == null) {
                        item {
                            Surface(modifier = Modifier.fillMaxWidth(), shape = panelShape) {
                                Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Text("Sin ventas registradas", style = MaterialTheme.typography.titleMedium)
                                    Button(onClick = { history = false }) { Text("Registrar primera venta") }
                                }
                            }
                        }
                    }
                    item { FilterChip(onlyCredit, { onlyCredit = !onlyCredit }, { Text("Por cobrar") }) }
                    val visible = state.sales.filter { !onlyCredit || (state.balancesAvailable && it.sale.paymentTerms == "credit" &&
                        it.sale.id !in state.reversedSaleReasons && (state.paidAmountBySaleId[it.sale.id] ?: 0L) < it.sale.total) }
                    if (onlyCredit && visible.isEmpty() && state.balancesAvailable) item { Text("Sin ventas por cobrar") }
                    items(visible, key = { it.sale.id }) { item ->
                        val voidReason = state.reversedSaleReasons[item.sale.id]
                        SaleRowCard(
                            observed = item,
                            paidAmount = state.paidAmountBySaleId[item.sale.id] ?: 0L,
                            pendingCollection = item.sale.id in state.pendingCollections,
                            balancesAvailable = state.balancesAvailable,
                            paymentMethods = state.paymentMethodsBySaleId[item.sale.id].orEmpty(),
                            currency = currency,
                            numbers = numbers,
                            voidReason = voidReason,
                            canVoid = state.canVoid && voidReason == null,
                            eligibility = state.saleReversalEligibility[item.sale.id],
                            isVoiding = item.sale.id in state.voidingSaleIds,
                            onCollect = { collecting = item },
                            onCorrect = { correcting = item },
                            onLegacyDelivery = { onLegacyDelivery(item.sale.id) },
                            onVoidClick = { saleToVoid = item },
                        )
                    }
                }
            } else {
                LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    item {
                        CalendarField("Fecha de venta", form.saleDateInput, onSaleDateChange, enabled = !form.isSubmitting)
                    }
                    item {
                        SectionPanel("Cubetas por clasificación") {
                            Text("Selecciona cada clasificación para indicar sus cubetas.", style = MaterialTheme.typography.bodySmall)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                EggClassification.entries.forEach { classification ->
                                    FilterChip(selected = form.saleClassification == classification,
                                        onClick = { onSaleClassificationChange(classification) },
                                        enabled = !form.isSubmitting, label = { Text(form.quantities[classification]?.takeIf { it.isNotBlank() && it != "0" }?.let { "${classification.name} · $it" } ?: classification.name) })
                                }
                            }
                            Text(price?.let { "${numbers.format(it)} $currency por cubeta" }
                                ?: "Sin precio vigente para ${form.saleClassification.name}",
                                color = if (price == null) egglyticsColors.error else egglyticsColors.primary)
                            HorizontalDivider()
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(shape = fieldShape, value = form.saleBucketsInput, onValueChange = onSaleBucketsChange,
                                    label = { Text("Cubetas") }, singleLine = true, enabled = !form.isSubmitting,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                                val stepCount = if (form.saleBucketsInput.isBlank()) 0L else count
                                IconButton(onClick = { stepCount?.let { onSaleBucketsChange((it - 1).toString()) } },
                                    enabled = !form.isSubmitting && stepCount != null && stepCount > 0,
                                    modifier = Modifier.semantics { contentDescription = "Restar una cubeta" }) { Text("−") }
                                IconButton(onClick = { stepCount?.let { onSaleBucketsChange((it + 1).toString()) } },
                                    enabled = !form.isSubmitting && stepCount != null && stepCount in 0 until Long.MAX_VALUE,
                                    modifier = Modifier.semantics { contentDescription = "Sumar una cubeta" }) { Text("+") }
                            }
                            Text(eggs?.let { "${numbers.format(it)} huevos" } ?: "1 cubeta = ${SaleLine.EGGS_PER_BUCKET} huevos",
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    item {
                        SectionPanel("Forma de pago") {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(!form.credit, { onCredit(false) }, { Text("De contado") }, enabled = !form.isSubmitting)
                                FilterChip(form.credit, { onCredit(true) }, { Text("Fiada") }, enabled = !form.isSubmitting)
                            }
                            if (!form.credit && state.paymentMethods.isEmpty()) {
                                Text("Administración debe activar un medio de pago.", color = egglyticsColors.error)
                                configurePayments?.let { TextButton(onClick = it) { Text("Configurar medios de pago") } }
                            }
                            if (!form.credit) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                state.paymentMethods.forEach { option ->
                                    FilterChip(selected = option.id == form.selectedMethodId, enabled = !form.isSubmitting,
                                        onClick = { onPaymentMethodSelect(option.id) }, label = { Text(option.name) })
                                }
                            }
                            OutlinedTextField(value = form.customerName, onValueChange = onCustomerNameChange,
                                label = { Text(if (form.credit) "Cliente del fiado" else "Comprador (opcional)") }, singleLine = true, enabled = !form.isSubmitting,
                                shape = fieldShape, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(shape = fieldShape, value = form.saleNoteInput, onValueChange = onSaleNoteChange,
                                label = { Text("Nota de venta (opcional)") }, enabled = !form.isSubmitting,
                                modifier = Modifier.fillMaxWidth())
                        }
                    }
                    item {
                        Surface(color = egglyticsColors.secondaryContainer, shape = panelShape) {
                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Total a cobrar", style = MaterialTheme.typography.titleMedium)
                                Text(total?.let { "${numbers.format(it)} $currency" } ?: "—",
                                    style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                                val soldEggs = lines.sumOf { it.eggs.toBigInteger() }
                                Text("Huevos de esta venta: $soldEggs · Disponibles: ${available ?: "sin saldo"}")
                                if (available != null && soldEggs > available.toBigInteger()) Text("Esta venta supera las existencias disponibles.", color = egglyticsColors.error)
                                lines.forEach { line ->
                                    Text("${line.classification} · ${line.buckets} × ${numbers.format(line.unitPrice)} = ${numbers.format(line.subtotal)} $currency")
                                }
                                if (form.credit) Text("Este importe quedará por cobrar.")
                                else if (method != null) Text("Cobro completo por ${method.name}",
                                    style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    item {
                        if (preview.isFailure || (lines.isNotEmpty() && total == null)) {
                            val problem = preview.exceptionOrNull()
                            Text(if (problem is IllegalArgumentException) problem.message.orEmpty() else "La cantidad excede el límite de la venta.", color = egglyticsColors.error)
                        }
                        form.saleError?.let { Text(it, color = egglyticsColors.error) }
                        state.salesError?.let { Text(it, color = egglyticsColors.error) }
                        Button(onClick = onSubmitSale, enabled = !form.isSubmitting && (if (form.credit) form.customerName.isNotBlank() else method != null) && total != null,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = panelShape) {
                            Text(if (form.isSubmitting) "Guardando…" else "Guardar venta")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SaleRowCard(
    observed: ObservedSale,
    paidAmount: Long,
    pendingCollection: Boolean,
    balancesAvailable: Boolean,
    paymentMethods: List<String>,
    numbers: NumberFormat,
    currency: String,
    voidReason: String?,
    canVoid: Boolean,
    eligibility: SaleReversalEligibility?,
    isVoiding: Boolean,
    onCollect: () -> Unit,
    onCorrect: () -> Unit,
    onLegacyDelivery: () -> Unit,
    onVoidClick: () -> Unit,
) {
    val sale = observed.sale
    val deliveryText = when {
        voidReason != null -> "Anulada"
        sale.deliveryStatus == DeliveryStatus.PENDING -> "Pendiente de entrega"
        else -> "Entregada"
    }
    val paymentText = when {
        !balancesAvailable -> "Saldo por verificar"
        voidReason != null -> "Cobro anulado"
        paidAmount > 0L -> listOf("Pagado: ${numbers.format(paidAmount)} $currency")
            .plus(paymentMethods).joinToString(" · ")
        else -> "Sin pago registrado"
    }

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
                Text(
                    text = OperationalDate.format(sale.fechaOperativa),
                    style = MaterialTheme.typography.titleSmall,
                )
                Row {
                    Text("Sincronización · ", style = MaterialTheme.typography.bodySmall)
                    SyncStatusBadge(isPendingWrite = observed.isPendingWrite || pendingCollection)
                }
            }
            Text("${numbers.format(sale.total)} $currency", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            sale.customerName?.let { Text("Comprador: $it") }
            sale.lines.forEach { line ->
                Text("${line.classification.name} · ${numbers.format(line.buckets)} cubetas · ${numbers.format(line.eggs)} huevos")
            }
            val status = when {
                voidReason != null -> "Anulada"
                sale.paymentTerms == null -> "Entrega: $deliveryText"
                !balancesAvailable -> "Consultando cobros"
                pendingCollection -> "Cobro pendiente de sincronización"
                sale.paymentTerms == "credit" && paidAmount < sale.total ->
                    "Fiada · Por cobrar: ${numbers.format(sale.total - paidAmount)} $currency"
                else -> "Pagada"
            }
            Text(status, style = MaterialTheme.typography.bodyMedium)
            Text(
                text = paymentText,
                style = MaterialTheme.typography.bodySmall,
            )
            if (!sale.note.isNullOrBlank()) {
                Text(
                    text = sale.note.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            if (voidReason != null) {
                Text(
                    text = "Anulada · Motivo: $voidReason",
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                )
            } else {
                if (balancesAvailable && sale.paymentTerms == "credit" && paidAmount == 0L) {
                    Button(
                        onClick = onCollect,
                        enabled = !observed.isPendingWrite,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Registrar cobro")
                    }
                }
                if (sale.paymentTerms == null && sale.deliveryStatus == DeliveryStatus.PENDING) {
                    OutlinedButton(
                        onClick = onLegacyDelivery,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Completar entrega anterior")
                    }
                }
                if (balancesAvailable && canVoid && sale.paymentTerms == "cash" && eligibility is SaleReversalEligibility.Allowed) {
                    TextButton(onClick = onCorrect) { Text("Corregir a fiada") }
                }
                if (balancesAvailable && canVoid) {
                    when (eligibility) {
                        is SaleReversalEligibility.Allowed -> {
                            OutlinedButton(
                                onClick = onVoidClick,
                                enabled = !isVoiding,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(if (isVoiding) "Anulando..." else "Anular venta")
                            }
                        }

                        is SaleReversalEligibility.Blocked -> {
                            OutlinedButton(
                                onClick = {},
                                enabled = false,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Anular venta (bloqueado)")
                            }
                            Text(
                                text = eligibility.reason,
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }

                        null -> Unit
                    }
                }
            }
        }
    }
}
