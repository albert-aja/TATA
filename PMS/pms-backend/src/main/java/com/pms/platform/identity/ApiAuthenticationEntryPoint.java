package com.pms.platform.identity;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.pms.platform.web.ApiError;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Instant;
import java.util.List;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;

/** Renders 401 authentication failures using the standard ApiError JSON shape (doc 08 §2). */
@Component
class ApiAuthenticationEntryPoint implements AuthenticationEntryPoint {

    private final ObjectMapper mapper;

    ApiAuthenticationEntryPoint(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response, AuthenticationException authException)
            throws IOException {
        boolean notStaff = isNotStaff(authException);
        String code = notStaff ? "NOT_A_PMS_STAFF" : "UNAUTHORIZED";
        String message = notStaff ? "No active PMS staff profile" : "Authentication required";
        String cid = MDC.get("correlationId");
        ApiError body = new ApiError(
                Instant.now(),
                HttpStatus.UNAUTHORIZED.value(),
                HttpStatus.UNAUTHORIZED.getReasonPhrase(),
                code,
                message,
                request.getRequestURI(),
                cid,
                List.of(),
                false,
                null);
        response.setStatus(HttpStatus.UNAUTHORIZED.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        mapper.writeValue(response.getOutputStream(), body);
    }

    private static boolean isNotStaff(Throwable t) {
        while (t != null) {
            if (t instanceof NotAPmsStaffException) {
                return true;
            }
            t = t.getCause();
        }
        return false;
    }
}
