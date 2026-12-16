package com.pms.platform.identity;

import org.springframework.security.authentication.BadCredentialsException;

/**
 * Thrown when a token is cryptographically valid and trusted, but no active PMS staff profile
 * exists for the subject (doc 08 §2: 401 with code NOT_A_PMS_STAFF).
 */
public class NotAPmsStaffException extends BadCredentialsException {

    public NotAPmsStaffException(String message) {
        super(message);
    }
}
