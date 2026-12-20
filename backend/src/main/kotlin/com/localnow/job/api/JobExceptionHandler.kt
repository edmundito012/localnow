package com.localnow.job.api

import com.localnow.identity.api.ApiError
import com.localnow.job.application.JobNotFoundException
import com.localnow.job.application.JobScheduleConflictException
import com.localnow.job.application.ProfessionalNotEligibleException
import com.localnow.job.application.ServiceRequestAlreadyClaimedException
import com.localnow.job.application.InvalidJobTransitionException
import com.localnow.job.application.JobTransitionForbiddenException
import com.localnow.job.application.InvalidJobPageException
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestControllerAdvice

@RestControllerAdvice
class JobExceptionHandler {

    @ExceptionHandler(JobScheduleConflictException::class)
    @ResponseStatus(HttpStatus.CONFLICT)
    fun handleScheduleConflict(exception: JobScheduleConflictException) =
        ApiError("JOB_SCHEDULE_CONFLICT", requireNotNull(exception.message))

    @ExceptionHandler(InvalidJobPageException::class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    fun handleInvalidPage(exception: InvalidJobPageException) =
        ApiError("INVALID_JOB_PAGE", requireNotNull(exception.message))

    @ExceptionHandler(InvalidJobTransitionException::class)
    @ResponseStatus(HttpStatus.CONFLICT)
    fun handleInvalidTransition(exception: InvalidJobTransitionException) =
        ApiError("INVALID_JOB_TRANSITION", requireNotNull(exception.message))

    @ExceptionHandler(JobTransitionForbiddenException::class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    fun handleForbiddenTransition(exception: JobTransitionForbiddenException) =
        ApiError("JOB_TRANSITION_FORBIDDEN", requireNotNull(exception.message))

    @ExceptionHandler(ProfessionalNotEligibleException::class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    fun handleNotEligible(exception: ProfessionalNotEligibleException) = ApiError(
        code = "PROFESSIONAL_NOT_ELIGIBLE",
        message = requireNotNull(exception.message),
    )

    @ExceptionHandler(ServiceRequestAlreadyClaimedException::class)
    @ResponseStatus(HttpStatus.CONFLICT)
    fun handleAlreadyClaimed(exception: ServiceRequestAlreadyClaimedException) = ApiError(
        code = "SERVICE_REQUEST_ALREADY_CLAIMED",
        message = requireNotNull(exception.message),
    )

    @ExceptionHandler(JobNotFoundException::class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    fun handleJobNotFound(exception: JobNotFoundException) = ApiError(
        code = "JOB_NOT_FOUND",
        message = requireNotNull(exception.message),
    )
}
