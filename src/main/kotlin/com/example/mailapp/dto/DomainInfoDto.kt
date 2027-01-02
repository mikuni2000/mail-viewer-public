package com.example.mailapp.dto

import com.fasterxml.jackson.annotation.JsonIgnoreProperties

@JsonIgnoreProperties(ignoreUnknown = true)
data class DomainInfoDto constructor(
    var domain: String? = null,
    var registrableDomain: String? = null,
    var registrationDate: String? = null,
    var domainAgeDays: Long? = null,
    @get:JvmName("getIsNewlyRegistered")
    @set:JvmName("setIsNewlyRegistered")
    var isNewlyRegistered: Boolean? = null,
    var registrar: String? = null,
    var error: String? = null
)
