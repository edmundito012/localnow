package com.localnow.android

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = androidx.compose.ui.graphics.Color(0xFF1F5B4D))) {
                Surface(Modifier.fillMaxSize()) { LocalNowDemo() }
            }
        }
    }
}

private val madrid = ZoneId.of("Europe/Madrid")
private val bookingDateFormat = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.forLanguageTag("es-ES"))
private val bookingTimeFormat = DateTimeFormatter.ofPattern("HH:mm")
private val dateFormat = DateTimeFormatter.ofPattern("d MMM · HH:mm", Locale.forLanguageTag("es-ES"))
    .withZone(madrid)

@Composable
private fun LocalNowDemo() {
    val context = LocalContext.current
    val api = remember { LocalNowApi() }
    val scope = rememberCoroutineScope()
    var session by remember { mutableStateOf<Session?>(null) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var requestToCancel by remember { mutableStateOf<RequestSummary?>(null) }
    var category by remember { mutableStateOf(ServiceCategory.PLUMBING) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var showingAssignedJobs by remember { mutableStateOf(false) }
    var page by remember { mutableIntStateOf(0) }
    var requests by remember { mutableStateOf(RequestPage(emptyList(), false)) }
    var date by remember { mutableStateOf(LocalDate.now(madrid).plusDays(1)) }
    var time by remember { mutableStateOf(LocalTime.of(11, 0)) }
    val localStart = date.atTime(time)
    val scheduledAt = madrid.rules.getValidOffsets(localStart).firstOrNull()?.let { localStart.toInstant(it) }
    val scheduleError = when {
        scheduledAt == null -> "Esa hora no existe en Madrid por el cambio de hora."
        !scheduledAt.isAfter(Instant.now()) -> "Elige una fecha y hora futuras."
        else -> null
    }

    suspend fun load(account: Session, index: Int, assigned: Boolean = showingAssignedJobs) {
        requests = if (assigned) api.assignedJobs(account, index) else api.requests(account, index)
        showingAssignedJobs = assigned
        page = index
    }

    fun runAction(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = if (failure is ApiException) failure.message
                    else "Error de conexión o respuesta inválida. Comprueba el backend local."
            } finally {
                busy = false
            }
        }
    }

    val account = session
    val pendingCancellation = requestToCancel
    if (account != null && pendingCancellation != null) {
        AlertDialog(
            onDismissRequest = { requestToCancel = null },
            title = { Text("¿Cancelar solicitud?") },
            text = { Text(pendingCancellation.title) },
            confirmButton = {
                TextButton(onClick = {
                    requestToCancel = null
                    runAction {
                        notice = null
                        api.cancel(account, pendingCancellation.id)
                        requests = requests.copy(items = requests.items.map { request ->
                            if (request.id == pendingCancellation.id) request.copy(status = "CANCELLED") else request
                        })
                        notice = "Solicitud cancelada."
                        load(account, page)
                    }
                }) { Text("Cancelar solicitud") }
            },
            dismissButton = {
                TextButton(onClick = { requestToCancel = null }) { Text("Mantener solicitud") }
            },
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().safeDrawingPadding().imePadding(),
        contentPadding = PaddingValues(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item { Text("LocalNow", style = MaterialTheme.typography.headlineLarge) }
        if (busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        error?.let { message -> item { Text(message, color = MaterialTheme.colorScheme.error) } }
        notice?.let { message -> item { Text(message, color = MaterialTheme.colorScheme.primary) } }

        if (account == null) {
            item {
                OutlinedTextField(
                    value = email, onValueChange = { email = it }, label = { Text("Correo") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                )
            }
            item {
                OutlinedTextField(
                    value = password, onValueChange = { password = it }, label = { Text("Contraseña") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                )
            }
            item {
                Button(enabled = !busy && email.isNotBlank() && password.isNotBlank(), onClick = {
                    runAction {
                        val authenticated = api.login(email.trim(), password)
                        password = ""
                        session = authenticated
                        load(authenticated, 0)
                    }
                }) { Text("Iniciar sesión") }
            }
        } else {
            if (!account.professional) {
                item {
                    Text("Nueva solicitud", style = MaterialTheme.typography.titleLarge)
                    Text("Madrid centro · 60 min · 50 €")
                    var categoryMenuOpen by remember { mutableStateOf(false) }
                    Box {
                        OutlinedButton(enabled = !busy, onClick = { categoryMenuOpen = true }) {
                            Text("Categoría: ${category.label}")
                        }
                        DropdownMenu(expanded = categoryMenuOpen, onDismissRequest = { categoryMenuOpen = false }) {
                            ServiceCategory.entries.forEach { option ->
                                DropdownMenuItem(text = { Text(option.label) }, onClick = {
                                    category = option
                                    categoryMenuOpen = false
                                })
                            }
                        }
                    }
                    OutlinedButton(enabled = !busy, onClick = {
                        DatePickerDialog(context, { _, year, month, day ->
                            date = LocalDate.of(year, month + 1, day)
                        }, date.year, date.monthValue - 1, date.dayOfMonth).show()
                    }) { Text("Fecha: ${date.format(bookingDateFormat)}") }
                    OutlinedButton(enabled = !busy, onClick = {
                        TimePickerDialog(context, { _, hour, minute ->
                            time = LocalTime.of(hour, minute)
                        }, time.hour, time.minute, true).show()
                    }) { Text("Hora de Madrid: ${time.format(bookingTimeFormat)}") }
                    scheduleError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    OutlinedTextField(
                        value = description, onValueChange = { if (it.length <= 1000) description = it },
                        label = { Text("Describe el problema") }, modifier = Modifier.fillMaxWidth(),
                    )
                    Button(enabled = !busy && description.isNotBlank() && scheduleError == null, onClick = {
                        runAction {
                            if (scheduledAt == null || !scheduledAt.isAfter(Instant.now())) {
                                notice = null
                                error = "Elige una fecha y hora futuras."
                                return@runAction
                            }
                            api.publish(account, description.trim(), scheduledAt, category)
                            description = ""
                            notice = "Solicitud publicada."
                            load(account, 0)
                        }
                    }) { Text("Publicar") }
                }
            }
            item {
                val heading = when {
                    !account.professional -> "Mis solicitudes"
                    showingAssignedJobs -> "Mis trabajos"
                    else -> "Trabajos disponibles"
                }
                Text(heading, style = MaterialTheme.typography.titleLarge)
                if (account.professional) {
                    TextButton(enabled = !busy, onClick = {
                        runAction { load(account, 0, assigned = !showingAssignedJobs) }
                    }) { Text(if (showingAssignedJobs) "Ver trabajos disponibles" else "Ver mis trabajos") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(enabled = !busy, onClick = { runAction { load(account, page) } }) {
                        Text("Actualizar")
                    }
                    TextButton(enabled = !busy, onClick = {
                        session = null
                        showingAssignedJobs = false
                        requests = RequestPage(emptyList(), false)
                        page = 0
                        description = ""
                        category = ServiceCategory.PLUMBING
                        notice = null
                        error = null
                    }) { Text("Cerrar sesión") }
                }
            }
            if (requests.items.isEmpty() && !busy) item {
                Text(if (showingAssignedJobs) "No hay trabajos asignados." else "No hay solicitudes en esta página.")
            }
            items(requests.items, key = { it.id }) { request ->
                OutlinedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(request.title, style = MaterialTheme.typography.titleMedium)
                        val whenText = dateFormat.format(request.requestedAt)
                        val duration = request.durationMinutes
                        Text(if (duration == null) "Aceptado: $whenText" else "$whenText · $duration min")
                        if (showingAssignedJobs) {
                            Text(when (request.status) {
                                "ACCEPTED" -> "Reserva confirmada"
                                "ON_THE_WAY" -> "En camino"
                                "IN_PROGRESS" -> "En curso"
                                "COMPLETED" -> "Finalizado"
                                "CANCELLED" -> "Cancelado"
                                else -> request.status
                            })
                        } else if (account.professional) {
                            Button(enabled = !busy, onClick = {
                                runAction {
                                    api.accept(account, request.id)
                                    notice = "Trabajo aceptado."
                                    load(account, 0, assigned = true)
                                }
                            }) { Text("Aceptar trabajo") }
                        } else {
                            Text(when (request.status) {
                                "OPEN" -> "Pendiente de aceptación"
                                "MATCHED" -> "Reserva confirmada"
                                "CANCELLED" -> "Cancelada"
                                "COMPLETED" -> "Finalizada"
                                else -> request.status
                            })
                            if (request.status == "OPEN") {
                                TextButton(enabled = !busy, onClick = { requestToCancel = request }) {
                                    Text("Cancelar solicitud")
                                }
                            }
                        }
                    }
                }
            }
            if (page > 0 || requests.hasNext) item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(enabled = !busy && page > 0, onClick = {
                        runAction { load(account, page - 1) }
                    }) { Text("Anterior") }
                    TextButton(enabled = !busy && requests.hasNext, onClick = {
                        runAction { load(account, page + 1) }
                    }) { Text("Siguiente") }
                }
            }
        }
    }
}
