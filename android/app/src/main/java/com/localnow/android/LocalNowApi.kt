package com.localnow.android

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant

enum class ServiceCategory(val label: String) {
    PLUMBING("Fontanería"),
    ELECTRICAL("Electricidad"),
    LOCKSMITH("Cerrajería"),
}

data class Session(val token: String, val professional: Boolean)

data class RequestSummary(
    val id: String,
    val title: String,
    val requestedAt: Instant,
    val durationMinutes: Int?,
    val status: String,
)

data class RequestPage(val items: List<RequestSummary>, val hasNext: Boolean)

class LocalNowApi {
    suspend fun login(email: String, password: String): Session {
        val result = call("auth/login", body = JSONObject().put("email", email).put("password", password))
        val roles = result.getJSONArray("roles")
        return Session(result.getString("accessToken"), (0 until roles.length()).any {
            roles.getString(it) == "PROFESSIONAL"
        })
    }

    suspend fun requests(session: Session, page: Int): RequestPage {
        val path = if (session.professional) "service-requests/discover" else "service-requests"
        val result = call("$path?page=$page&size=20", token = session.token)
        val items = result.getJSONArray("items")
        return RequestPage((0 until items.length()).map { index ->
            val item = items.getJSONObject(index)
            val categoryCode = item.getString("categoryCode")
            val category = ServiceCategory.entries.firstOrNull { it.name == categoryCode }?.label ?: categoryCode
            RequestSummary(
                id = item.getString(if (session.professional) "requestId" else "id"),
                title = item.optString("description", "$category · hasta ${item.optInt("distanceKmUpperBound")} km"),
                requestedAt = Instant.parse(item.getString("requestedAt")),
                durationMinutes = item.getInt("durationMinutes"),
                status = item.optString("status", "OPEN"),
            )
        }, result.getBoolean("hasNext"))
    }

    suspend fun assignedJobs(session: Session, page: Int): RequestPage {
        val result = call("jobs?perspective=PROFESSIONAL&page=$page&size=20", token = session.token)
        val items = result.getJSONArray("items")
        val jobs = (0 until items.length()).map { index ->
            val job = items.getJSONObject(index)
            val id = job.getString("id")
            val status = job.getString("status")
            val request = if (status == "CANCELLED" || status == "COMPLETED") null else {
                try {
                    call("jobs/$id/service-request", token = session.token)
                } catch (failure: ApiException) {
                    if (failure.statusCode != HttpURLConnection.HTTP_NOT_FOUND) throw failure
                    null
                }
            }
            RequestSummary(
                id = id,
                title = request?.getString("description") ?: "Trabajo asignado",
                requestedAt = Instant.parse(request?.getString("requestedAt") ?: job.getString("acceptedAt")),
                durationMinutes = request?.getInt("durationMinutes"),
                status = status,
            )
        }
        return RequestPage(jobs, result.getBoolean("hasNext"))
    }

    suspend fun publish(
        session: Session,
        description: String,
        scheduledAt: Instant,
        category: ServiceCategory = ServiceCategory.PLUMBING,
    ) {
        call(
            "service-requests", token = session.token,
            body = JSONObject()
                .put("categoryCode", category.name)
                .put("description", description)
                .put("latitude", 40.4168)
                .put("longitude", -3.7038)
                .put("requestedAt", scheduledAt.toString())
                .put("durationMinutes", 60)
                .put("budgetAmountCents", 5000)
                .put("currency", "EUR"),
        )
    }

    suspend fun accept(session: Session, id: String) {
        call("service-requests/$id/accept", token = session.token, body = JSONObject())
    }

    suspend fun cancel(session: Session, id: String) {
        call("service-requests/$id/cancel", token = session.token, body = JSONObject())
    }

    private suspend fun call(path: String, token: String? = null, body: JSONObject? = null): JSONObject =
        withContext(Dispatchers.IO) {
            val connection = URL("http://10.0.2.2:8081/api/v1/$path").openConnection() as HttpURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 8_000
                connection.readTimeout = 8_000
                connection.setRequestProperty("Accept", "application/json")
                token?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
                if (body != null) {
                    connection.requestMethod = "POST"
                    connection.doOutput = true
                    connection.setRequestProperty("Content-Type", "application/json")
                    connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                }
                when (val status = connection.responseCode) {
                    HttpURLConnection.HTTP_NO_CONTENT -> JSONObject()
                    in 200..299 -> connection.inputStream.bufferedReader().use { JSONObject(it.readText()) }
                    401 -> throw ApiException("Credenciales incorrectas o sesión caducada.")
                    403 -> throw ApiException("La cuenta no puede realizar esta operación.")
                    409 -> throw ApiException("La solicitud ya no está disponible o se solapa con una reserva.")
                    else -> throw ApiException("El servidor devolvió HTTP $status.", status)
                }
            } finally {
                connection.disconnect()
            }
        }
}

class ApiException(message: String, val statusCode: Int? = null) : Exception(message)
