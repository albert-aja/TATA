package com.pms.support;

import com.pms.platform.identity.PmsPrincipal;
import java.util.Map;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Test-only endpoint exercising the authentication chain. */
@RestController
public class WhoAmIController {
    @GetMapping("/api/v1/_whoami")
    Map<String, Object> whoAmI(@AuthenticationPrincipal PmsPrincipal p) {
        return Map.of("staffProfileId", p.staffProfileId().toString(), "permissions", p.permissions());
    }
}
