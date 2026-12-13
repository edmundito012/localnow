package com.localnow.job.persistence

import com.localnow.job.domain.Job
import com.localnow.job.domain.JobStatus
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.util.UUID

interface JobRepository : JpaRepository<Job, UUID> {
    fun findByCustomerUserId(customerUserId: UUID, pageable: Pageable): Page<Job>
    fun findByCustomerUserIdAndStatus(customerUserId: UUID, status: JobStatus, pageable: Pageable): Page<Job>
    fun findByProfessionalUserId(professionalUserId: UUID, pageable: Pageable): Page<Job>
    fun findByProfessionalUserIdAndStatus(professionalUserId: UUID, status: JobStatus, pageable: Pageable): Page<Job>

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select j from Job j where j.id = :id")
    fun findForUpdate(@Param("id") id: UUID): Job?
}
