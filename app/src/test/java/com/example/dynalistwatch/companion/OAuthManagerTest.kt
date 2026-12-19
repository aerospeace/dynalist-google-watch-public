package com.example.dynalistwatch.companion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class OAuthManagerTest {
    @Test fun sendsStandardsResourceAndAutheliaAudience() {
        val resource = "https://dynalist.example.com/api"
        assertEquals(
            mapOf("resource" to resource, "audience" to resource),
            OAuthManager.oauthResourceParameters(resource)
        )
    }

    @Test fun normalizesHttpsOrigin() {
        assertEquals(
            "https://dynalist.example.com",
            OAuthManager.normalizeServerUrl(" https://dynalist.example.com/ ")
        )
        assertEquals(
            "https://dynalist.example.com:8443",
            OAuthManager.normalizeServerUrl("https://dynalist.example.com:8443")
        )
    }

    @Test fun rejectsInsecureOrNonOriginUrls() {
        assertThrows(IllegalArgumentException::class.java) {
            OAuthManager.normalizeServerUrl("http://dynalist.example.com")
        }
        assertThrows(IllegalArgumentException::class.java) {
            OAuthManager.normalizeServerUrl("https://dynalist.example.com/api")
        }
        assertThrows(IllegalArgumentException::class.java) {
            OAuthManager.normalizeServerUrl("https://user@dynalist.example.com")
        }
    }
}
