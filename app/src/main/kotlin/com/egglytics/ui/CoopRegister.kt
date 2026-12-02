package com.egglytics.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.egglytics.data.repository.*
import com.egglytics.domain.model.MemberRole
import com.egglytics.domain.model.OperationalDate

@Composable
internal fun CoopRegister(session: SessionState.Authenticated, stock: EggStockState, repo: EggStockRepository,
    history: HarvestUiState, changeDate: (String) -> Unit) {
    val date = history.form.harvestDateInput
    val admin = session.member.role == MemberRole.ADMIN
    var manage by rememberSaveable { mutableStateOf(false) }
    var message by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val amounts = remember { mutableStateMapOf<String, String>() }
    val losses = remember { mutableStateMapOf<String, String>() }
    var note by rememberSaveable { mutableStateOf("") }
    var initial by rememberSaveable { mutableStateOf("") }
    val active = stock.coops.filter { it.active }
    val total = active.sumOf { amounts[it.id]?.toLongOrNull()?.toBigInteger() ?: java.math.BigInteger.ZERO }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CalendarField("Fecha operativa", date, changeDate, enabled = !busy)
        if (admin) OutlinedButton(onClick = { manage = !manage }, enabled = !busy) {
            Text(if (manage) "Volver al registro" else "Galpones y apertura")
        }
        stock.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (manage) {
            CoopEditor(stock.coops, repo) { message = it }
            if (stock.ready && stock.opening == null) SectionPanel("Apertura de huevos") {
                Text("Disponible antes del primer movimiento del $date. Los días anteriores quedan fuera del saldo.")
                CaptureField("Huevos disponibles", initial, { initial = it }, numeric = true)
                Button(enabled = !busy && (initial.toLongOrNull() ?: -1) >= 0, onClick = {
                    busy = true
                    repo.open(date, initial.toLong(), session.uid).addOnCompleteListener {
                        busy = false
                        message = if (it.isSuccessful) "Apertura registrada." else "No se pudo registrar la apertura."
                    }
                }) { Text("Confirmar apertura") }
            }
        } else {
            val day = history.harvests.filter { it.harvest.fechaOperativa.toString() == date && it.harvest.id !in history.reversedHarvestReasons }
            Text("Recolectados en la jornada: " + day.sumOf { it.harvest.usableEggs + it.harvest.discarded })
            if (stock.ready && active.isEmpty()) Text("Administración debe registrar un galpón para comenzar.")
            active.forEach { coop ->
                SectionPanel(coop.name) {
                    Text("${coop.hens} gallinas")
                    CaptureField("Total recolectado", amounts[coop.id].orEmpty(), { amounts[coop.id] = it }, numeric = true)
                    CaptureField("Descartados (opcional)", losses[coop.id].orEmpty(), { losses[coop.id] = it }, numeric = true)
                }
            }
            CaptureField("Nota (opcional)", note, { note = it })
            Text("Total de la ronda: $total huevos")
            Button(enabled = !busy && active.isNotEmpty(), onClick = {
                val rows = runCatching {
                    require(OperationalDate.parse(date) >= session.business.startDate) { "Fecha anterior al inicio del negocio." }
                    active.mapNotNull { coop ->
                        val raw = amounts[coop.id].orEmpty()
                        val discarded = losses[coop.id].orEmpty().ifBlank { "0" }.toLongOrNull()
                        if (raw.isBlank() && discarded == 0L) return@mapNotNull null
                        val qty = raw.toLongOrNull()
                        require(qty != null && discarded != null && discarded in 0..qty) { "Revisa las cantidades de ${coop.name}." }
                        CoopCollection(coop, qty, discarded)
                    }.also { require(it.isNotEmpty()) { "Ingresa la recolección de al menos un galpón." } }
                }.getOrElse { message = it.message.orEmpty(); return@Button }
                repo.record(rows, date, session.uid, note)
                amounts.clear()
                losses.clear()
                note = ""
                message = "Ronda enviada. Consulta la sincronización en Historial."
            }) { Text("Guardar ronda") }
        }
        if (message.isNotEmpty()) Text(message)
    }
}

@Composable
private fun CoopEditor(coops: List<Coop>, repo: EggStockRepository, feedback: (String) -> Unit) {
    var id by rememberSaveable { mutableStateOf<String?>(null) }
    var name by rememberSaveable { mutableStateOf("") }
    var hens by rememberSaveable { mutableStateOf("") }
    var active by rememberSaveable { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    SectionPanel("Galpones") {
        coops.forEach { c ->
            TextButton(enabled = !saving, onClick = { id = c.id; name = c.name; hens = c.hens.toString(); active = c.active }) {
                Text("${c.name} · ${c.hens} gallinas" + if (c.active) "" else " · Inactivo")
            }
        }
        CaptureField("Nombre del galpón", name, { name = it })
        CaptureField("Cantidad de gallinas", hens, { hens = it }, numeric = true)
        Row { Checkbox(active, { active = it }); Text("Activo") }
        Button(enabled = !saving && name.isNotBlank() && (hens.toLongOrNull() ?: -1) >= 0, onClick = {
            saving = true
            repo.saveCoop(id, name, hens.toLong(), active).addOnCompleteListener {
                saving = false
                if (it.isSuccessful) { id = null; name = ""; hens = ""; active = true; feedback("Galpón guardado.") }
                else feedback("No se pudo guardar el galpón.")
            }
        }) { Text(if (id == null) "Crear galpón" else "Guardar cambios") }
    }
}
