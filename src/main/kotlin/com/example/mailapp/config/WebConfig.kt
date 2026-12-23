package com.example.mailapp.config

import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Configuration
import org.springframework.web.servlet.config.annotation.CorsRegistry
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer

@Configuration
class WebConfig : WebMvcConfigurer {

    @Value("\${cors.allowed-origin-patterns:http://localhost:3000,http://localhost:8080,capacitor://localhost,ionic://localhost}")
    private lateinit var allowedOriginPatterns: String

    override fun addViewControllers(registry: ViewControllerRegistry) {
        // /mobile および /mobile/ へのリクエストを /mobile/index.html にルーティング
        registry.addViewController("/mobile").setViewName("forward:/mobile/index.html")
        registry.addViewController("/mobile/").setViewName("forward:/mobile/index.html")
    }

    override fun addCorsMappings(registry: CorsRegistry) {
        // 将来のスマホネイティブアプリや外部フロントエンド開発を見据えたCORS許可設定
        val patterns = allowedOriginPatterns
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toTypedArray()

        registry.addMapping("/api/**")
            .allowedOriginPatterns(*patterns)
            .allowedMethods("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS")
            .allowedHeaders("*")
            .allowCredentials(true)
            .maxAge(3600)
    }
}
