package com.localnow.job.application

class JobTransitionForbiddenException : RuntimeException("Only the assigned professional can advance this job")
