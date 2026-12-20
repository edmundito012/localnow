package com.localnow.servicerequest.persistence

import java.util.UUID

interface DiscoveredRequestProjection {
    fun getRequestId(): UUID
    fun getCategoryCode(): String
    fun getRequestedAtUtc(): String
    fun getBudgetAmountCents(): Long
    fun getCurrency(): String
    fun getDistanceKmUpperBound(): Int
}
