package com.localnow.job.api

import com.localnow.job.domain.JobStatus

data class UpdateJobStatusRequest(val status: JobStatus)
