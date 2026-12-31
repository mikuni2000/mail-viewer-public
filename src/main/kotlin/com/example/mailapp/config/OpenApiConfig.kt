package com.example.mailapp.config

import com.example.mailapp.dto.ApiErrorResponse
import com.example.mailapp.dto.MailPageMetaDto
import com.example.mailapp.security.CurrentMailAccount
import com.example.mailapp.security.SessionAccountResolver.AuthenticatedAccount
import io.swagger.v3.core.converter.ModelConverters
import io.swagger.v3.oas.models.Components
import io.swagger.v3.oas.models.OpenAPI
import io.swagger.v3.oas.models.info.Info
import io.swagger.v3.oas.models.media.Content
import io.swagger.v3.oas.models.media.MediaType
import io.swagger.v3.oas.models.media.Schema
import io.swagger.v3.oas.models.responses.ApiResponse
import io.swagger.v3.oas.models.security.SecurityScheme
import org.springdoc.core.customizers.OpenApiCustomizer
import org.springdoc.core.utils.SpringDocUtils
import org.springframework.beans.factory.ObjectProvider
import org.springframework.boot.info.BuildProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

/**
 * springdoc-openapi 設定。
 * [@CurrentMailAccount] / [AuthenticatedAccount] を OpenAPI パラメータ解析対象から除外し、
 * API メタデータ・認証スキーム・共通エラーレスポンスを定義する。
 */
@Configuration
class OpenApiConfig {

    init {
        SpringDocUtils.getConfig()
            .addAnnotationsToIgnore(CurrentMailAccount::class.java)
            .addRequestWrapperToIgnore(AuthenticatedAccount::class.java)
    }

    @Bean
    fun openAPI(buildPropertiesProvider: ObjectProvider<BuildProperties>): OpenAPI {
        val version = buildPropertiesProvider.ifAvailable?.version ?: "0.0.1-SNAPSHOT"
        return OpenAPI()
            .info(
                Info()
                    .title("Mail Viewer API")
                    .version(version)
                    .description("IMAP Mail Viewer REST API Specification")
            )
            .components(
                Components()
                    .addSecuritySchemes(
                        "sessionCookie",
                        SecurityScheme()
                            .type(SecurityScheme.Type.APIKEY)
                            .`in`(SecurityScheme.In.COOKIE)
                            .name("SESSION")
                    )
                    .addSecuritySchemes(
                        "accountHeader",
                        SecurityScheme()
                            .type(SecurityScheme.Type.APIKEY)
                            .`in`(SecurityScheme.In.HEADER)
                            .name("X-Account-Id")
                    )
            )
    }

    /**
     * GlobalExceptionHandler が返す共通エラー形式 [ApiErrorResponse] と SSE イベント用の
     * [MailPageMetaDto] を OpenAPI スキーマへ登録し、全エンドポイントへ共通 default レスポンスを付与する。
     */
    @Bean
    fun apiSchemaAndErrorResponseCustomizer(): OpenApiCustomizer = OpenApiCustomizer { openApi ->
        val components = openApi.components ?: Components().also { openApi.components = it }
        val converters = ModelConverters.getInstance(true)

        listOf(
            "ApiErrorResponse" to ApiErrorResponse::class.java,
            "MailPageMetaDto" to MailPageMetaDto::class.java
        ).forEach { (schemaName, clazz) ->
            val resolved = converters.readAllAsResolvedSchema(clazz)
            resolved.referencedSchemas?.forEach { (name, schema) ->
                components.addSchemas(name, schema)
            }
            if (resolved.schema != null) {
                components.addSchemas(schemaName, resolved.schema)
            }
        }

        components.addResponses(
            "ApiError",
            ApiResponse()
                .description("エラーレスポンス")
                .content(
                    Content().addMediaType(
                        "application/json",
                        MediaType().schema(Schema<Any>().`$ref`("#/components/schemas/ApiErrorResponse"))
                    )
                )
        )
        openApi.paths?.values?.forEach { pathItem ->
            pathItem.readOperations()?.forEach { operation ->
                if (operation.responses != null && !operation.responses.containsKey("default")) {
                    operation.responses.addApiResponse(
                        "default",
                        ApiResponse().`$ref`("#/components/responses/ApiError")
                    )
                }
            }
        }
    }
}
