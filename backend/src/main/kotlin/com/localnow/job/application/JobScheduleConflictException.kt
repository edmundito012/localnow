package com.localnow.job.application

class JobScheduleConflictException : RuntimeException("Professional already has an active job at the requested time")
