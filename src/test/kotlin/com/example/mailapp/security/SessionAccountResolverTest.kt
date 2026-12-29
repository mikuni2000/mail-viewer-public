package com.example.mailapp.security

import com.example.mailapp.dto.UserAccountSession
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpSession
import java.time.Duration

internal class SessionAccountResolverTest {

    private val crypto = SessionPasswordCrypto("test-key")
    private val resolver = SessionAccountResolver(crypto, Duration.ofHours(24))

    private fun sessionWith(vararg users: String) = MockHttpSession().apply {
        val accounts = LinkedHashMap<String, UserAccountSession>()
        for (u in users) {
            accounts["default:$u"] =
                UserAccountSession("default:$u", "default", u, crypto.encrypt("pw"), System.currentTimeMillis())
        }
        setAttribute(SessionAccountResolver.SESSION_ACCOUNTS, accounts)
        resolver.setActiveAccountInSession(this, accounts.values.last())
    }

    private fun requestFor(id: String?) = MockHttpServletRequest().apply {
        if (id != null) addHeader(SessionAccountResolver.HEADER_ACCOUNT_ID, id)
    }

    @Test
    fun explicitUnknownAccountDoesNotFallBackToAnotherAccount() {
        val session = sessionWith("a", "b")
        assertNull(resolver.resolveAuthenticatedAccount(requestFor("default:removed"), session))
        assertNull(resolver.peekActiveAccount(requestFor("default:removed"), session))

        val byParam = MockHttpServletRequest().apply { setParameter("accountId", "default:removed") }
        assertNull(resolver.resolveAuthenticatedAccount(byParam, session))
    }

    @Test
    fun resolvesExplicitAccountAndUsesActiveAccountWhenUnspecified() {
        val session = sessionWith("a", "b")
        assertEquals("default:a", resolver.resolveAuthenticatedAccount(requestFor("default:a"), session)?.id())
        assertEquals("default:b", resolver.resolveAuthenticatedAccount(requestFor(null), session)?.id())
    }

    @Test
    fun legacySessionIsMigratedOnlyWhenRequestedAccountMatches() {
        val session = MockHttpSession().apply {
            setAttribute(SessionAccountResolver.SESSION_USER, "a")
            setAttribute(SessionAccountResolver.SESSION_PASS, crypto.encrypt("pw"))
        }
        assertNull(resolver.resolveAccount(requestFor("default:other"), session))
        assertEquals("default:a", resolver.resolveAccount(requestFor("default:a"), session)?.id)
        assertEquals(setOf("default:a"), resolver.getAccountsMap(session).keys)
    }
}
