package com.localnow.job.domain

import org.junit.jupiter.api.Test
import org.assertj.core.api.Assertions.assertThat

class JobStatusTest {
    @Test
    fun `only explicit forward and cancellation transitions are permitted`() {
        val allowed = setOf(
            JobStatus.ACCEPTED to JobStatus.ON_THE_WAY,
            JobStatus.ACCEPTED to JobStatus.CANCELLED,
            JobStatus.ON_THE_WAY to JobStatus.IN_PROGRESS,
            JobStatus.ON_THE_WAY to JobStatus.CANCELLED,
            JobStatus.IN_PROGRESS to JobStatus.COMPLETED,
        )
        for (from in JobStatus.entries) {
            for (to in JobStatus.entries) {
                assertThat(from.canTransitionTo(to)).isEqualTo((from to to) in allowed)
            }
        }
    }
}
