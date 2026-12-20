package com.localnow.job.application

class JobScheduleConflictException : RuntimeException("Professional already has an active job overlapping the requested time")
