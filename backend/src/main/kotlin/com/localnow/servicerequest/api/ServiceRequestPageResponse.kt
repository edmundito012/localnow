package com.localnow.servicerequest.api

import com.localnow.servicerequest.domain.ServiceRequest
import org.springframework.data.domain.Page

data class ServiceRequestPageResponse(
    val items: List<ServiceRequestResponse>,
    val page: Int,
    val size: Int,
    val totalElements: Long,
    val totalPages: Int,
    val hasNext: Boolean,
) {
    companion object {
        fun from(result: Page<ServiceRequest>) = ServiceRequestPageResponse(
            items = result.content.map { ServiceRequestResponse.from(it) },
            page = result.number,
            size = result.size,
            totalElements = result.totalElements,
            totalPages = result.totalPages,
            hasNext = result.hasNext(),
        )
    }
}
