package cn.smarthemodialysis.app

import org.junit.Assert.*
import org.junit.Test

class OpenAiProbeTest {
    @Test fun endpointRequiresExplicitHttpsProbe() {
        assertNotNull(OpenAiProbe.endpoint("https://example.invalid/openai/probe"))
        for (url in listOf("http://example.invalid/openai/probe",
            "https://example.invalid/other", "https://user@example.invalid/openai/probe",
            "https://example.invalid/openai/probe?x=1", "https://example.invalid/openai/probe#x",
            "https://example.invalid:80/openai/probe", "https:///openai/probe", "not a URL")) {
            assertNull(url, OpenAiProbe.endpoint(url))
        }
    }
    @Test fun onlySeparateProbeToken() {
        assertFalse(OpenAiProbe.validToken("short"))
        assertFalse(OpenAiProbe.validToken("sk-" + "a".repeat(40)))
        assertTrue(OpenAiProbe.validToken("a".repeat(43)))
    }
    @Test fun statusIsActionable() {
        assertTrue(OpenAiProbe.status(302).contains("重定向"))
        assertTrue(OpenAiProbe.status(429).contains("Retry-After"))
        assertTrue(OpenAiProbe.status(401).contains("认证"))
    }
}
