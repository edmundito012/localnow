package com.localnow.professional.persistence

import com.localnow.professional.domain.ProfessionalProfile
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.Instant
import java.util.UUID

interface ProfessionalProfileRepository : JpaRepository<ProfessionalProfile, UUID> {
    @Query(
        value = "SELECT user_id FROM professional_profile WHERE user_id = :userId FOR NO KEY UPDATE",
        nativeQuery = true,
    )
    fun lockForBooking(@Param("userId") userId: UUID): UUID?

    fun existsByPhone(phone: String): Boolean

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(
        value = """
            UPDATE professional_profile
            SET location = CAST(
                    ST_SetSRID(ST_MakePoint(:longitude, :latitude), 4326)
                    AS geography
                ),
                service_radius_m = :serviceRadiusMeters,
                updated_at = CURRENT_TIMESTAMP
            WHERE user_id = :userId
        """,
        nativeQuery = true,
    )
    fun updateServiceArea(
        @Param("userId") userId: UUID,
        @Param("latitude") latitude: Double,
        @Param("longitude") longitude: Double,
        @Param("serviceRadiusMeters") serviceRadiusMeters: Int,
    ): Int

    @Query(
        value = """
            SELECT
                p.user_id AS "userId",
                p.display_name AS "displayName",
                ST_Distance(
                    p.location,
                    CAST(
                        ST_SetSRID(ST_MakePoint(:longitude, :latitude), 4326)
                        AS geography
                    )
                ) AS "distanceMeters"
            FROM professional_profile p
            JOIN professional_service_category pc
                ON pc.professional_user_id = p.user_id
            JOIN service_category c
                ON c.code = pc.category_code
            WHERE p.location IS NOT NULL
              AND c.active = TRUE
              AND pc.category_code = :categoryCode
              AND ST_DWithin(
                    p.location,
                    CAST(
                        ST_SetSRID(ST_MakePoint(:longitude, :latitude), 4326)
                        AS geography
                    ),
                    LEAST(p.service_radius_m, :radiusMeters)
              )
            ORDER BY "distanceMeters"
            LIMIT 20
        """,
        nativeQuery = true,
    )
    fun searchNearby(
        @Param("latitude") latitude: Double,
        @Param("longitude") longitude: Double,
        @Param("radiusMeters") radiusMeters: Int,
        @Param("categoryCode") categoryCode: String,
    ): List<ProfessionalSearchProjection>

    @Query(
        value = """
            SELECT
                p.user_id AS "userId",
                p.display_name AS "displayName",
                ST_Distance(
                    p.location,
                    CAST(
                        ST_SetSRID(ST_MakePoint(:longitude, :latitude), 4326)
                        AS geography
                    )
                ) AS "distanceMeters"
            FROM professional_profile p
            JOIN professional_service_category pc
                ON pc.professional_user_id = p.user_id
            JOIN service_category c
                ON c.code = pc.category_code
            WHERE p.location IS NOT NULL
              AND p.time_zone IS NOT NULL
              AND c.active = TRUE
              AND pc.category_code = :categoryCode
              AND ST_DWithin(
                    p.location,
                    CAST(
                        ST_SetSRID(ST_MakePoint(:longitude, :latitude), 4326)
                        AS geography
                    ),
                    LEAST(p.service_radius_m, :radiusMeters)
              )
              AND EXISTS (
                    SELECT 1
                    FROM professional_availability a
                    WHERE a.professional_user_id = p.user_id
                      AND a.day_of_week = EXTRACT(
                            ISODOW FROM (
                                CAST(:availableAt AS timestamptz)
                                AT TIME ZONE p.time_zone
                            )
                      )
                      AND CAST(
                            CAST(:availableAt AS timestamptz)
                            AT TIME ZONE p.time_zone
                            AS time
                      ) >= a.start_time
                      AND CAST(
                            CAST(:availableAt AS timestamptz)
                            AT TIME ZONE p.time_zone
                            AS time
                      ) < a.end_time
                      AND (
                          :durationMinutes = 0 OR
                          CAST(:availableAt AS timestamptz) + :durationMinutes * INTERVAL '1 minute' <= (
                              (CAST(CAST(:availableAt AS timestamptz) AT TIME ZONE p.time_zone AS date) + a.end_time)
                              AT TIME ZONE p.time_zone
                          )
                      )
              )
              AND (
                  :durationMinutes = 0 OR NOT EXISTS (
                      SELECT 1
                      FROM job j
                      JOIN service_request booked ON booked.id = j.service_request_id
                      WHERE j.professional_user_id = p.user_id
                        AND j.status IN ('ACCEPTED', 'ON_THE_WAY', 'IN_PROGRESS')
                        AND booked.requested_at <
                            CAST(:availableAt AS timestamptz) + :durationMinutes * INTERVAL '1 minute'
                        AND CAST(:availableAt AS timestamptz) <
                            booked.requested_at + booked.duration_minutes * INTERVAL '1 minute'
                  )
              )
            ORDER BY "distanceMeters"
            LIMIT 20
        """,
        nativeQuery = true,
    )
    fun searchNearbyAvailable(
        @Param("latitude") latitude: Double,
        @Param("longitude") longitude: Double,
        @Param("radiusMeters") radiusMeters: Int,
        @Param("categoryCode") categoryCode: String,
        @Param("availableAt") availableAt: Instant,
        @Param("durationMinutes") durationMinutes: Int,
    ): List<ProfessionalSearchProjection>
}
