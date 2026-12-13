package com.localnow.job.api

import com.localnow.job.domain.Job
import org.springframework.data.domain.Page

data class JobPageResponse(
    val items: List<JobResponse>,
    val page: Int,
    val size: Int,
    val totalElements: Long,
    val totalPages: Int,
    val hasNext: Boolean,
) {
    companion object {
        fun from(result: Page<Job>) = JobPageResponse(
            items = result.content.map { JobResponse.from(it) },
            page = result.number,
            size = result.size,
            totalElements = result.totalElements,
            totalPages = result.totalPages,
            hasNext = result.hasNext(),
        )
    }
}
