package com.example.mailapp.config

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.context.annotation.Configuration

class ImapPropertiesBindingTest {

    @Configuration
    @EnableConfigurationProperties(ImapProperties::class)
    class Config

    private val runner = ApplicationContextRunner()
        .withUserConfiguration(Config::class.java)

    @Test
    @DisplayName("環境変数形式（IMAP_SERVERS_0_HOST 等）で複数サーバーがバインドされること")
    fun testMultipleServersEnvironmentBinding() {
        runner.withPropertyValues(
            "imap.servers[0].id=primary",
            "imap.servers[0].host=imap.example.com",
            "imap.servers[0].port=993",
            "imap.servers[1].id=gmail",
            "imap.servers[1].host=imap.gmail.com",
            "imap.servers[1].port=993"
        ).run { context ->
            val props = context.getBean(ImapProperties::class.java)
            assertThat(props.servers).hasSize(2)
            assertThat(props.servers[0].id).isEqualTo("primary")
            assertThat(props.servers[0].host).isEqualTo("imap.example.com")
            assertThat(props.servers[1].id).isEqualTo("gmail")
            assertThat(props.servers[1].host).isEqualTo("imap.gmail.com")
        }
    }

    @Test
    @DisplayName("FolderPatterns のバインドテスト")
    fun testFolderPatternsBinding() {
        runner.withPropertyValues(
            "imap.folder.archive-patterns=Archive,アーカイブ"
        ).run { context ->
            val props = context.getBean(ImapProperties::class.java)
            assertThat(props.folderPatterns.archivePatterns).contains("Archive")
            assertThat(props.folderPatterns.archivePatterns).contains("アーカイブ")
        }
    }

    @Test
    @DisplayName("未知のサーバー ID は先頭のサーバーで代用せず拒否すること")
    fun testUnknownServerIdIsRejected() {
        val props = ImapProperties().apply {
            servers = listOf(ImapProperties.ServerConfig("primary", "imap.example.com"))
        }
        assertThat(props.getServer("PRIMARY").host).isEqualTo("imap.example.com")
        assertThat(props.getServer("default").host).isEqualTo("imap.example.com")
        assertThat(props.getServer(null).host).isEqualTo("imap.example.com")
        assertThatThrownBy { props.getServer("random-1") }.isInstanceOf(IllegalArgumentException::class.java)
    }
}
