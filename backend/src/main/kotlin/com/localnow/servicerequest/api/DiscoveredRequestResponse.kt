package com.localnow.servicerequest.api

import com.localnow.servicerequest.persistence.DiscoveredRequestProjection
import java.time.Instant
import java.util.UUID

data class DiscoveredRequestResponse(
    val requestId: UUID,
    val categoryCode: String,
    val requestedAt: Instant,
    val durationMinutes: Int,
    val budgetAmountCents: Long,
    val currency: String,
    val distanceKmUpperBound: Int,
) {
    companion object {
        fun from(row: DiscoveredRequestProjection) = DiscoveredRequestResponse(
            row.getRequestId(), row.getCategoryCode(), Instant.parse(row.getRequestedAtUtc()),
            row.getDurationMinutes(), row.getBudgetAmountCents(), row.getCurrency(), row.getDistanceKmUpperBound(),
        )
    }
}

data class RequestDiscoveryResponse(
    val items: List<DiscoveredRequestResponse>,
    val page: Int,
    val size: Int,
    val hasNext: Boolean,
)
