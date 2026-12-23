package com.extr.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.net.URI;
import java.util.LinkedHashSet;
import org.springframework.security.web.header.HeaderWriter;
import org.springframework.security.web.header.writers.frameoptions.XFrameOptionsHeaderWriter;

/** Only the SPA document may be framed. Never build a policy from request headers. */
final class FrameEmbeddingPolicy implements HeaderWriter {
    private final HeaderWriter deny = new XFrameOptionsHeaderWriter();
    private final String ancestors;

    FrameEmbeddingPolicy(String configuredOrigins) {
        var origins = new LinkedHashSet<String>();
        origins.add("'self'");
        for (String value : configuredOrigins.split(",")) {
            String origin = value.trim();
            if (origin.isEmpty()) continue;
            String candidate = origin.endsWith(":*") ? origin.substring(0, origin.length() - 2) : origin;
            URI uri = URI.create(candidate);
            if (!("http".equals(uri.getScheme()) || "https".equals(uri.getScheme()))
                    || uri.getHost() == null || uri.getRawUserInfo() != null
                    || !uri.getRawPath().isEmpty() || uri.getRawQuery() != null || uri.getRawFragment() != null
                    || uri.getPort() == 0 || uri.getPort() > 65535 || candidate.endsWith(":")
                    || (origin.endsWith(":*") && uri.getPort() != -1)) {
                throw new IllegalArgumentException("Invalid site in examxx.embed.origins");
            }
            origins.add(origin);
        }
        ancestors = "frame-ancestors " + String.join(" ", origins);
    }

    @Override
    public void writeHeaders(HttpServletRequest request, HttpServletResponse response) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        if (path.equals("/app") || path.startsWith("/app/") || path.equals("/resources/app/index.html")) {
            response.addHeader("Content-Security-Policy", ancestors);
        } else {
            deny.writeHeaders(request, response);
        }
    }
}
