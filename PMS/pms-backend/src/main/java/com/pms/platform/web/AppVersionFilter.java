package com.pms.platform.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Enforces minimum client versions via X-App-Version and X-App-Platform headers (doc 08 §2, §4.4).
 * When a minimum version is configured for a platform, older (or missing) versions receive 426 UPGRADE_REQUIRED.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
class AppVersionFilter extends OncePerRequestFilter {

    static final String VERSION_HEADER = "X-App-Version";
    static final String PLATFORM_HEADER = "X-App-Platform";
    static final int STATUS_UPGRADE_REQUIRED = 426;

    private final String minMobileVersion;
    private final String minWebVersion;
    private final ObjectMapper mapper;

    AppVersionFilter(
            @Value("${pms.api.min-mobile-version:}") String minMobileVersion,
            @Value("${pms.api.min-web-version:}") String minWebVersion,
            ObjectMapper mapper) {
        this.minMobileVersion = minMobileVersion == null ? "" : minMobileVersion.trim();
        this.minWebVersion = minWebVersion == null ? "" : minWebVersion.trim();
        this.mapper = mapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String platform = request.getHeader(PLATFORM_HEADER);
        String requiredMin = requiredMinFor(platform);
        if (!requiredMin.isEmpty()) {
            String clientVersion = request.getHeader(VERSION_HEADER);
            if (clientVersion == null || clientVersion.isBlank() || compareSemver(clientVersion, requiredMin) < 0) {
                writeUpgradeRequired(request, response, platform.trim().toLowerCase(), requiredMin);
                return;
            }
        }
        filterChain.doFilter(request, response);
    }

    private String requiredMinFor(String platform) {
        if (platform == null) {
            return "";
        }
        String norm = platform.trim().toLowerCase();
        if ("mobile".equals(norm)) {
            return minMobileVersion;
        }
        if ("web".equals(norm)) {
            return minWebVersion;
        }
        return "";
    }

    private void writeUpgradeRequired(HttpServletRequest request, HttpServletResponse response,
                                      String platform, String minVersion) throws IOException {
        String cid = MDC.get(CorrelationIdFilter.MDC_KEY);
        ApiError body = new ApiError(
                Instant.now(),
                STATUS_UPGRADE_REQUIRED,
                "Upgrade Required",
                "UPGRADE_REQUIRED",
                "Client version is below the minimum supported version " + minVersion,
                request.getRequestURI(),
                cid,
                List.of(),
                false,
                Map.of("platform", platform, "minVersion", minVersion));
        response.setStatus(STATUS_UPGRADE_REQUIRED);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        mapper.writeValue(response.getOutputStream(), body);
    }

    static int compareSemver(String actual, String minimum) {
        int[] a = parseParts(actual);
        int[] m = parseParts(minimum);
        for (int i = 0; i < 3; i++) {
            int cmp = Integer.compare(a[i], m[i]);
            if (cmp != 0) {
                return cmp;
            }
        }
        return 0;
    }

    private static int[] parseParts(String version) {
        int[] out = new int[3];
        if (version == null) {
            return out;
        }
        String clean = version.trim();
        int plus = clean.indexOf('+');
        if (plus >= 0) {
            clean = clean.substring(0, plus);
        }
        int dash = clean.indexOf('-');
        if (dash >= 0) {
            clean = clean.substring(0, dash);
        }
        String[] parts = clean.split("\\.");
        for (int i = 0; i < Math.min(3, parts.length); i++) {
            try {
                out[i] = Integer.parseInt(parts[i].trim());
            } catch (NumberFormatException ignored) {
                out[i] = 0;
            }
        }
        return out;
    }
}
