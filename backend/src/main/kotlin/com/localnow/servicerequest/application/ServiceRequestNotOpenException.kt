package com.localnow.servicerequest.application

class ServiceRequestNotOpenException : RuntimeException("Only open service requests can be cancelled")
