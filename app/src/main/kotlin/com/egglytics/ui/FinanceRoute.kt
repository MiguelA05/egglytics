package com.egglytics.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.activity.compose.LocalActivity
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import com.egglytics.R
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.egglytics.data.repository.*
import com.egglytics.domain.model.*
import dagger.hilt.android.lifecycle.HiltViewModel
import java.text.NumberFormat
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@HiltViewModel
internal class FinanceViewModel @Inject constructor(val repository: InvestmentRepository,
    val categories: ExpenseCategoryRepository, val methods: PaymentMethodRepository) : ViewModel()

internal fun pesos(n: Long): String = NumberFormat.getIntegerInstance(Locale.forLanguageTag("es-CO")).format(n) + " COP"

@Composable
internal fun FinanceSelect(label: String, value: String, choices: List<Pair<String,String>>, change: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, enabled = choices.isNotEmpty(), modifier = financeActionSize, shape = fieldShape) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.labelLarge, color = egglyticsColors.onSurfaceVariant)
                Text(choices.find { it.first == value }?.second ?: if (choices.isEmpty()) "Sin opciones disponibles" else "Seleccionar",
                    style = MaterialTheme.typography.titleMedium, color = egglyticsColors.onSurface)
            }
            Icon(painterResource(R.drawable.ic_account_chevron), null, Modifier.rotate(if (open) -90f else 90f))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, modifier = Modifier.heightIn(max = 340.dp)) {
            choices.forEach { (id, text) -> DropdownMenuItem(text = { Text(text) }, onClick = { change(id); open = false }) }
        }
    }
}

@Composable
internal fun FinanceMonthField(label: String, value: YearMonth, last: YearMonth, enabled: Boolean,
    change: (YearMonth) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    var year by rememberSaveable { mutableIntStateOf(value.year) }
    val locale = remember { Locale.forLanguageTag("es-CO") }
    fun monthName(month: java.time.Month) = month.getDisplayName(java.time.format.TextStyle.FULL, locale)
    OutlinedButton(modifier = Modifier.fillMaxWidth(), enabled = enabled, onClick = { year = value.year; open = true }) {
        Text(label + " · " + monthName(value.month) + " de " + value.year)
    }
    if (open) AlertDialog(onDismissRequest = { open = false }, title = { Text(label) }, text = {
        Column {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                TextButton(onClick = { year-- }, enabled = year > 1) { Text("Anterior") }
                Text(year.toString(), Modifier.weight(1f))
                TextButton(onClick = { year++ }, enabled = year < last.year) { Text("Siguiente") }
            }
            java.time.Month.values().toList().chunked(2).forEach { pair ->
                Row { pair.forEach { month ->
                    val candidate = YearMonth.of(year, month)
                    TextButton(modifier = Modifier.weight(1f), enabled = candidate <= last, onClick = {
                        change(candidate); open = false
                    }) { Text(monthName(month)) }
                } }
            }
        }
    }, confirmButton = { TextButton(onClick = { open = false }) { Text("Cerrar") } })
}

@Composable
internal fun FinanceRoute(page: String, session: SessionState.Authenticated, cash: CashUiState,
    start: (String) -> Unit, end: (String) -> Unit, back: () -> Unit, vm: FinanceViewModel = viewModel()) {
    val cutoff = session.business.startDate
    val window = LocalActivity.current?.window
    val view = LocalView.current
    DisposableEffect(window, view) {
        val bars = window?.let { WindowCompat.getInsetsController(it, view) }
        val previous = bars?.isAppearanceLightStatusBars ?: false
        bars?.isAppearanceLightStatusBars = true
        onDispose { bars?.isAppearanceLightStatusBars = previous }
    }
    var selected by financeDraft(session.uid, "lastNotebookMonth") { YearMonth.from(cutoff).minusMonths(1).toString() }
    val month = YearMonth.parse(selected)
    var revision by remember { mutableIntStateOf(0) }
    var headers by remember { mutableStateOf(emptyList<NotebookMonth>()) }
    var rows by remember { mutableStateOf(emptyList<NotebookEntry>()) }
    var catalog by remember { mutableStateOf(InvestmentCatalog(emptyList(),emptyList(),emptyList())) }
    var ready by remember(page, selected, revision) { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember(page, selected, revision, session.uid) { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val admin = session.member.role == MemberRole.ADMIN
    val generalReport = page == "Resumen general"
    val loading = error.isEmpty() && if (generalReport) {
        cash.error == null && cash.periodError == null && (!ready || cash.summary == null)
    } else !ready
    val editorState = rememberSaveableStateHolder()
    val repo = vm.repository
    LaunchedEffect(page, selected, revision, session.uid) {
        try {
            headers = repo.months()
            if (page == "Historial mensual" && admin) {
                rows = repo.entries(month)
                val before = headers.find { it.month == month }?.version
                require(repo.months().find { it.month == month }?.version == before) { "El mes cambió durante la consulta." }
            }
            if (page != "Historial mensual" && admin) {
                catalog = repo.catalog()
                if (page == "Resumen general") require(headers.toSet() == repo.months().toSet()) {
                    "El cuaderno cambió durante la consulta. Actualiza para conciliar los totales."
                }
            }
            ready = true
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { error = e.localizedMessage ?: "No se pudo consultar el servidor." }
    }
    val run: (suspend () -> Unit) -> Unit = { op ->
        if (!busy && ready) {
            busy = true
            error = ""
            scope.launch {
                try { op(); revision++ }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) { error = e.localizedMessage ?: "No se pudo confirmar el cambio." }
                finally { busy = false }
            }
        }
    }
    if (busy) AlertDialog(onDismissRequest = {}, title = { Text("Confirmando con el servidor") },
        text = { CircularProgressIndicator() }, confirmButton = {})
    Scaffold(containerColor = egglyticsColors.background, contentColor = egglyticsColors.onSurface) { insets ->
        Column(Modifier.fillMaxSize().padding(insets).imePadding()) {
            ModuleHeader(page, session.business.name, back)
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (error.isNotEmpty()) Text(error, color = egglyticsColors.error)
                if (generalReport) {
                    when {
                        loading -> FinanceSkeleton(page)
                        ready -> GeneralReport(headers, cutoff, cash, start, end, catalog.takeIf { admin })
                        error.isEmpty() -> Text(cash.error ?: cash.periodError.orEmpty(), color = egglyticsColors.error)
                    }
                } else if (admin && page == "Historial mensual") {
                    FinanceMonthField("Mes del cuaderno", month, YearMonth.from(cutoff).minusMonths(1), !busy) {
                        selected = it.toString(); error = ""
                    }
                    if (loading) FinanceSkeleton(page)
                    else if (ready) editorState.SaveableStateProvider("cuaderno/$selected") {
                        NotebookEditor(month, headers.find { it.month == month }, rows, repo, ready && !busy, run, vm,
                            session.uid + "/" + selected)
                    }
                } else if (admin) {
                    if (loading) FinanceSkeleton(page)
                    else if (ready) editorState.SaveableStateProvider("inversiones") {
                        InvestmentEditor(catalog, cutoff, repo, !busy, run, vm, session.uid + "/investment")
                    }
                }
            }
            Surface(color = egglyticsColors.surface) {
                Column {
                    HorizontalDivider()
                    OutlinedButton(
                        onClick = { error = ""; revision++ }, enabled = !busy && !loading,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).heightIn(min = 48.dp),
                        shape = fieldShape,
                    ) {
                        Icon(painterResource(R.drawable.ic_refresh), contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Actualizar datos")
                    }
                }
            }
        }
    }
}

@Composable
private fun GeneralReport(headers: List<NotebookMonth>, cutoff: LocalDate, cash: CashUiState,
    start: (String) -> Unit, end: (String) -> Unit, catalog: InvestmentCatalog?) {
    val today = LocalDate.now(OperationalDate.BOGOTA_ZONE)
    val summary = cash.summary
    if (summary != null) {
        BalanceHighlight("Dinero disponible hoy", pesos(summary.totalCashBalance))
        FinanceLine("Ventas pendientes de cobro hoy", pesos(summary.receivable))
        if (summary.balancesByMethod.isEmpty()) FinanceNotice("Aún no hay medios de pago registrados.")
        val missing = summary.balancesByMethod.filterNot { it.hasBase }
        if (missing.isNotEmpty()) FinanceNotice("Saldo calculado desde cero para " +
            missing.joinToString { it.method.name } + ". Falta apertura o conteo en esos medios.")
        if (cash.hasPendingSync) FinanceNotice("Saldo provisional · hay movimientos pendientes de sincronización.")
    }
    SectionPanel("Período del informe") {
    OutlinedButton(modifier = financeActionSize, shape = fieldShape, onClick = {
        start(headers.minOfOrNull { it.month.atDay(1) }?.toString() ?: cutoff.toString())
        end(today.toString())
    }) { Text("Desde el primer registro") }
    CalendarField("Desde", cash.periodStartInput, start)
    CalendarField("Hasta", cash.periodEndInput, end)
    }
    if (summary == null || cash.periodError != null) {
        Text(cash.periodError ?: cash.error ?: "Cargando movimientos…")
        return
    }
    val first = LocalDate.parse(cash.periodStartInput)
    val last = LocalDate.parse(cash.periodEndInput)
    val reviewed = headers.filter { it.reviewed && it.month.atDay(1) >= first && it.month.atEndOfMonth() <= last }
    val expectedMonths = if (first < cutoff) java.time.temporal.ChronoUnit.MONTHS.between(
        YearMonth.from(first),YearMonth.from(minOf(last,cutoff.minusDays(1)))).toInt() + 1 else 0
    val collections = reviewed.sumOf { it.totals.collected }
    val paid = reviewed.sumOf { it.totals.businessPaid }
    val unknown = reviewed.sumOf { it.totals.unknownPaid }
    val result = summary.resultSummary
    val operational = result.collected - result.refunded - result.operatingExpenses - result.feedPurchaseOutflows -
        result.withdrawn - result.invested
    SectionPanel("Flujo registrado del período") {
        Text(pesos(collections - paid + operational), style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold, color = egglyticsColors.primary)
        if (expectedMonths != reviewed.size || unknown > 0 || cash.hasPendingSync)
            FinanceNotice("Cifra parcial · revisa la cobertura, el origen de los pagos y la sincronización.")
        if (expectedMonths > 0) FinanceLine("Meses históricos revisados", "${reviewed.size} de $expectedMonths")
        Text("La apertura y los ajustes de conteo quedan fuera del flujo. Los meses parciales o pendientes de revisión se excluyen.")
    }
    if (expectedMonths > 0) SectionPanel("Cuaderno histórico") {
        FinanceLine("Cobros", pesos(collections))
        FinanceLine("Pagos del negocio", pesos(paid))
        HorizontalDivider()
        FinanceLine("Pagos personales", pesos(reviewed.sumOf { it.totals.personalPaid }))
        FinanceLine("Origen sin identificar", pesos(unknown))
        if (reviewed.isNotEmpty()) {
            HorizontalDivider()
            Text("Flujo por mes revisado", style = MaterialTheme.typography.titleSmall)
            reviewed.sortedBy { it.month }.forEach { FinanceLine(it.month.toString(), pesos(it.totals.flow)) }
        }
    }
    SectionPanel("Operación del período") {
        FinanceLine("Cobros", pesos(result.collected))
        HorizontalDivider()
        FinanceLine("Reintegros", pesos(result.refunded))
        FinanceLine("Gastos operativos", pesos(result.operatingExpenses))
        FinanceLine("Compras de alimento", pesos(result.feedPurchaseOutflows))
        FinanceLine("Inversiones pagadas por caja", pesos(result.invested))
        FinanceLine("Retiros", pesos(result.withdrawn))
    }
    SectionPanel("Recuperación personal") {
        Text("Sin determinar. Para medirla hacen falta aportes y devoluciones de capital identificados.")
    }
    if (catalog != null) SectionPanel("Inversión documentada en el período") {
        val keys = catalog.links.map { it.key }.toSet()
        val months = reviewed.map { it.month }.toSet()
        val assigned = catalog.sources.filter { it.key in keys && it.inReport(first, last, months) }
        FinanceLine("Costo de los lotes", pesos(assigned.sumOf { it.amount }))
        val cashAssigned = assigned.filter { it.funding == Funding.BUSINESS }.sumOf { it.amount }
        FinanceLine("Flujo antes de pagos asignados a lotes", pesos(collections - paid + operational + cashAssigned))
        Text("Se vuelven a sumar únicamente los pagos del negocio ya descontados en el flujo. La comparación depende de la cobertura y las asignaciones registradas.")
    }
}

@Composable
private fun NotebookEditor(month: YearMonth, header: NotebookMonth?, rows: List<NotebookEntry>, repo: InvestmentRepository,
    enabled: Boolean, run: (suspend () -> Unit) -> Unit, vm: FinanceViewModel, draft: String) {
    val categories by remember { vm.categories.observeActiveCategories() }.collectAsStateWithLifecycle(emptyList())
    var type by financeDraft(draft, "type") { "Venta cobrada" }
    val sale = type == "Venta cobrada"
    var label by financeDraft(draft, "label") { "" }
    var amount by financeDraft(draft, "amount") { "" }
    var buckets by financeDraft(draft, "buckets") { "" }
    var reference by financeDraft(draft, "reference") { "" }
    var payer by financeDraft(draft, "payer") { Funding.BUSINESS.name }
    val funding = Funding.valueOf(payer)
    var id by financeDraft(draft, "operation") { UUID.randomUUID().toString() }
    var action by rememberSaveable { mutableStateOf("") }
    var reason by rememberSaveable { mutableStateOf("") }
    val reviewed = header?.reviewed == true
    val totals = NotebookTotals.from(rows)
    val version = header?.version ?: 0
    var details by rememberSaveable { mutableStateOf(false) }
    var showRows by rememberSaveable { mutableStateOf(false) }
    if (enabled) {
        if (header == null) FinanceNotice("Mes sin cargar · todavía no hay un flujo registrado.")
        else BalanceHighlight("Flujo del mes · " + (if (reviewed) "Revisado" else "Borrador"), pesos(totals.flow))
        if (header != null) SectionPanel("Balance del cuaderno") {
            FinanceLine("Cubetas vendidas", totals.buckets.toString())
            FinanceLine("Cobrado", pesos(totals.collected))
            FinanceLine("Pagado por el negocio", pesos(totals.businessPaid))
            TextButton(onClick = { details = !details }) { Text(if (details) "Ocultar otros pagos" else "Ver otros pagos") }
            if (details) {
                FinanceLine("Pagado personalmente", pesos(totals.personalPaid))
                FinanceLine("Origen sin identificar", pesos(totals.unknownPaid))
            }
        }
        if (!reviewed) TabRow(selectedTabIndex = if (showRows) 1 else 0) {
            Tab(selected = !showRows, onClick = { showRows = false }, text = { Text("Registrar") })
            Tab(selected = showRows, onClick = { showRows = true }, text = { Text("Registros (${rows.size})") })
        }
    }
    if (!reviewed && !showRows) SectionPanel("Registrar en el cuaderno") {
        FinanceSelect("Registro", if (sale) "Venta cobrada" else "Gasto pagado",
            listOf("Venta cobrada","Gasto pagado").map { it to it }) { type = it; label = "" }
        if (!sale) {
            FinanceSelect("Categoría del catálogo", label, categories.map { it.name to it.name }) { label = it }
            FinanceSelect("Pagado por", funding.name, Funding.entries.map { it.name to it.label }) { payer = it }
        }
        CaptureField(if (sale) "Cliente" else "Categoría según cuaderno",label,{ label = it })
        if (sale) CaptureField("Cubetas",buckets,{ buckets = it },numeric = true)
        CaptureField("Total pagado (COP)",amount,{ amount = it },numeric = true)
        CaptureField("Página y renglón (opcional)",reference,{ reference = it })
        val duplicate = rows.any { it.voidReason.isEmpty() && it.sale == sale && it.label.equals(label.trim(),true) &&
            it.amount == amount.toLongOrNull() && (!sale || it.buckets == buckets.toLongOrNull()) }
        if (duplicate) FinanceNotice("Existe una fila similar. Comprueba el renglón antes de registrar otra.")
        Button(modifier = financeActionSize, shape = fieldShape, enabled = enabled && label.isNotBlank() && amount.toLongOrNull() in 1L..999_999_999_999L &&
            (!sale || buckets.toLongOrNull() in 1L..99_999_999L), onClick = {
            run {
                val row = NotebookEntry(id, month,sale,label.trim(),amount.toLong(),if (sale) buckets.toLong() else 0,
                    if (sale) Funding.BUSINESS else funding,reference.trim())
                require(reference.isBlank() || rows.none { it.id != id && it.voidReason.isEmpty() && it.reference.equals(reference.trim(),true) }) {
                    "Ese renglón ya está registrado."
                }
                repo.saveRow(row,version,rows)
                id = UUID.randomUUID().toString(); label = ""; amount = ""; buckets = ""; reference = ""
            }
        }) { Text("Guardar registro") }
    }
    if (enabled && (reviewed || showRows)) {
        if (rows.isEmpty()) FinanceNotice("Este mes aún no tiene registros.")
        rows.forEach { row -> SectionPanel(row.label) {
            FinanceLine(if (row.sale) "Venta cobrada" else "Gasto pagado", pesos(row.amount))
            if (row.sale) FinanceLine("Cubetas", row.buckets.toString()) else FinanceLine("Pagado por", row.funding.label)
            if (row.reference.isNotEmpty()) Text("Referencia · " + row.reference)
            if (row.voidReason.isNotEmpty()) FinanceNotice("Anulado · " + row.voidReason)
            else if (!reviewed) TextButton(onClick = { action = row.id; reason = "" }) { Text("Anular por error", color = egglyticsColors.error) }
        } }
        OutlinedButton(modifier = financeActionSize, shape = fieldShape, onClick = { action = "review"; reason = "" }) {
            Text(if (reviewed) "Reabrir mes" else "Revisar y confirmar mes")
        }
    }
    if (action.isNotEmpty()) AlertDialog(onDismissRequest = { action = "" },
        title = { Text(if (action == "review") if (reviewed) "Reabrir el mes" else "Confirmar revisión" else "Anular registro") },
        text = { Column {
            if (action == "review" && !reviewed) Text("Confirma que cobros y pagos corresponden a este mes y que cotejaste las filas con el cuaderno. Un mes vacío se registrará con cero movimientos.")
            CaptureField("Motivo o referencia de revisión", reason,{ reason = it })
        } },
        dismissButton = { TextButton(onClick = { action = "" }) { Text("Cancelar") } },
        confirmButton = { Button(enabled = enabled && reason.isNotBlank(),onClick = { run {
            if (action == "review") repo.review(month,version,!reviewed,reason.trim(),totals)
            else repo.saveRow(rows.first { it.id == action }.copy(voidReason = reason.trim()),version,rows)
            action = ""
        } }) { Text("Confirmar") } })
}
