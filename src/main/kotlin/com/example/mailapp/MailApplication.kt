package com.example.mailapp

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration
import org.springframework.boot.autoconfigure.session.SessionAutoConfiguration
import org.springframework.boot.context.properties.ConfigurationPropertiesScan
import org.springframework.boot.runApplication

@SpringBootApplication(
    exclude = [
        SessionAutoConfiguration::class,
        UserDetailsServiceAutoConfiguration::class
    ]
)
@ConfigurationPropertiesScan
class MailApplication

fun main(args: Array<String>) {
    runApplication<MailApplication>(*args)
}
