package com.example.mailapp.config

import com.example.mailapp.security.CurrentMailAccountArgumentResolver
import org.springframework.beans.factory.ObjectProvider
import org.springframework.context.annotation.Configuration
import org.springframework.web.method.support.HandlerMethodArgumentResolver
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer

@Configuration
class WebConfig(
    private val currentMailAccountArgumentResolver: ObjectProvider<CurrentMailAccountArgumentResolver>
) : WebMvcConfigurer {

    override fun addArgumentResolvers(resolvers: MutableList<HandlerMethodArgumentResolver>) {
        currentMailAccountArgumentResolver.ifAvailable { resolvers.add(it) }
    }

    override fun addViewControllers(registry: ViewControllerRegistry) {
        // /mobile および /mobile/ へのリクエストを /mobile/index.html にルーティング
        registry.addViewController("/mobile").setViewName("forward:/mobile/index.html")
        registry.addViewController("/mobile/").setViewName("forward:/mobile/index.html")
    }
}
