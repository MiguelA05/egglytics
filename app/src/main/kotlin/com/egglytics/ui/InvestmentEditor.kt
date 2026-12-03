package com.egglytics.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.egglytics.data.repository.InvestmentCatalog
import com.egglytics.data.repository.InvestmentRepository
import com.egglytics.data.repository.SHARED_INVESTMENT
import com.egglytics.domain.model.*
import java.time.LocalDate
import java.time.YearMonth
import java.util.UUID

@Composable
internal fun InvestmentEditor(catalog: InvestmentCatalog, cutoff: LocalDate, repo: InvestmentRepository,
    enabled: Boolean, run: (suspend () -> Unit) -> Unit, vm: FinanceViewModel, draft: String) {
    val today = LocalDate.now(OperationalDate.BOGOTA_ZONE)
    var selected by financeDraft(draft, "selected") { "" }
    var mode by financeDraft(draft, "mode") { "" }
    var lotName by financeDraft(draft, "lotName") { "" }
    var coop by financeDraft(draft, "coop") { "" }
    var date by financeDraft(draft, "date") { today.toString() }
    var key by financeDraft(draft, "key") { "" }
    var concept by financeDraft(draft, "concept") { "" }
    var amount by financeDraft(draft, "amount") { "" }
    var payer by financeDraft(draft, "payer") { Funding.BUSINESS.name }
    var method by financeDraft(draft, "method") { "" }
    var opId by financeDraft(draft, "opId") { UUID.randomUUID().toString() }
    val funding = Funding.valueOf(payer)
    var reason by rememberSaveable { mutableStateOf("") }
    var correction by rememberSaveable { mutableStateOf("") }
    val methods by remember { vm.methods.observeActivePaymentMethods() }.collectAsStateWithLifecycle(emptyList())
    val lot = catalog.lots.find { it.id == selected }
    fun begin(next: String) {
        mode = next; opId = UUID.randomUUID().toString(); concept = ""; amount = ""; key = ""
        lotName = ""; coop = ""; date = today.toString()
    }
    val assigned = catalog.links.map { it.key }.toSet()
    val allAssigned = catalog.sources.filter { it.key in assigned }
    if (enabled) {
        BalanceHighlight("Inversión documentada", pesos(allAssigned.sumOf { it.amount }))
        SectionPanel("Origen del dinero") {
            Funding.entries.forEach { by -> FinanceLine(by.label, pesos(allAssigned.filter { it.funding == by }.sumOf { it.amount })) }
        }
    }
    SectionPanel("Lotes de inversión") {
        if (enabled && catalog.lots.isEmpty()) Text("Registra el primer lote para asociar sus compras y gastos.")
        if (catalog.lots.isNotEmpty()) FinanceSelect("Consultar lote",selected,catalog.lots.map { it.id to (it.name + " · " + it.month) }) {
            selected = it; mode = ""; correction = ""
        }
        if (mode != "lot") OutlinedButton(modifier = financeActionSize, shape = fieldShape, onClick = { begin("lot") }, enabled = enabled) { Text("Registrar lote") }
    }
    if (mode == "lot") SectionPanel("Nuevo lote") {
        CaptureField("Nombre del lote",lotName,{ lotName = it })
        FinanceMonthField("Mes de la inversión", YearMonth.from(LocalDate.parse(date)), YearMonth.from(today), enabled) {
            date = it.atDay(1).toString()
        }
        CaptureField("Galpón (opcional)",coop,{ coop = it })
        Button(modifier = financeActionSize, shape = fieldShape, enabled = enabled && lotName.isNotBlank(), onClick = { run {
            repo.createLot(opId,lotName,YearMonth.from(LocalDate.parse(date)),coop); selected = opId; mode = ""
        } }) { Text("Guardar lote") }
        TextButton(onClick = { mode = "" }) { Text("Cerrar formulario") }
    }
    val shared = catalog.links.filter { it.lotId == SHARED_INVESTMENT }
    if (shared.isNotEmpty()) SectionPanel("Partidas compartidas pendientes de reparto") {
        shared.forEach { link ->
            FinanceLine(link.concept, catalog.sources.find { it.key == link.key }?.let { pesos(it.amount) } ?: "Fuente anulada")
            TextButton(enabled = enabled, onClick = { key = link.key; correction = "unlink"; reason = "" }) { Text("Quitar asignación compartida") }
        }
    }
    if (lot == null && correction.isEmpty()) return
    if (lot != null) {
    val sources = assignedSources(lot.id,catalog.links,catalog.sources)
    SectionPanel(lot.name) {
        Text(listOf(lot.month.toString(), lot.coop).filter { it.isNotBlank() }.joinToString(" · "))
        if (sources.isEmpty()) FinanceNotice("Lote pendiente de partidas.") else FinanceLine("Costo documentado", pesos(sources.sumOf { it.amount }))
        HorizontalDivider()
        if (mode != "link" && mode != "pay") {
            Button(modifier = financeActionSize, shape = fieldShape, onClick = { begin("link") }, enabled = enabled) { Text("Vincular pago registrado") }
            OutlinedButton(modifier = financeActionSize, shape = fieldShape, onClick = { begin("pay") }, enabled = enabled) { Text("Registrar desembolso nuevo") }
        }
    }
    if (mode == "link") SectionPanel("Pagos disponibles") {
        Text("Los pagos anteriores al corte se cargan en Historial mensual. Las compras operativas de alimento y mantenimiento se vinculan desde sus registros.")
        val available = catalog.sources.filter { it.key !in assigned }
        if (available.isEmpty()) Text("No hay pagos pendientes de asignar.")
        FinanceSelect("Fuente",key,available.map { it.key to (it.month.toString() + " · " + it.label + " · " + pesos(it.amount) + " · " + it.funding.label + " · " + it.key.takeLast(6)) }) { key = it }
        CaptureField("Concepto en el lote", concept, { concept = it })
        Button(modifier = financeActionSize, shape = fieldShape, enabled = enabled && key.isNotBlank() && concept.isNotBlank(),onClick = { run {
            repo.assign(lot.id,available.first { it.key == key },concept.trim()); mode = ""
        } }) { Text("Vincular sin repetir el pago") }
        OutlinedButton(modifier = financeActionSize, shape = fieldShape, enabled = enabled && key.isNotBlank() && concept.isNotBlank(),onClick = { run {
            repo.assign(SHARED_INVESTMENT,available.first { it.key == key },concept.trim()); mode = ""
        } }) { Text("Marcar como compartido entre lotes") }
        TextButton(onClick = { mode = "" }) { Text("Cerrar formulario") }
    }
    if (mode == "pay") SectionPanel("Desembolso independiente") {
        CalendarField("Fecha del pago",date,{ date = it })
        CaptureField("Concepto (aves, implementos u otro)",concept,{ concept = it })
        CaptureField("Importe en COP",amount,{ amount = it },numeric = true)
        FinanceSelect("Pagado por",funding.name,Funding.entries.map { it.name to it.label }) { payer = it }
        if (funding == Funding.BUSINESS) FinanceSelect("Sale de",method,methods.map { it.id to it.name }) { method = it }
        else Text("Quedará fuera del saldo de caja del negocio.")
        if (funding == Funding.PERSONAL) Text("Usa esta opción si pagaste directamente. Si primero ingresaste dinero a caja, el aporte queda pendiente de conciliación.")
        if (LocalDate.parse(date) < cutoff) FinanceNotice("Este pago corresponde al cuaderno. Regístralo en Historial mensual.")
        Button(modifier = financeActionSize, shape = fieldShape, enabled = enabled && concept.isNotBlank() && LocalDate.parse(date) in cutoff..today &&
            (amount.toLongOrNull() ?: 0) in 1L..999_999_999_999L && (funding != Funding.BUSINESS || methods.any { it.id == method }),
            onClick = { run {
                repo.disburse(opId,lot.id,LocalDate.parse(date),amount.toLong(),concept.trim(),funding,method)
                mode = ""
            } }) { Text("Confirmar desembolso") }
        TextButton(onClick = { mode = "" }) { Text("Cerrar formulario") }
    }
    catalog.links.filter { it.lotId == selected }.forEach { link ->
        val source = sources.find { it.key == link.key }
        SectionPanel(link.concept) {
            if (source != null) {
                FinanceLine("Importe", pesos(source.amount))
                FinanceLine("Pagado por", source.funding.label)
                Text(source.month.toString() + " · " + source.label)
            } else FinanceNotice("Fuente anulada o no disponible · excluida del costo")
            TextButton(enabled = enabled,onClick = { key = link.key; correction = "unlink"; reason = "" }) { Text("Quitar asignación") }
            if (source != null && link.key.startsWith("investmentExternal_")) TextButton(enabled = enabled,
                onClick = { key = link.key; correction = "void"; reason = "" }) { Text("Anular desembolso externo") }
        }
    }
    }
    if (correction.isNotEmpty()) AlertDialog(onDismissRequest = { correction = "" },
        title = { Text(if (correction == "void") "Anular desembolso" else "Quitar asignación") },
        text = { Column { if (correction == "unlink") Text("El pago seguirá registrado en su origen.")
            CaptureField("Motivo",reason,{ reason = it }) } },
        dismissButton = { TextButton(onClick = { correction = "" }) { Text("Cancelar") } },
        confirmButton = { Button(enabled = enabled && reason.isNotBlank(),onClick = { run {
            if (correction == "void") repo.voidExternal(catalog.sources.first { it.key == key },reason.trim())
            else repo.unlink(catalog.links.first { it.key == key },reason.trim())
            correction = ""
        } }) { Text("Confirmar") } })
}
