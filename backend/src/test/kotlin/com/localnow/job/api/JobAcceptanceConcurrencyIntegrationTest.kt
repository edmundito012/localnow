package com.localnow.job.api

import com.localnow.TestcontainersConfiguration
import com.localnow.job.persistence.JobRepository
import com.localnow.servicerequest.domain.ServiceRequestStatus
import com.localnow.servicerequest.persistence.ServiceRequestRepository
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.test.annotation.DirtiesContext
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.patch
import org.springframework.test.web.servlet.post
import org.springframework.test.web.servlet.put
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@Import(TestcontainersConfiguration::class)
@AutoConfigureMockMvc
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class JobAcceptanceConcurrencyIntegrationTest(
    @Autowired private val mockMvc: MockMvc,
    @Autowired private val jobRepository: JobRepository,
    @Autowired private val serviceRequestRepository: ServiceRequestRepository,
) {

    @Test
    fun `only one professional can atomically accept an open request`() {
        val zone = ZoneId.of("Europe/Madrid")
        val requestedAt = ZonedDateTime.of(
            LocalDate.now(zone).plusDays(3),
            LocalTime.of(11, 0),
            zone,
        ).toInstant()

        val firstToken = createProfessional(
            email = "race.first@example.com",
            phone = "+34600101010",
            requestedAt = requestedAt,
            zone = zone,
        )
        val secondToken = createProfessional(
            email = "race.second@example.com",
            phone = "+34600202020",
            requestedAt = requestedAt,
            zone = zone,
        )
        val customerToken = registerAndLogin(
            email = "race.customer@example.com",
            password = "a-secure-password",
        )
        val requestId = createRequest(customerToken, requestedAt)

        val start = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(2)

        try {
            val attempts = listOf(firstToken, secondToken).map { token ->
                executor.submit<Int> {
                    start.await(5, TimeUnit.SECONDS)
                    mockMvc.post("/api/v1/service-requests/$requestId/accept") {
                        header(HttpHeaders.AUTHORIZATION, "Bearer $token")
                    }.andReturn().response.status
                }
            }

            start.countDown()
            val statuses = attempts.map { it.get(15, TimeUnit.SECONDS) }

            assertThat(statuses).containsExactlyInAnyOrder(201, 409)
            assertThat(jobRepository.findAll().filter { it.serviceRequestId == UUID.fromString(requestId) }).hasSize(1)
            assertThat(
                serviceRequestRepository.findById(UUID.fromString(requestId)).orElseThrow().status,
            ).isEqualTo(ServiceRequestStatus.MATCHED)

            mockMvc.get("/api/v1/service-requests") {
                header(HttpHeaders.AUTHORIZATION, "Bearer $customerToken")
            }.andExpect {
                status { isOk() }
                jsonPath("$.items.length()") { value(1) }
                jsonPath("$.items[0].id") { value(requestId) }
                jsonPath("$.items[0].status") { value("MATCHED") }
            }
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun `job lifecycle enforces transitions and synchronizes service request`() {
        val zone = ZoneId.of("Europe/Madrid")
        val requestedAt = ZonedDateTime.of(
            LocalDate.now(zone).plusDays(3), LocalTime.of(11, 0), zone,
        ).toInstant()
        val professional = createProfessional("lifecycle.pro@example.com", "+34600303030", requestedAt, zone)
        val customer = registerAndLogin("lifecycle.customer@example.com", "a-secure-password")
        val outsider = registerAndLogin("lifecycle.outsider@example.com", "a-secure-password")
        val requestId = createRequest(customer, requestedAt)
        val jobId = acceptJob(requestId, professional)

        val otherProfessional = createProfessional(
            "lifecycle.other-pro@example.com", "+34600707070", requestedAt, zone,
        )
        val detailsPath = "/api/v1/jobs/$jobId/service-request"
        mockMvc.get(detailsPath).andExpect { status { isUnauthorized() } }
        for (token in listOf(customer, professional)) {
            mockMvc.get(detailsPath) {
                header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            }.andExpect {
                status { isOk() }
                jsonPath("$.id") { value(requestId) }
                jsonPath("$.latitude") { value(40.4170) }
                jsonPath("$.longitude") { value(-3.7040) }
                jsonPath("$.description") { value("Concurrent acceptance test") }
            }
        }
        mockMvc.get(detailsPath) {
            header(HttpHeaders.AUTHORIZATION, "Bearer $otherProfessional")
        }.andExpect { status { isNotFound() } }

        transition(jobId, outsider, "ON_THE_WAY", 404)
        transition(jobId, customer, "ON_THE_WAY", 403)
        transition(jobId, professional, "COMPLETED", 409)
        transition(jobId, professional, "ON_THE_WAY", 200)
        transition(jobId, professional, "ON_THE_WAY", 200)
        transition(jobId, professional, "IN_PROGRESS", 200)
        transition(jobId, customer, "CANCELLED", 409)
        transition(jobId, professional, "COMPLETED", 200)
        mockMvc.get(detailsPath) {
            header(HttpHeaders.AUTHORIZATION, "Bearer $professional")
        }.andExpect { status { isNotFound() } }
        mockMvc.get(detailsPath) {
            header(HttpHeaders.AUTHORIZATION, "Bearer $customer")
        }.andExpect { status { isOk() } }
        transition(jobId, professional, "CANCELLED", 409)

        assertThat(jobRepository.findById(UUID.fromString(jobId)).orElseThrow().status.name)
            .isEqualTo("COMPLETED")
        assertThat(serviceRequestRepository.findById(UUID.fromString(requestId)).orElseThrow().status)
            .isEqualTo(ServiceRequestStatus.COMPLETED)
    }

    @Test
    fun `customer can cancel an accepted job and close its request`() {
        val zone = ZoneId.of("Europe/Madrid")
        val requestedAt = ZonedDateTime.of(
            LocalDate.now(zone).plusDays(3), LocalTime.of(11, 0), zone,
        ).toInstant()
        val professional = createProfessional("cancel.pro@example.com", "+34600404040", requestedAt, zone)
        val customer = registerAndLogin("cancel.customer@example.com", "a-secure-password")
        val requestId = createRequest(customer, requestedAt)
        val jobId = acceptJob(requestId, professional)
        transition(jobId, customer, "CANCELLED", 200)
        mockMvc.get("/api/v1/jobs/$jobId/service-request") {
            header(HttpHeaders.AUTHORIZATION, "Bearer $professional")
        }.andExpect { status { isNotFound() } }
        transition(jobId, customer, "CANCELLED", 200)
        transition(jobId, professional, "ON_THE_WAY", 409)
        assertThat(serviceRequestRepository.findById(UUID.fromString(requestId)).orElseThrow().status)
            .isEqualTo(ServiceRequestStatus.CANCELLED)
    }

    @Test
    fun `job history is scoped to participant perspective and supports paging and status filtering`() {
        val zone = ZoneId.of("Europe/Madrid")
        val requestedAt = ZonedDateTime.of(
            LocalDate.now(zone).plusDays(3), LocalTime.of(11, 0), zone,
        ).toInstant()
        val professional = createProfessional("history.pro@example.com", "+34600505050", requestedAt, zone)
        val customer = registerAndLogin("history.customer@example.com", "a-secure-password")
        val outsider = registerAndLogin("history.outsider@example.com", "a-secure-password")

        val first = acceptJob(createRequest(customer, requestedAt), professional)
        val second = acceptJob(createRequest(customer, requestedAt.plusSeconds(3600)), professional)
        val unrelated = acceptJob(createRequest(outsider, requestedAt.plusSeconds(7200)), professional)
        transition(first, customer, "CANCELLED", 200)

        mockMvc.get("/api/v1/jobs?page=0&size=1") {
            header(HttpHeaders.AUTHORIZATION, "Bearer $customer")
        }.andExpect {
            status { isOk() }
            jsonPath("$.items.length()") { value(1) }
            jsonPath("$.items[0].id") { value(second) }
            jsonPath("$.totalElements") { value(2) }
            jsonPath("$.totalPages") { value(2) }
            jsonPath("$.hasNext") { value(true) }
        }
        mockMvc.get("/api/v1/jobs?page=1&size=1") {
            header(HttpHeaders.AUTHORIZATION, "Bearer $customer")
        }.andExpect {
            status { isOk() }
            jsonPath("$.items[0].id") { value(first) }
            jsonPath("$.hasNext") { value(false) }
        }
        mockMvc.get("/api/v1/jobs?perspective=PROFESSIONAL&status=ACCEPTED") {
            header(HttpHeaders.AUTHORIZATION, "Bearer $professional")
        }.andExpect {
            status { isOk() }
            jsonPath("$.totalElements") { value(2) }
            jsonPath("$.items[0].id") { value(unrelated) }
            jsonPath("$.items[1].id") { value(second) }
        }
        mockMvc.get("/api/v1/jobs?status=CANCELLED") {
            header(HttpHeaders.AUTHORIZATION, "Bearer $customer")
        }.andExpect {
            status { isOk() }
            jsonPath("$.totalElements") { value(1) }
            jsonPath("$.items[0].id") { value(first) }
        }
        mockMvc.get("/api/v1/jobs?perspective=PROFESSIONAL") {
            header(HttpHeaders.AUTHORIZATION, "Bearer $outsider")
        }.andExpect {
            status { isOk() }
            jsonPath("$.totalElements") { value(0) }
        }
        mockMvc.get("/api/v1/jobs") {
            header(HttpHeaders.AUTHORIZATION, "Bearer $outsider")
        }.andExpect {
            status { isOk() }
            jsonPath("$.totalElements") { value(1) }
            jsonPath("$.items[0].id") { value(unrelated) }
        }
        mockMvc.get("/api/v1/jobs?status=COMPLETED") {
            header(HttpHeaders.AUTHORIZATION, "Bearer $customer")
        }.andExpect {
            status { isOk() }
            jsonPath("$.totalElements") { value(0) }
        }
    }

    @Test
    fun `job history requires authentication and bounds pagination`() {
        val customer = registerAndLogin("history.bounds@example.com", "a-secure-password")
        mockMvc.get("/api/v1/jobs").andExpect { status { isUnauthorized() } }
        for (query in listOf("page=-1", "size=0", "size=101", "page=2147483647&size=100")) {
            mockMvc.get("/api/v1/jobs?$query") {
                header(HttpHeaders.AUTHORIZATION, "Bearer $customer")
            }.andExpect {
                status { isBadRequest() }
                jsonPath("$.code") { value("INVALID_JOB_PAGE") }
            }
        }
    }

    @Test
    fun `discovery exposes only eligible open requests without private location fields`() {
        val zone = ZoneId.of("Europe/Madrid")
        val requestedAt = ZonedDateTime.of(
            LocalDate.now(zone).plusDays(3), LocalTime.of(11, 0), zone,
        ).toInstant()
        val professional = createProfessional("discovery.pro@example.com", "+34600606060", requestedAt, zone)
        val customer = registerAndLogin("discovery.customer@example.com", "a-secure-password")
        mockMvc.put("/api/v1/professionals/me/location") {
            header(HttpHeaders.AUTHORIZATION, "Bearer $professional")
            contentType = MediaType.APPLICATION_JSON
            content = """{"latitude":39.9,"longitude":-3.7038,"serviceRadiusMeters":10000}"""
        }.andExpect { status { isNoContent() } }
        val first = createRequest(customer, requestedAt, latitude = 39.9)
        val second = createRequest(customer, requestedAt.plusSeconds(3600), latitude = 39.9)
        createRequest(customer, requestedAt, category = "ELECTRICAL", latitude = 39.9)
        createRequest(customer, requestedAt, latitude = 41.0)
        createRequest(customer, requestedAt.plusSeconds(5 * 3600), latitude = 39.9)
        createRequest(professional, requestedAt, latitude = 39.9)

        mockMvc.get("/api/v1/service-requests/discover") {
            header(HttpHeaders.AUTHORIZATION, "Bearer $customer")
        }.andExpect { status { isForbidden() } }

        mockMvc.get("/api/v1/service-requests/discover?size=1") {
            header(HttpHeaders.AUTHORIZATION, "Bearer $professional")
        }.andExpect {
            status { isOk() }
            jsonPath("$.items.length()") { value(1) }
            jsonPath("$.items[0].requestId") { value(first) }
            jsonPath("$.items[0].latitude") { doesNotExist() }
            jsonPath("$.items[0].longitude") { doesNotExist() }
            jsonPath("$.items[0].customerUserId") { doesNotExist() }
            jsonPath("$.hasNext") { value(true) }
        }
        mockMvc.get("/api/v1/service-requests/discover?page=1&size=1") {
            header(HttpHeaders.AUTHORIZATION, "Bearer $professional")
        }.andExpect {
            status { isOk() }
            jsonPath("$.items[0].requestId") { value(second) }
            jsonPath("$.hasNext") { value(false) }
        }
        acceptJob(first, professional)
        mockMvc.get("/api/v1/service-requests/discover") {
            header(HttpHeaders.AUTHORIZATION, "Bearer $professional")
        }.andExpect {
            status { isOk() }
            jsonPath("$.items.length()") { value(1) }
            jsonPath("$.items[0].requestId") { value(second) }
        }
        mockMvc.get("/api/v1/service-requests/discover?size=101") {
            header(HttpHeaders.AUTHORIZATION, "Bearer $professional")
        }.andExpect { status { isBadRequest() } }
    }

    @Test
    fun `one professional cannot accept two concurrent jobs with overlapping intervals`() {
        val zone = ZoneId.of("Europe/Madrid")
        val requestedAt = ZonedDateTime.of(
            LocalDate.now(zone).plusDays(3), LocalTime.of(11, 0), zone,
        ).toInstant()
        val professional = createProfessional("slot.pro@example.com", "+34600808080", requestedAt, zone)
        val customer = registerAndLogin("slot.customer@example.com", "a-secure-password")
        val requests = listOf(
            createRequest(customer, requestedAt, durationMinutes = 30),
            createRequest(customer, requestedAt.plusSeconds(15 * 60), durationMinutes = 30),
        )
        val start = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(2)

        try {
            val attempts = requests.map { requestId ->
                executor.submit<org.springframework.mock.web.MockHttpServletResponse> {
                    check(start.await(5, TimeUnit.SECONDS))
                    mockMvc.post("/api/v1/service-requests/$requestId/accept") {
                        header(HttpHeaders.AUTHORIZATION, "Bearer $professional")
                    }.andReturn().response
                }
            }
            start.countDown()
            val responses = attempts.map { it.get(15, TimeUnit.SECONDS) }
            assertThat(responses.map { it.status }).containsExactlyInAnyOrder(201, 409)
            val conflictIndex = responses.indexOfFirst { it.status == 409 }
            assertThat(responses[conflictIndex].contentAsString).contains("JOB_SCHEDULE_CONFLICT")

            val rejectedRequest = requests[conflictIndex]
            assertThat(serviceRequestRepository.findById(UUID.fromString(rejectedRequest)).orElseThrow().status)
                .isEqualTo(ServiceRequestStatus.OPEN)
            mockMvc.get("/api/v1/service-requests/discover") {
                header(HttpHeaders.AUTHORIZATION, "Bearer $professional")
            }.andExpect {
                status { isOk() }
                jsonPath("$.items[?(@.requestId == '$rejectedRequest')]") { isEmpty() }
            }

            val candidatesPath = "/api/v1/service-requests/$rejectedRequest/candidates"
            val bookedProfessional = "$[?(@.displayName == 'slot.pro@example.com')]"
            mockMvc.get(candidatesPath) {
                header(HttpHeaders.AUTHORIZATION, "Bearer $customer")
            }.andExpect {
                status { isOk() }
                jsonPath(bookedProfessional) { isEmpty() }
            }

            val acceptedJob = responses.single { it.status == 201 }.contentAsString
                .substringAfter("\"id\":\"").substringBefore("\"")
            transition(acceptedJob, customer, "CANCELLED", 200)
            mockMvc.get(candidatesPath) {
                header(HttpHeaders.AUTHORIZATION, "Bearer $customer")
            }.andExpect {
                status { isOk() }
                jsonPath(bookedProfessional) { isNotEmpty() }
            }
            acceptJob(rejectedRequest, professional)
            val rejectedStart = requestedAt.plusSeconds(conflictIndex * 15L * 60)
            acceptJob(createRequest(customer, rejectedStart.plusSeconds(30 * 60)), professional)
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun `request duration must fit within a professional availability window`() {
        val zone = ZoneId.of("Europe/Madrid")
        val requestedAt = ZonedDateTime.of(
            LocalDate.now(zone).plusDays(3), LocalTime.of(13, 30), zone,
        ).toInstant()
        val professional = createProfessional("window.pro@example.com", "+34600909090", requestedAt, zone)
        val customer = registerAndLogin("window.customer@example.com", "a-secure-password")
        // Keep discovery results independent of requests created by other tests.
        mockMvc.put("/api/v1/professionals/me/location") {
            header(HttpHeaders.AUTHORIZATION, "Bearer $professional")
            contentType = MediaType.APPLICATION_JSON
            content = """{"latitude":39.3,"longitude":-3.7038,"serviceRadiusMeters":10000}"""
        }.andExpect { status { isNoContent() } }
        val fits = createRequest(customer, requestedAt, latitude = 39.3, durationMinutes = 30)
        val exceeds = createRequest(customer, requestedAt, latitude = 39.3, durationMinutes = 31)

        for ((requestId, expectedCount) in listOf(fits to 1, exceeds to 0)) {
            mockMvc.get("/api/v1/service-requests/$requestId/candidates") {
                header(HttpHeaders.AUTHORIZATION, "Bearer $customer")
            }.andExpect {
                status { isOk() }
                jsonPath("$.length()") { value(expectedCount) }
            }
        }
        mockMvc.get("/api/v1/service-requests/discover") {
            header(HttpHeaders.AUTHORIZATION, "Bearer $professional")
        }.andExpect {
            status { isOk() }
            jsonPath("$.items.length()") { value(1) }
            jsonPath("$.items[0].requestId") { value(fits) }
        }
        mockMvc.post("/api/v1/service-requests/$exceeds/accept") {
            header(HttpHeaders.AUTHORIZATION, "Bearer $professional")
        }.andExpect {
            status { isForbidden() }
            jsonPath("$.code") { value("PROFESSIONAL_NOT_ELIGIBLE") }
        }
        acceptJob(fits, professional)
    }

    @Test
    fun `customers can list and cancel only their own open service requests`() {
        val requestedAt = java.time.Instant.now().plusSeconds(86_400)
        val customer = registerAndLogin("requests.owner@example.com", "a-secure-password")
        val outsider = registerAndLogin("requests.outsider@example.com", "a-secure-password")
        val first = createRequest(customer, requestedAt)
        val second = createRequest(customer, requestedAt)
        createRequest(outsider, requestedAt)
        val cancelPath = "/api/v1/service-requests/$second/cancel"

        mockMvc.get("/api/v1/service-requests").andExpect { status { isUnauthorized() } }
        mockMvc.get("/api/v1/service-requests?size=101") {
            header(HttpHeaders.AUTHORIZATION, "Bearer $customer")
        }.andExpect { status { isBadRequest() } }
        mockMvc.post(cancelPath) {
            header(HttpHeaders.AUTHORIZATION, "Bearer $outsider")
        }.andExpect { status { isNotFound() } }
        mockMvc.post(cancelPath) {
            header(HttpHeaders.AUTHORIZATION, "Bearer $customer")
        }.andExpect { status { isNoContent() } }
        mockMvc.post(cancelPath) {
            header(HttpHeaders.AUTHORIZATION, "Bearer $customer")
        }.andExpect { status { isConflict() } }

        mockMvc.get("/api/v1/service-requests?size=1") {
            header(HttpHeaders.AUTHORIZATION, "Bearer $customer")
        }.andExpect {
            status { isOk() }
            jsonPath("$.items.length()") { value(1) }
            jsonPath("$.items[0].id") { value(second) }
            jsonPath("$.items[0].status") { value("CANCELLED") }
            jsonPath("$.totalElements") { value(2) }
            jsonPath("$.hasNext") { value(true) }
        }
        mockMvc.get("/api/v1/service-requests?page=1&size=1") {
            header(HttpHeaders.AUTHORIZATION, "Bearer $customer")
        }.andExpect {
            status { isOk() }
            jsonPath("$.items[0].id") { value(first) }
            jsonPath("$.hasNext") { value(false) }
        }
    }

    @Test
    fun `owner cancellation and professional acceptance cannot both succeed`() {
        val zone = ZoneId.of("Europe/Madrid")
        val requestedAt = ZonedDateTime.of(
            LocalDate.now(zone).plusDays(3), LocalTime.of(11, 0), zone,
        ).toInstant()
        val professional = createProfessional("cancel-race.pro@example.com", "+34600909091", requestedAt, zone)
        val customer = registerAndLogin("cancel-race.owner@example.com", "a-secure-password")
        val requestId = createRequest(customer, requestedAt)
        val start = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(2)

        try {
            val accept = executor.submit<Int> {
                check(start.await(5, TimeUnit.SECONDS))
                mockMvc.post("/api/v1/service-requests/$requestId/accept") {
                    header(HttpHeaders.AUTHORIZATION, "Bearer $professional")
                }.andReturn().response.status
            }
            val cancel = executor.submit<Int> {
                check(start.await(5, TimeUnit.SECONDS))
                mockMvc.post("/api/v1/service-requests/$requestId/cancel") {
                    header(HttpHeaders.AUTHORIZATION, "Bearer $customer")
                }.andReturn().response.status
            }
            start.countDown()
            val acceptStatus = accept.get(15, TimeUnit.SECONDS)
            val cancelStatus = cancel.get(15, TimeUnit.SECONDS)
            val id = UUID.fromString(requestId)
            val persisted = serviceRequestRepository.findById(id).orElseThrow()
            val jobs = jobRepository.findAll().filter { it.serviceRequestId == id }

            if (acceptStatus == 201) {
                assertThat(cancelStatus).isEqualTo(409)
                assertThat(persisted.status).isEqualTo(ServiceRequestStatus.MATCHED)
                assertThat(jobs).hasSize(1)
            } else {
                assertThat(acceptStatus).isEqualTo(409)
                assertThat(cancelStatus).isEqualTo(204)
                assertThat(persisted.status).isEqualTo(ServiceRequestStatus.CANCELLED)
                assertThat(jobs).isEmpty()
            }
        } finally {
            executor.shutdownNow()
        }
    }

    private fun acceptJob(requestId: String, token: String): String =
        mockMvc.post("/api/v1/service-requests/$requestId/accept") {
            header(HttpHeaders.AUTHORIZATION, "Bearer $token")
        }.andExpect {
            status { isCreated() }
        }.andReturn().response.contentAsString
            .substringAfter("\"id\":\"").substringBefore("\"")

    private fun transition(jobId: String, token: String, target: String, expected: Int) {
        mockMvc.patch("/api/v1/jobs/$jobId/status") {
            header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            contentType = MediaType.APPLICATION_JSON
            content = """{"status":"$target"}"""
        }.andExpect {
            status { isEqualTo(expected) }
        }
    }

    private fun createProfessional(
        email: String,
        phone: String,
        requestedAt: java.time.Instant,
        zone: ZoneId,
    ): String {
        val credentials = credentials(email, "a-secure-password")
        register(credentials)
        var token = login(credentials)

        mockMvc.post("/api/v1/professionals/me") {
            header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            contentType = MediaType.APPLICATION_JSON
            content = """
                {
                  "displayName": "$email",
                  "phone": "$phone"
                }
            """.trimIndent()
        }.andExpect {
            status { isCreated() }
        }

        token = login(credentials)

        mockMvc.put("/api/v1/professionals/me/categories") {
            header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            contentType = MediaType.APPLICATION_JSON
            content = """{"categoryCodes":["PLUMBING"]}"""
        }.andExpect {
            status { isOk() }
        }

        mockMvc.put("/api/v1/professionals/me/location") {
            header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            contentType = MediaType.APPLICATION_JSON
            content = """
                {
                  "latitude": 40.4168,
                  "longitude": -3.7038,
                  "serviceRadiusMeters": 10000
                }
            """.trimIndent()
        }.andExpect {
            status { isNoContent() }
        }

        val day = requestedAt.atZone(zone).dayOfWeek.name
        mockMvc.put("/api/v1/professionals/me/availability") {
            header(HttpHeaders.AUTHORIZATION, "Bearer $token")
            contentType = MediaType.APPLICATION_JSON
            content = """
                {
                  "timeZone": "Europe/Madrid",
                  "slots": [{
                    "dayOfWeek": "$day",
                    "startTime": "09:00:00",
                    "endTime": "14:00:00"
                  }]
                }
            """.trimIndent()
        }.andExpect {
            status { isOk() }
        }

        return token
    }

    private fun createRequest(
        customerToken: String,
        requestedAt: java.time.Instant,
        category: String = "PLUMBING",
        latitude: Double = 40.4170,
        durationMinutes: Int? = null,
    ): String {
        val body = mockMvc.post("/api/v1/service-requests") {
            header(HttpHeaders.AUTHORIZATION, "Bearer $customerToken")
            contentType = MediaType.APPLICATION_JSON
            content = """
                {
                  "categoryCode": "$category",
                  "description": "Concurrent acceptance test",
                  "latitude": $latitude,
                  "longitude": -3.7040,
                  "requestedAt": "$requestedAt",
                  ${durationMinutes?.let { "\"durationMinutes\": $it," }.orEmpty()}
                  "budgetAmountCents": 12000,
                  "currency": "EUR"
                }
            """.trimIndent()
        }.andExpect {
            status { isCreated() }
        }.andReturn().response.contentAsString

        return body.substringAfter("\"id\":\"").substringBefore("\"")
    }

    private fun registerAndLogin(email: String, password: String): String {
        val body = credentials(email, password)
        register(body)
        return login(body)
    }

    private fun register(body: String) {
        mockMvc.post("/api/v1/auth/register") {
            contentType = MediaType.APPLICATION_JSON
            content = body
        }.andExpect {
            status { isCreated() }
        }
    }

    private fun login(body: String): String {
        val response = mockMvc.post("/api/v1/auth/login") {
            contentType = MediaType.APPLICATION_JSON
            content = body
        }.andExpect {
            status { isOk() }
        }.andReturn().response.contentAsString

        return response
            .substringAfter("\"accessToken\":\"")
            .substringBefore("\"")
            .also { require(it.isNotBlank()) }
    }

    private fun credentials(email: String, password: String) = """
        {
          "email": "$email",
          "password": "$password"
        }
    """.trimIndent()
}
