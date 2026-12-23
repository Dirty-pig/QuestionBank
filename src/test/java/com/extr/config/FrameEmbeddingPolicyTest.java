package com.extr.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import static org.junit.jupiter.api.Assertions.*;

class FrameEmbeddingPolicyTest {
    private MockHttpServletResponse headers(FrameEmbeddingPolicy policy, String path) {
        var request = new MockHttpServletRequest("GET", path);
        request.addHeader("Referer", "https://other.example/");
        var response = new MockHttpServletResponse();
        policy.writeHeaders(request, response);
        return response;
    }

    @Test void framePolicyAppliesOnlyToPageRoutes() {
        var rule = new FrameEmbeddingPolicy("http://localhost:*, https://shell.example");
        for (String path : new String[]{"/app", "/app/login", "/app/student/exam/1", "/resources/app/index.html"}) {
            var response = headers(rule, path);
            assertNull(response.getHeader("X-Frame-Options"));
            assertEquals("frame-ancestors 'self' http://localhost:* https://shell.example",
                    response.getHeader("Content-Security-Policy"));
        }
        for (String path : new String[]{"/api/app/auth/me", "/files/image.png", "/application", "/embed.html"}) {
            assertEquals("DENY", headers(rule, path).getHeader("X-Frame-Options"));
        }
    }

    @Test void defaultsToSameOriginAndRejectsUnsafeSources() {
        assertEquals("frame-ancestors 'self'", headers(new FrameEmbeddingPolicy(""), "/app/login")
                .getHeader("Content-Security-Policy"));
        for (String source : new String[]{"*", "http:", "http://*.example", "https://user@example.org",
                "https://example.org/path", "http://host:8080:*", "https://host; script-src *", "javascript:alert(1)"}) {
            assertThrows(IllegalArgumentException.class, () -> new FrameEmbeddingPolicy(source));
        }
    }
}
