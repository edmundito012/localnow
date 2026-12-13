package com.localnow.job.application

class InvalidJobTransitionException : RuntimeException("The requested job status transition is not allowed")
