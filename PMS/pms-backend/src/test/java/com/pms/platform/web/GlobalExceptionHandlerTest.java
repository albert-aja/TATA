package com.pms.platform.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

class GlobalExceptionHandlerTest {

    @RestController
    static class Boom {
        @GetMapping("/t/notfound") void nf() { throw new NotFoundException("nope"); }
        @GetMapping("/t/conflict") void cf() { throw new ConflictException("dup"); }
        @GetMapping("/t/rule") void br() { throw new BusinessRuleException("bad state"); }
        @GetMapping("/t/expired") void exp() { throw new BusinessRuleException("LOT_EXPIRED", "lot expired", java.util.Map.of("lotNo", "L1")); }
        @GetMapping("/t/denied") void ad() { throw new AccessDeniedException("x"); }
        @GetMapping("/t/locked") void locked() { throw new org.springframework.orm.ObjectOptimisticLockingFailureException(Object.class, "x"); }
        @GetMapping("/t/deadlock") void deadlock() { throw new org.springframework.dao.CannotAcquireLockException("deadlock detected"); }
        @GetMapping("/t/crash") void crash() { throw new IllegalStateException("secret internals"); }
        @GetMapping("/t/uuid/{id}") void uuid(@org.springframework.web.bind.annotation.PathVariable java.util.UUID id) { }
        @org.springframework.web.bind.annotation.PostMapping("/t/body") void body(@org.springframework.web.bind.annotation.RequestBody java.util.Map<String, Object> b) { }
        record ValidReq(@NotBlank String code) {}
        @org.springframework.web.bind.annotation.PostMapping("/t/valid") void valid(@Valid @org.springframework.web.bind.annotation.RequestBody ValidReq r) { }
        @GetMapping("/t/idem") void idem(@org.springframework.web.bind.annotation.RequestHeader("Idempotency-Key") java.util.UUID key) { }
    }

    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new Boom()).setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test void notFoundIs404() throws Exception {
        mvc.perform(get("/t/notfound")).andExpect(status().isNotFound())
           .andExpect(jsonPath("$.status").value(404)).andExpect(jsonPath("$.path").value("/t/notfound"))
           .andExpect(jsonPath("$.code").value("NOT_FOUND")).andExpect(jsonPath("$.retryable").value(false))
           .andExpect(jsonPath("$.message").value("nope"));
    }

    @Test void conflictIs409() throws Exception {
        mvc.perform(get("/t/conflict")).andExpect(status().isConflict())
           .andExpect(jsonPath("$.code").value("CONFLICT")).andExpect(jsonPath("$.retryable").value(false));
    }

    @Test void businessRuleIs422() throws Exception {
        mvc.perform(get("/t/rule")).andExpect(status().isUnprocessableEntity())
           .andExpect(jsonPath("$.code").value("BUSINESS_RULE_VIOLATION")).andExpect(jsonPath("$.retryable").value(false));
        mvc.perform(get("/t/expired")).andExpect(status().isUnprocessableEntity())
           .andExpect(jsonPath("$.code").value("LOT_EXPIRED")).andExpect(jsonPath("$.details.lotNo").value("L1"))
           .andExpect(jsonPath("$.retryable").value(false));
    }

    @Test void accessDeniedIs403() throws Exception {
        mvc.perform(get("/t/denied")).andExpect(status().isForbidden())
           .andExpect(jsonPath("$.code").value("FORBIDDEN")).andExpect(jsonPath("$.retryable").value(false));
    }

    @Test void concurrentModificationIs409NotServerError() throws Exception {
        mvc.perform(get("/t/locked")).andExpect(status().isConflict())
           .andExpect(jsonPath("$.code").value("OPTIMISTIC_LOCK"))
           .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("changed by someone else")));
    }

    @Test void lockFailuresAreAskedToRetryWith409() throws Exception {
        mvc.perform(get("/t/deadlock")).andExpect(status().isConflict())
           .andExpect(jsonPath("$.code").value("LOCK_BUSY")).andExpect(jsonPath("$.retryable").value(true))
           .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("retry")));
    }

    @Test void unhandledIs500AndDoesNotLeakMessage() throws Exception {
        mvc.perform(get("/t/crash")).andExpect(status().isInternalServerError())
           .andExpect(jsonPath("$.code").value("INTERNAL_ERROR")).andExpect(jsonPath("$.retryable").value(true))
           .andExpect(jsonPath("$.message").value("Unexpected error"));
    }

    @Test void malformedPathVariableIs400NotServerError() throws Exception {
        mvc.perform(get("/t/uuid/not-a-uuid")).andExpect(status().isBadRequest())
           .andExpect(jsonPath("$.code").value("BAD_REQUEST")).andExpect(jsonPath("$.retryable").value(false));
    }

    @Test void malformedJsonBodyIs400() throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/t/body")
                .contentType("application/json").content("{not json")).andExpect(status().isBadRequest());
    }

    @Test void wrongHttpMethodIs405() throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/t/notfound"))
           .andExpect(status().isMethodNotAllowed());
    }

    @Test void unsupportedMediaTypeIs415() throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/t/body")
                .contentType("text/plain").content("x")).andExpect(status().isUnsupportedMediaType());
    }

    @Test void validationPopulatesFieldErrorsAndCorrelationId() throws Exception {
        MDC.put(CorrelationIdFilter.MDC_KEY, "cid-val-1");
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/t/valid")
                .contentType("application/json").content("{\"code\":\"\"}"))
           .andExpect(status().isBadRequest())
           .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
           .andExpect(jsonPath("$.correlationId").value("cid-val-1"))
           .andExpect(jsonPath("$.fieldErrors[0].field").value("code"))
           .andExpect(jsonPath("$.fieldErrors[0].code").value("NotBlank"));
    }

    @Test void missingOrInvalidIdempotencyKeyReturnsExactCodes() throws Exception {
        mvc.perform(get("/t/idem"))
           .andExpect(status().isBadRequest())
           .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REQUIRED"));
        mvc.perform(get("/t/idem").header("Idempotency-Key", "not-a-uuid"))
           .andExpect(status().isBadRequest())
           .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_INVALID"));
    }
}
