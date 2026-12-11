package com.pms.platform.identity;

/** Identity facts extracted from a validated token. Contains no authorization data. */
public record AuthenticatedIdentity(String issuer, String subject, String principalType, String email) {
}
