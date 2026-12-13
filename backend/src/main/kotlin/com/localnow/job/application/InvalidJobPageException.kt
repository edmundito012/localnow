package com.localnow.job.application

class InvalidJobPageException : RuntimeException("Page must be non-negative and size must be between 1 and 100; offset must not exceed 100000")
