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
    SectionPanel("Inversión documentada") {
        if (enabled) {
            Text(pesos(allAssigned.sumOf { it.amount }), style = MaterialTheme.typography.headlineSmall)
            Funding.entries.forEach { by -> Text(by.label + " · " + pesos(allAssigned.filter { it.funding == by }.sumOf { it.amount })) }
            Text("Suma de las partidas vinculadas vigentes. Un lote sin partidas está pendiente de completar.")
        }
        OutlinedButton(onClick = { begin("lot") }, enabled = enabled) { Text("Registrar lote") }
        if (catalog.lots.isNotEmpty()) FinanceSelect("Lote",selected,catalog.lots.map { it.id to (it.name + " · " + it.month) }) {
            selected = it; mode = ""; correction = ""
        }
    }
    if (mode == "lot") SectionPanel("Nuevo lote") {
        CaptureField("Nombre del lote",lotName,{ lotName = it })
        FinanceMonthField("Mes de la inversión", YearMonth.from(LocalDate.parse(date)), YearMonth.from(today), enabled) {
            date = it.atDay(1).toString()
        }
        CaptureField("Galpón (opcional)",coop,{ coop = it })
        Button(enabled = enabled && lotName.isNotBlank(), onClick = { run {
            repo.createLot(opId,lotName,YearMonth.from(LocalDate.parse(date)),coop); selected = opId; mode = ""
        } }) { Text("Guardar lote") }
    }
    val shared = catalog.links.filter { it.lotId == SHARED_INVESTMENT }
    if (shared.isNotEmpty()) SectionPanel("Partidas compartidas pendientes de reparto") {
        shared.forEach { link ->
            Text(link.concept + " · " + (catalog.sources.find { it.key == link.key }?.let { pesos(it.amount) } ?: "Fuente anulada"))
            TextButton(enabled = enabled, onClick = { key = link.key; correction = "unlink"; reason = "" }) { Text("Quitar asignación compartida") }
        }
    }
    if (lot == null && correction.isEmpty()) return
    if (lot != null) {
    val sources = assignedSources(lot.id,catalog.links,catalog.sources)
    SectionPanel(lot.name) {
        Text(listOf(lot.month.toString(), lot.coop).filter { it.isNotBlank() }.joinToString(" · "))
        Text(if (sources.isEmpty()) "Pendiente de partidas" else "Costo documentado · " + pesos(sources.sumOf { it.amount }))
        Button(onClick = { begin("link") }, enabled = enabled) { Text("Vincular pago registrado") }
        OutlinedButton(onClick = { begin("pay") }, enabled = enabled) { Text("Registrar desembolso nuevo") }
        Text("Para pagos anteriores al corte, registra el gasto en Historial mensual y vincúlalo aquí. Si es una compra operativa de alimento o mantenimiento, regístrala en su módulo y vincula el pago.")
    }
    if (mode == "link") SectionPanel("Pagos disponibles") {
        val available = catalog.sources.filter { it.key !in assigned }
        if (available.isEmpty()) Text("No hay pagos pendientes de asignar.")
        FinanceSelect("Fuente",key,available.map { it.key to (it.month.toString() + " · " + it.label + " · " + pesos(it.amount) + " · " + it.funding.label + " · " + it.key.takeLast(6)) }) { key = it }
        CaptureField("Concepto en el lote", concept, { concept = it })
        Button(enabled = enabled && key.isNotBlank() && concept.isNotBlank(),onClick = { run {
            repo.assign(lot.id,available.first { it.key == key },concept.trim()); mode = ""
        } }) { Text("Vincular sin repetir el pago") }
        OutlinedButton(enabled = enabled && key.isNotBlank() && concept.isNotBlank(),onClick = { run {
            repo.assign(SHARED_INVESTMENT,available.first { it.key == key },concept.trim()); mode = ""
        } }) { Text("Marcar como compartido entre lotes") }
    }
    if (mode == "pay") SectionPanel("Desembolso independiente") {
        CalendarField("Fecha del pago",date,{ date = it })
        CaptureField("Concepto (aves, implementos u otro)",concept,{ concept = it })
        CaptureField("Importe en COP",amount,{ amount = it },numeric = true)
        FinanceSelect("Pagado por",funding.name,Funding.entries.map { it.name to it.label }) { payer = it }
        if (funding == Funding.BUSINESS) FinanceSelect("Sale de",method,methods.map { it.id to it.name }) { method = it }
        else Text("Quedará fuera del saldo de caja del negocio.")
        if (funding == Funding.PERSONAL) Text("Usa esta opción si pagaste directamente. Si primero ingresaste dinero a caja, el aporte queda pendiente de conciliación.")
        if (LocalDate.parse(date) < cutoff) Text("Este pago corresponde al cuaderno. Regístralo en Historial mensual.")
        Button(enabled = enabled && concept.isNotBlank() && LocalDate.parse(date) in cutoff..today &&
            (amount.toLongOrNull() ?: 0) in 1L..999_999_999_999L && (funding != Funding.BUSINESS || methods.any { it.id == method }),
            onClick = { run {
                repo.disburse(opId,lot.id,LocalDate.parse(date),amount.toLong(),concept.trim(),funding,method)
                mode = ""
            } }) { Text("Confirmar desembolso") }
    }
    catalog.links.filter { it.lotId == selected }.forEach { link ->
        val source = sources.find { it.key == link.key }
        SectionPanel(link.concept) {
            Text(source?.let { it.month.toString() + " · " + it.label + " · " + it.funding.label + " · " + pesos(it.amount) }
                ?: "Fuente anulada o no disponible · excluida del costo")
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
