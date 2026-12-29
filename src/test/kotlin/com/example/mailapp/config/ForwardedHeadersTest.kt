package com.example.mailapp.config

import jakarta.servlet.Filter
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.boot.web.servlet.FilterRegistrationBean
import org.springframework.context.annotation.Bean
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

/** プロキシ経由の接続元 IP を、クライアントが偽装した X-Forwarded-For に左右されず解決することを保証する。 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = ["spring.session.store-type=none", "cache.type=in-memory"]
)
internal class ForwardedHeadersTest {

    @TestConfiguration
    class EchoConfig {
        @Bean
        fun echoFilter(): FilterRegistrationBean<Filter> = FilterRegistrationBean<Filter>(
            Filter { request, response, _ ->
                response.writer.write("${request.remoteAddr} ${request.scheme} ${request.serverPort}")
            }
        ).apply {
            addUrlPatterns("/test-echo")
            order = -200 // 認証フィルター (-100) より前
        }
    }

    @LocalServerPort
    private var port: Int = 0

    @Test
    fun `プロキシが追記した右端のアドレスを接続元とする`() {
        val request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:$port/test-echo"))
            .header("X-Forwarded-For", "198.51.100.1, 203.0.113.9")
            .header("X-Forwarded-Proto", "https")
            .build()
        val body = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY).build()
            .send(request, HttpResponse.BodyHandlers.ofString()).body()

        assertEquals("203.0.113.9 https 443", body)
    }
}
