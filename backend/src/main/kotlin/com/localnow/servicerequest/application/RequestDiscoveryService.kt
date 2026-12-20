package com.localnow.servicerequest.application

import com.localnow.professional.persistence.ProfessionalProfileRepository
import com.localnow.servicerequest.persistence.DiscoveredRequestProjection
import com.localnow.servicerequest.persistence.ServiceRequestRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Clock
import java.util.UUID

@Service
class RequestDiscoveryService(
    private val repository: ServiceRequestRepository,
    private val profiles: ProfessionalProfileRepository,
    private val clock: Clock = Clock.systemUTC(),
) {
    @Transactional(readOnly = true)
    fun discover(professionalId: UUID, page: Int, size: Int): List<DiscoveredRequestProjection> {
        if (!profiles.existsById(professionalId)) throw DiscoveryForbiddenException()
        if (page < 0 || size !in 1..100 || page.toLong() * size > 100_000) {
            throw InvalidServiceRequestException("Invalid discovery pagination")
        }
        return repository.discover(professionalId, clock.instant(), size + 1, page * size)
    }
}
