package com.localnow.servicerequest.persistence

import com.localnow.servicerequest.domain.ServiceRequest
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.Instant
import java.util.UUID

private const val ELIGIBLE_REQUESTS = """
    FROM service_request r
    JOIN professional_profile p ON p.user_id = :professionalId
    JOIN professional_service_category pc
        ON pc.professional_user_id = p.user_id AND pc.category_code = r.category_code
    JOIN service_category c ON c.code = r.category_code
    WHERE r.customer_user_id <> p.user_id
      AND r.requested_at > :now
      AND c.active = TRUE
      AND p.location IS NOT NULL
      AND p.time_zone IS NOT NULL
      AND ST_DWithin(r.location, p.location, LEAST(p.service_radius_m, 50000))
      AND EXISTS (
          SELECT 1 FROM professional_availability a
          WHERE a.professional_user_id = p.user_id
            AND a.day_of_week = EXTRACT(ISODOW FROM (r.requested_at AT TIME ZONE p.time_zone))
            AND CAST(r.requested_at AT TIME ZONE p.time_zone AS time) >= a.start_time
            AND CAST(r.requested_at AT TIME ZONE p.time_zone AS time) < a.end_time
            AND r.requested_at + r.duration_minutes * INTERVAL '1 minute' <= (
                (CAST(r.requested_at AT TIME ZONE p.time_zone AS date) + a.end_time)
                AT TIME ZONE p.time_zone
            )
      )
"""

private const val OVERLAPPING_ACTIVE_BOOKING = """
    SELECT 1
    FROM job j
    JOIN service_request booked ON booked.id = j.service_request_id
    WHERE j.professional_user_id = :professionalId
      AND booked.requested_at < r.requested_at + r.duration_minutes * INTERVAL '1 minute'
      AND r.requested_at < booked.requested_at + booked.duration_minutes * INTERVAL '1 minute'
      AND j.status IN ('ACCEPTED', 'ON_THE_WAY', 'IN_PROGRESS')
"""

interface ServiceRequestRepository : JpaRepository<ServiceRequest, UUID> {

    fun findByCustomerUserId(customerUserId: UUID, pageable: Pageable): Page<ServiceRequest>

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
        value = """
            UPDATE service_request
            SET status = 'CANCELLED', updated_at = :cancelledAt
            WHERE id = :requestId AND customer_user_id = :customerUserId AND status = 'OPEN'
        """,
        nativeQuery = true,
    )
    fun cancelIfOpen(
        @Param("requestId") requestId: UUID,
        @Param("customerUserId") customerUserId: UUID,
        @Param("cancelledAt") cancelledAt: Instant,
    ): Int

    @Query(
        value = """
            SELECT r.id AS "requestId", r.category_code AS "categoryCode",
                   TO_CHAR(r.requested_at AT TIME ZONE 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"') AS "requestedAtUtc",
                   r.duration_minutes AS "durationMinutes",
                   r.budget_amount_cents AS "budgetAmountCents",
                   r.currency AS "currency",
                   CAST(CEIL(ST_Distance(r.location, p.location) / 1000.0) AS integer) AS "distanceKmUpperBound"
        """ + ELIGIBLE_REQUESTS + """
            AND r.status = 'OPEN'
            AND NOT EXISTS (
        """ + OVERLAPPING_ACTIVE_BOOKING + """
            )
            ORDER BY r.requested_at ASC, r.id ASC
            LIMIT :limit OFFSET :offset
        """,
        nativeQuery = true,
    )
    fun discover(
        @Param("professionalId") professionalId: UUID,
        @Param("now") now: Instant,
        @Param("limit") limit: Int,
        @Param("offset") offset: Int,
    ): List<DiscoveredRequestProjection>

    @Query(
        value = "SELECT EXISTS (SELECT 1 " + ELIGIBLE_REQUESTS + " AND r.id = :requestId)",
        nativeQuery = true,
    )
    fun isEligibleProfessional(
        @Param("requestId") requestId: UUID,
        @Param("professionalId") professionalId: UUID,
        @Param("now") now: Instant,
    ): Boolean

    @Query(
        value = "SELECT EXISTS (SELECT 1 FROM service_request r WHERE r.id = :requestId AND EXISTS (" +
            OVERLAPPING_ACTIVE_BOOKING + "))",
        nativeQuery = true,
    )
    fun hasOverlappingActiveBooking(
        @Param("requestId") requestId: UUID,
        @Param("professionalId") professionalId: UUID,
    ): Boolean

    @Modifying(flushAutomatically = true)
    @Query("""
        UPDATE ServiceRequest r SET r.status = :target, r.updatedAt = :now
        WHERE r.id = :id AND r.status = :expected
    """)
    fun transitionStatus(
        @Param("id") id: UUID,
        @Param("expected") expected: com.localnow.servicerequest.domain.ServiceRequestStatus,
        @Param("target") target: com.localnow.servicerequest.domain.ServiceRequestStatus,
        @Param("now") now: Instant,
    ): Int

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
        value = """
            UPDATE service_request
            SET status = 'MATCHED',
                updated_at = :acceptedAt
            WHERE id = :requestId
              AND status = 'OPEN'
        """,
        nativeQuery = true,
    )
    fun claimIfOpen(
        @Param("requestId") requestId: UUID,
        @Param("acceptedAt") acceptedAt: Instant,
    ): Int
}
