package com.localnow.job.domain

enum class JobStatus {
    ACCEPTED,
    ON_THE_WAY,
    IN_PROGRESS,
    COMPLETED,
    CANCELLED;

    fun canTransitionTo(target: JobStatus): Boolean = when (this) {
        ACCEPTED -> target == ON_THE_WAY || target == CANCELLED
        ON_THE_WAY -> target == IN_PROGRESS || target == CANCELLED
        IN_PROGRESS -> target == COMPLETED
        COMPLETED, CANCELLED -> false
    }
}
