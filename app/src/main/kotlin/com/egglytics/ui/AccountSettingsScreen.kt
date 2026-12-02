package com.egglytics.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.res.painterResource
import com.egglytics.R
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.egglytics.data.repository.*
import com.egglytics.domain.model.MemberRole
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class AccountSettingsViewModel @Inject constructor(
    val repository: AccountSettingsRepository,
    val methods: PaymentMethodRepository,
    val categories: ExpenseCategoryRepository,
) : ViewModel()

@Composable
internal fun AccountIdentity(session: SessionState.Authenticated) {
    Surface(shape = panelShape, color = egglyticsColors.primary, contentColor = egglyticsColors.onPrimary) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(session.business.name, style = MaterialTheme.typography.labelLarge)
            Text(session.member.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(if (session.member.role == MemberRole.ADMIN) "Administración" else "Operación",
                style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
internal fun AccountLink(label: String, onClick: () -> Unit) {
    Surface(onClick = onClick, color = egglyticsColors.surface, contentColor = egglyticsColors.primary) {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Icon(painterResource(R.drawable.ic_account_chevron), contentDescription = null)
        }
    }
}

@Composable
private fun SettingsPage(title: String, session: SessionState.Authenticated, back: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Scaffold { insets ->
        Column(Modifier.fillMaxSize().padding(insets).imePadding()) {
            ModuleHeader(title, session.business.name, back)
            Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
        }
    }
}

private enum class ProfileAction(val label: String) {
    NAME("Editar nombre"), EMAIL("Cambiar correo"), PASSWORD("Cambiar contraseña"), DELETE("Eliminar mi cuenta")
}

@Composable
internal fun ProfileRoute(session: SessionState.Authenticated, back: () -> Unit, renamed: (String) -> Unit,
    deleted: () -> Unit, vm: AccountSettingsViewModel = viewModel()) {
    var action by rememberSaveable { mutableStateOf<ProfileAction?>(null) }
    var notice by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    SettingsPage("Mi perfil", session, back) {
        AccountIdentity(session)
        Button(onClick = { action = ProfileAction.NAME }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            shape = panelShape) { Text("Editar nombre") }
        SectionPanel("Acceso y seguridad") {
            Text("Correo de acceso", style = MaterialTheme.typography.labelLarge, color = egglyticsColors.onSurfaceVariant)
            Text(session.email.orEmpty(), style = MaterialTheme.typography.bodyLarge, color = egglyticsColors.onSurface)
            HorizontalDivider()
            AccountLink("Cambiar correo") { action = ProfileAction.EMAIL }
            HorizontalDivider()
            AccountLink("Cambiar contraseña") { action = ProfileAction.PASSWORD }
        }
        OutlinedButton(modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = panelShape,
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
            enabled = !busy, onClick = {
            busy = true
            scope.launch {
                try { vm.repository.checkDeletion(); action = ProfileAction.DELETE }
                catch (e: Exception) { notice = e.localizedMessage.orEmpty() }
                finally { busy = false }
            }
        }) { Text("Eliminar mi cuenta") }
        if (notice.isNotEmpty()) Text(notice)
    }
    action?.let { op ->
        var value by remember(op) { mutableStateOf(if (op == ProfileAction.NAME) session.member.name else "") }
        var password by remember(op) { mutableStateOf("") }
        var confirmation by remember(op) { mutableStateOf("") }
        var error by remember(op) { mutableStateOf("") }
        AlertDialog(onDismissRequest = { if (!busy) action = null }, title = { Text(op.label) }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (op == ProfileAction.DELETE) Text("Perderás el acceso a esta cuenta. Las ventas, recolecciones y cierres del negocio se conservarán.")
                if (op != ProfileAction.NAME) SecretField("Contraseña actual", password) { password = it }
                when (op) {
                    ProfileAction.NAME -> CaptureField("Nombre visible", value, { value = it })
                    ProfileAction.EMAIL -> CaptureField("Correo nuevo", value, { value = it })
                    ProfileAction.PASSWORD -> {
                        SecretField("Nueva contraseña", value) { value = it }
                        SecretField("Confirmar nueva contraseña", confirmation) { confirmation = it }
                    }
                    ProfileAction.DELETE -> Unit
                }
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
            }
        }, dismissButton = { TextButton(enabled = !busy, onClick = { action = null }) { Text("Cancelar") } },
            confirmButton = { TextButton(enabled = !busy, onClick = {
                busy = true
                scope.launch {
                    try {
                        when (op) {
                            ProfileAction.NAME -> { vm.repository.name(value); renamed(value.trim()); notice = "Nombre actualizado." }
                            ProfileAction.EMAIL -> { vm.repository.email(password, value); notice = "Pendiente de verificación. Revisa el correo enviado a ${value.trim()}." }
                            ProfileAction.PASSWORD -> {
                                require(value == confirmation && value.isNotBlank()) { "Comprueba que ambas contraseñas coinciden." }
                                vm.repository.password(password, value); notice = "Contraseña actualizada."
                            }
                            ProfileAction.DELETE -> { vm.repository.delete(password); deleted() }
                        }
                        action = null
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) { error = e.localizedMessage ?: "No se pudo completar el cambio." }
                    finally { busy = false }
                }
            }) { Text(if (busy) "Procesando…" else if (op == ProfileAction.DELETE) "Eliminar cuenta" else "Confirmar") } })
    }
}

@Composable
private fun SecretField(label: String, value: String, change: (String) -> Unit) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(value, change, label = { Text(label) }, singleLine = true, shape = fieldShape,
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password),
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = { TextButton(onClick = { visible = !visible }) { Text(if (visible) "Ocultar" else "Ver") } })
}

@Composable
internal fun PaymentSettingsRoute(session: SessionState.Authenticated, back: () -> Unit, vm: AccountSettingsViewModel = viewModel()) {
    if (session.member.role != MemberRole.ADMIN) return
    var notice by remember { mutableStateOf("") }
    val flow = remember(session.uid) { vm.methods.observeAllPaymentMethods().catch { notice = "No se pudo cargar el catálogo." } }
    val catalog by flow.collectAsStateWithLifecycle(initialValue = null)
    val methods = catalog.orEmpty().filterNot { it.deleted }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    var editor by rememberSaveable { mutableStateOf<String?>(null) }
    var name by rememberSaveable { mutableStateOf("") }
    var active by rememberSaveable { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    SettingsPage("Configuración", session, back) {
        ExpenseCategorySettings(session.uid, vm)
        SectionPanel("Medios de pago") {
            Button(modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = panelShape,
                onClick = { editor = ""; name = ""; active = true; error = "" }) { Text("Agregar medio de pago") }
            if (catalog == null && notice.isBlank()) Text("Cargando medios de pago…")
            if (catalog != null && methods.isEmpty()) Text("Agrega un medio de pago para registrar ventas.")
            methods.forEach { method ->
                OutlinedCard(modifier = Modifier.fillMaxWidth(), shape = panelShape,
                    colors = CardDefaults.outlinedCardColors(containerColor = egglyticsColors.surface)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(method.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                            color = egglyticsColors.onSurface)
                        val colors = MaterialTheme.colorScheme
                        Surface(shape = MaterialTheme.shapes.small,
                            color = if (method.active) colors.primaryContainer else colors.surfaceVariant,
                            contentColor = if (method.active) colors.onPrimaryContainer else colors.onSurfaceVariant) {
                            Text(if (method.active) "Activo" else "Inactivo", Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelLarge)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { editor = method.id; name = method.name; active = method.active; error = "" }) { Text("Editar") }
                            TextButton(onClick = { deleting = method.id; error = "" }) { Text("Eliminar", color = colors.error) }
                        }
                    }
                }
            }
        }
        if (notice.isNotBlank()) Text(notice)
    }
    catalog.orEmpty().find { it.id == deleting }?.let { method ->
        AlertDialog(onDismissRequest = { if (!saving) deleting = null },
            title = { Text("¿Eliminar ${method.name}?") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Se retirará del catálogo. Los movimientos registrados conservarán este medio de pago.")
                if (method.active && methods.none { it.id != method.id && it.active })
                    Text("Es el último medio activo. Agrega otro para seguir registrando ventas.")
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
            } },
            dismissButton = { TextButton(enabled = !saving, onClick = { deleting = null }) { Text("Cancelar") } },
            confirmButton = { TextButton(enabled = !saving, onClick = {
                saving = true
                scope.launch {
                    try {
                        vm.repository.deleteMethod(method.id)
                        notice = "Medio de pago eliminado."
                        deleting = null
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) { error = "No se pudo eliminar el medio de pago. Intenta de nuevo." }
                    finally { saving = false }
                }
            }) { Text(if (saving) "Eliminando…" else "Eliminar", color = MaterialTheme.colorScheme.error) } })
    }
    editor?.let { key ->
        AlertDialog(onDismissRequest = { if (!saving) editor = null }, title = { Text(if (key.isEmpty()) "Nuevo medio de pago" else "Editar medio de pago") },
            text = { Column {
                CaptureField("Nombre", name, { name = it })
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) { Checkbox(active, { active = it }); Text("Activo") }
                if (!active && methods.none { it.id != key && it.active }) Text("Sin medios activos, nadie podrá guardar ventas.")
                if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
            } }, dismissButton = { TextButton(enabled = !saving, onClick = { editor = null }) { Text("Cancelar") } },
            confirmButton = { TextButton(enabled = !saving && name.isNotBlank(), onClick = {
                saving = true
                scope.launch {
                    try { vm.repository.saveMethod(key.ifEmpty { null }, name, active); notice = "Medio guardado."; editor = null }
                    catch (e: CancellationException) { throw e }
                    catch (e: Exception) { error = e.localizedMessage.orEmpty() }
                    finally { saving = false }
                }
            }) { Text(if (saving) "Guardando…" else "Guardar") } })
    }
}

@Composable
private fun ExpenseCategorySettings(uid: String, vm: AccountSettingsViewModel) {
    var loadError by remember(uid) { mutableStateOf(false) }
    val flow = remember(uid) { vm.categories.observeActiveCategories().catch { loadError = true } }
    val categories by flow.collectAsStateWithLifecycle(initialValue = null)
    var editing by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    SectionPanel("Categorías de gasto") {
        Button(onClick = { name = ""; error = ""; editing = true },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), shape = panelShape) {
            Text("Agregar categoría")
        }
        when {
            loadError -> Text("No se pudieron cargar las categorías.", color = MaterialTheme.colorScheme.error)
            categories == null -> Text("Cargando categorías…")
            categories.orEmpty().isEmpty() -> Text("Agrega una categoría para registrar gastos.")
        }
        categories.orEmpty().forEach { category ->
            OutlinedCard(modifier = Modifier.fillMaxWidth(), shape = panelShape,
                colors = CardDefaults.outlinedCardColors(containerColor = egglyticsColors.surface)) {
                Text(category.name, Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold, color = egglyticsColors.onSurface)
            }
        }
    }
    if (editing) AlertDialog(onDismissRequest = { if (!saving) editing = false },
        title = { Text("Nueva categoría de gasto") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CaptureField("Nombre", name, { name = it })
            if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
        } },
        dismissButton = { TextButton(enabled = !saving, onClick = { editing = false }) { Text("Cancelar") } },
        confirmButton = { TextButton(enabled = !saving && name.isNotBlank(), onClick = {
            saving = true
            scope.launch {
                try {
                    vm.repository.addExpenseCategory(name)
                    editing = false
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { error = e.localizedMessage ?: "No se pudo guardar la categoría." }
                finally { saving = false }
            }
        }) { Text(if (saving) "Guardando…" else "Guardar") } })
}
