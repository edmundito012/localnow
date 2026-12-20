package com.localnow.job.api

import com.localnow.job.application.JobService
import com.localnow.job.application.JobPerspective
import com.localnow.job.domain.JobStatus
import com.localnow.servicerequest.api.ServiceRequestResponse
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.http.HttpStatus
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

@RestController
@RequestMapping("/api/v1")
class JobController(
    private val jobService: JobService,
) {

    @PostMapping("/service-requests/{requestId}/accept")
    @ResponseStatus(HttpStatus.CREATED)
    fun accept(
        @AuthenticationPrincipal jwt: Jwt,
        @PathVariable requestId: UUID,
    ): JobResponse =
        JobResponse.from(
            jobService.accept(
                requestId = requestId,
                professionalUserId = UUID.fromString(jwt.subject),
            ),
        )

    @PatchMapping("/jobs/{jobId}/status")
    fun transition(
        @AuthenticationPrincipal jwt: Jwt,
        @PathVariable jobId: UUID,
        @RequestBody request: UpdateJobStatusRequest,
    ): JobResponse = JobResponse.from(
        jobService.transition(jobId, UUID.fromString(jwt.subject), request.status),
    )

    @GetMapping("/jobs")
    fun list(
        @AuthenticationPrincipal jwt: Jwt,
        @RequestParam(defaultValue = "CUSTOMER") perspective: JobPerspective,
        @RequestParam(required = false) status: JobStatus?,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
    ): JobPageResponse = JobPageResponse.from(
        jobService.list(UUID.fromString(jwt.subject), perspective, status, page, size),
    )

    @GetMapping("/jobs/{jobId}/service-request")
    fun getServiceRequest(
        @AuthenticationPrincipal jwt: Jwt,
        @PathVariable jobId: UUID,
    ): ServiceRequestResponse = ServiceRequestResponse.from(
        jobService.getServiceRequest(jobId, UUID.fromString(jwt.subject)),
    )

    @GetMapping("/jobs/{jobId}")
    fun get(
        @AuthenticationPrincipal jwt: Jwt,
        @PathVariable jobId: UUID,
    ): JobResponse =
        JobResponse.from(
            jobService.get(
                jobId = jobId,
                authenticatedUserId = UUID.fromString(jwt.subject),
            ),
        )
}
