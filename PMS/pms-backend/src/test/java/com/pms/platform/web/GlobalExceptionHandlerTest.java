package com.pms.platform.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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
        @GetMapping("/t/denied") void ad() { throw new AccessDeniedException("x"); }
        @GetMapping("/t/locked") void locked() { throw new org.springframework.orm.ObjectOptimisticLockingFailureException(Object.class, "x"); }
        @GetMapping("/t/deadlock") void deadlock() { throw new org.springframework.dao.CannotAcquireLockException("deadlock detected"); }
        @GetMapping("/t/crash") void crash() { throw new IllegalStateException("secret internals"); }
        @GetMapping("/t/uuid/{id}") void uuid(@org.springframework.web.bind.annotation.PathVariable java.util.UUID id) { }
        @org.springframework.web.bind.annotation.PostMapping("/t/body") void body(@org.springframework.web.bind.annotation.RequestBody java.util.Map<String, Object> b) { }
    }

    MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new Boom()).setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test void notFoundIs404() throws Exception {
        mvc.perform(get("/t/notfound")).andExpect(status().isNotFound())
           .andExpect(jsonPath("$.status").value(404)).andExpect(jsonPath("$.path").value("/t/notfound"))
           .andExpect(jsonPath("$.message").value("nope"));
    }

    @Test void conflictIs409() throws Exception {
        mvc.perform(get("/t/conflict")).andExpect(status().isConflict());
    }

    @Test void businessRuleIs422() throws Exception {
        mvc.perform(get("/t/rule")).andExpect(status().isUnprocessableEntity());
    }

    @Test void accessDeniedIs403() throws Exception {
        mvc.perform(get("/t/denied")).andExpect(status().isForbidden());
    }

    @Test void concurrentModificationIs409NotServerError() throws Exception {
        mvc.perform(get("/t/locked")).andExpect(status().isConflict()).andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("changed by someone else")));
    }

    @Test void lockFailuresAreAskedToRetryWith409() throws Exception {
        mvc.perform(get("/t/deadlock")).andExpect(status().isConflict()).andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("retry")));
    }

    @Test void unhandledIs500AndDoesNotLeakMessage() throws Exception {
        mvc.perform(get("/t/crash")).andExpect(status().isInternalServerError())
           .andExpect(jsonPath("$.message").value("Unexpected error"));
    }

    @Test void malformedPathVariableIs400NotServerError() throws Exception {
        mvc.perform(get("/t/uuid/not-a-uuid")).andExpect(status().isBadRequest());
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
}
