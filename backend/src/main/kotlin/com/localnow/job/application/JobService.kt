package com.localnow.job.application

import com.localnow.job.domain.JobStatus
import com.localnow.servicerequest.domain.ServiceRequest
import com.localnow.servicerequest.domain.ServiceRequestStatus
import com.localnow.job.domain.Job
import com.localnow.job.persistence.JobRepository
import com.localnow.professional.persistence.ProfessionalProfileRepository
import com.localnow.servicerequest.application.ServiceRequestNotFoundException
import com.localnow.servicerequest.persistence.ServiceRequestRepository
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.util.UUID

@Service
class JobService(
    private val jobRepository: JobRepository,
    private val serviceRequestRepository: ServiceRequestRepository,
    private val professionalProfileRepository: ProfessionalProfileRepository,
    private val clock: Clock = Clock.systemUTC(),
) {

    @Transactional
    fun accept(requestId: UUID, professionalUserId: UUID): Job {
        val request = serviceRequestRepository.findById(requestId)
            .orElseThrow { ServiceRequestNotFoundException() }

        // Serialize acceptances by the same professional, including different requests.
        if (professionalProfileRepository.lockForBooking(professionalUserId) == null) {
            throw ProfessionalNotEligibleException()
        }
        val now = clock.instant()
        if (!serviceRequestRepository.isEligibleProfessional(requestId, professionalUserId, now)) {
            throw ProfessionalNotEligibleException()
        }

        if (serviceRequestRepository.claimIfOpen(requestId, now) != 1) {
            throw ServiceRequestAlreadyClaimedException()
        }

        if (serviceRequestRepository.hasActiveBookingAtRequestTime(requestId, professionalUserId)) {
            throw JobScheduleConflictException()
        }

        return jobRepository.save(
            Job.accepted(
                request = request,
                professionalUserId = professionalUserId,
                now = now,
            ),
        )
    }

    @Transactional
    fun transition(jobId: UUID, actorId: UUID, target: JobStatus): Job {
        val job = jobRepository.findForUpdate(jobId) ?: throw JobNotFoundException()
        val isProfessional = actorId == job.professionalUserId
        val isCustomer = actorId == job.customerUserId
        if (!isProfessional && !isCustomer) throw JobNotFoundException()

        // Both participants can cancel before work starts; only the assigned
        // professional can advance the job.
        if (!isProfessional && target != JobStatus.CANCELLED) {
            throw JobTransitionForbiddenException()
        }
        if (job.status == target) return job
        if (!job.status.canTransitionTo(target)) throw InvalidJobTransitionException()

        val now = clock.instant()
        job.transitionTo(target, now)
        val terminalRequestStatus = when (target) {
            JobStatus.COMPLETED -> ServiceRequestStatus.COMPLETED
            JobStatus.CANCELLED -> ServiceRequestStatus.CANCELLED
            else -> null
        }
        if (terminalRequestStatus != null &&
            serviceRequestRepository.transitionStatus(
                job.serviceRequestId, ServiceRequestStatus.MATCHED, terminalRequestStatus, now,
            ) != 1
        ) {
            throw InvalidJobTransitionException()
        }
        return job
    }

    @Transactional(readOnly = true)
    fun list(
        actorId: UUID,
        perspective: JobPerspective,
        status: JobStatus?,
        page: Int,
        size: Int,
    ): Page<Job> {
        if (page < 0 || size !in 1..100 || page.toLong() * size > 100_000) {
            throw InvalidJobPageException()
        }
        val pageable = PageRequest.of(page, size, Sort.by(Sort.Order.desc("acceptedAt"), Sort.Order.desc("id")))
        return when (perspective) {
            JobPerspective.CUSTOMER -> if (status == null) {
                jobRepository.findByCustomerUserId(actorId, pageable)
            } else {
                jobRepository.findByCustomerUserIdAndStatus(actorId, status, pageable)
            }
            JobPerspective.PROFESSIONAL -> if (status == null) {
                jobRepository.findByProfessionalUserId(actorId, pageable)
            } else {
                jobRepository.findByProfessionalUserIdAndStatus(actorId, status, pageable)
            }
        }
    }

    @Transactional(readOnly = true)
    fun getServiceRequest(jobId: UUID, actorId: UUID): ServiceRequest {
        val job = get(jobId, actorId)
        if (actorId == job.professionalUserId &&
            (job.status == JobStatus.CANCELLED || job.status == JobStatus.COMPLETED)
        ) {
            throw JobNotFoundException()
        }
        return serviceRequestRepository.findById(job.serviceRequestId)
            .orElseThrow { ServiceRequestNotFoundException() }
    }

    @Transactional(readOnly = true)
    fun get(jobId: UUID, authenticatedUserId: UUID): Job {
        val job = jobRepository.findById(jobId)
            .orElseThrow { JobNotFoundException() }

        if (
            authenticatedUserId != job.customerUserId &&
            authenticatedUserId != job.professionalUserId
        ) {
            throw JobNotFoundException()
        }

        return job
    }
}
