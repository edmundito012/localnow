package com.localnow.android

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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.LocalDate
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
private val dateFormat = DateTimeFormatter.ofPattern("d MMM · HH:mm", Locale.forLanguageTag("es-ES"))
    .withZone(madrid)

@Composable
private fun LocalNowDemo() {
    val api = remember { LocalNowApi() }
    val scope = rememberCoroutineScope()
    var session by remember { mutableStateOf<Session?>(null) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var page by remember { mutableIntStateOf(0) }
    var requests by remember { mutableStateOf(RequestPage(emptyList(), false)) }
    val scheduledAt = remember { LocalDate.now(madrid).plusDays(1).atTime(11, 0).atZone(madrid).toInstant() }

    suspend fun load(account: Session, index: Int) {
        requests = api.requests(account, index)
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
                    Text("Fontanería · Madrid centro · ${dateFormat.format(scheduledAt)} · 60 min · 50 €")
                    OutlinedTextField(
                        value = description, onValueChange = { if (it.length <= 1000) description = it },
                        label = { Text("Describe el problema") }, modifier = Modifier.fillMaxWidth(),
                    )
                    Button(enabled = !busy && description.isNotBlank(), onClick = {
                        runAction {
                            api.publish(account, description.trim(), scheduledAt)
                            description = ""
                            notice = "Solicitud publicada."
                            load(account, 0)
                        }
                    }) { Text("Publicar") }
                }
            }
            item {
                Text(if (account.professional) "Trabajos disponibles" else "Mis solicitudes",
                    style = MaterialTheme.typography.titleLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(enabled = !busy, onClick = { runAction { load(account, page) } }) {
                        Text("Actualizar")
                    }
                    TextButton(enabled = !busy, onClick = {
                        session = null
                        requests = RequestPage(emptyList(), false)
                        page = 0
                        description = ""
                        notice = null
                        error = null
                    }) { Text("Cerrar sesión") }
                }
            }
            if (requests.items.isEmpty() && !busy) item { Text("No hay solicitudes en esta página.") }
            items(requests.items, key = { it.id }) { request ->
                OutlinedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(request.title, style = MaterialTheme.typography.titleMedium)
                        Text("${dateFormat.format(request.requestedAt)} · ${request.durationMinutes} min")
                        if (account.professional) {
                            Button(enabled = !busy, onClick = {
                                runAction {
                                    api.accept(account, request.id)
                                    notice = "Trabajo aceptado."
                                    load(account, 0)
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
