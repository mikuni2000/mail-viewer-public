package com.example.mailapp

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration
import org.springframework.boot.context.properties.ConfigurationPropertiesScan
import org.springframework.boot.runApplication

@SpringBootApplication(
    exclude = [
        UserDetailsServiceAutoConfiguration::class
    ]
)
@ConfigurationPropertiesScan
class MailApplication

fun main(args: Array<String>) {
    runApplication<MailApplication>(*args)
}
