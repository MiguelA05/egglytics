package com.egglytics.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.egglytics.data.repository.*
import com.egglytics.domain.model.MemberRole
import com.egglytics.domain.model.OperationalDate

@Composable
internal fun CoopRegister(session: SessionState.Authenticated, stock: EggStockState, repo: EggStockRepository,
    history: HarvestUiState, changeDate: (String) -> Unit, manage: Boolean) {
    val date = history.form.harvestDateInput
    val admin = session.member.role == MemberRole.ADMIN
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
        stock.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (manage && admin) {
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
            Surface(shape = panelShape, color = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text("Recolectados en la jornada", style = MaterialTheme.typography.titleSmall)
                    val collected = day.sumOf { it.harvest.usableEggs + it.harvest.discarded }
                    Text(if (history.harvestsError != null) "Dato no disponible" else if (collected == 1L) "1 huevo" else "$collected huevos",
                        style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                }
            }
            if (stock.ready && active.isEmpty()) Text("Administración debe registrar un galpón para comenzar.")
            active.forEach { coop ->
                Surface(shape = panelShape, color = MaterialTheme.colorScheme.surface) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(coop.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary)
                    Text("${coop.hens} gallinas", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    CaptureField("Total recolectado", amounts[coop.id].orEmpty(), { amounts[coop.id] = it }, numeric = true)
                    CaptureField("Descartados (opcional)", losses[coop.id].orEmpty(), { losses[coop.id] = it }, numeric = true)
                    }
                }
            }
            CaptureField("Nota (opcional)", note, { note = it })
            SectionPanel("Total de esta ronda", tint = MaterialTheme.colorScheme.secondaryContainer) {
                Text(if (total == java.math.BigInteger.ONE) "1 huevo" else "$total huevos",
                    style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer)
            }
            Button(enabled = !busy && active.isNotEmpty(), modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                shape = panelShape, onClick = {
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
    var editorOpen by rememberSaveable { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<Coop?>(null) }
    SectionPanel("Galpones registrados") {
        if (coops.isEmpty()) Text("Aún no hay galpones registrados.")
        coops.forEach { c ->
            OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(c.name, style = MaterialTheme.typography.titleMedium)
                    Text("${c.hens} gallinas · " + if (c.active) "Activo" else "Inactivo")
                    Row {
                        TextButton(enabled = !saving, onClick = {
                            id = c.id; name = c.name; hens = c.hens.toString(); active = c.active; editorOpen = true
                        }) { Text("Editar") }
                        TextButton(enabled = !saving, onClick = { deleting = c }) {
                            Text("Borrar", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
        Button(enabled = !saving, onClick = {
            id = null; name = ""; hens = ""; active = true; editorOpen = true
        }) { Text("Nuevo galpón") }
    }
    deleting?.let { coop ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text("¿Borrar ${coop.name}?") },
            text = { Text("Se retirará del registro de galpones. Sus recolecciones anteriores seguirán en el historial.") },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancelar") } },
            confirmButton = { TextButton(onClick = {
                deleting = null
                saving = true
                repo.deleteCoop(coop.id).addOnCompleteListener {
                    saving = false
                    feedback(if (it.isSuccessful) "Galpón borrado." else "No se pudo borrar el galpón.")
                }
            }) { Text("Borrar galpón", color = MaterialTheme.colorScheme.error) } })
    }
    if (editorOpen) AlertDialog(onDismissRequest = { if (!saving) editorOpen = false },
        title = { Text(if (id == null) "Nuevo galpón" else "Editar galpón") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CaptureField("Nombre del galpón", name, { name = it })
        CaptureField("Cantidad de gallinas", hens, { hens = it }, numeric = true)
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(active, enabled = !saving,
            role = Role.Checkbox, onValueChange = { active = it }), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(active, onCheckedChange = null)
            Spacer(Modifier.width(8.dp))
            Text("Activo")
        }
        } },
        dismissButton = { TextButton(enabled = !saving, onClick = { editorOpen = false }) { Text("Cancelar") } },
        confirmButton = {
        Button(enabled = !saving && name.isNotBlank() && (hens.toLongOrNull() ?: -1) >= 0, onClick = {
            saving = true
            repo.saveCoop(id, name, hens.toLong(), active).addOnCompleteListener {
                saving = false
                if (it.isSuccessful) { editorOpen = false; feedback("Galpón guardado.") }
                else feedback("No se pudo guardar el galpón.")
            }
        }) { Text(if (id == null) "Crear galpón" else "Guardar cambios") }
    })
}
