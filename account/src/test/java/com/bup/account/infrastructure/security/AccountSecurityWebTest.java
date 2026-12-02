package com.bup.account.infrastructure.security;

import com.bup.account.support.security.*;
import com.bup.account.application.port.out.CurrentUserPort;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.*;
import java.util.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(AccountSecurityWebTest.Probe.class)
@Import({SecurityConfig.class, TestSecurityConfiguration.class, AccountSecurityWebTest.Probe.class})
class AccountSecurityWebTest {
    @Autowired MockMvc mvc;
    static final UUID USER = UUID.fromString("00000000-0000-0000-0000-000000000001");
    @RestController static class Probe {
        private final CurrentUserPort current;
        Probe(CurrentUserPort current) { this.current = current; }
        @GetMapping("/accounts/me/summary") Map<String,Object> me() {
            var identity = current.getCurrentPrincipal();
            return Map.of("userId", identity.subjectId(), "principalType", identity.principalType(),
                    "permissions", identity.permissions());
        }
        @GetMapping("/admin/users/{id}/account") String admin() { return "ok"; }
        @PatchMapping("/accounts/{id}/status") String state() { return "ok"; }
        @PostMapping("/admin/products/{id}/credit") String credit() { return "ok"; }
        @PutMapping("/internal/accounts/{id}") String internal() { return "ok"; }
    }
    @Test void verified_identity_ignores_forged_headers() throws Exception {
        mvc.perform(get("/accounts/me/summary").with(TestAuth.user(USER))
                .header("X-User-Id",UUID.randomUUID()).header("X-User-Email","forged@example.test"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.userId").value(USER.toString()));
        mvc.perform(get("/accounts/me/summary").header("X-User-Id",USER)).andExpect(status().isUnauthorized());
    }
    @Test void principal_claims_are_exposed_through_the_current_user_abstraction() throws Exception {
        mvc.perform(get("/accounts/me/summary").with(TestAuth.user(USER))
                        .header("X-User-Id", UUID.randomUUID())
                        .header("X-User-Email", "spoofed@example.test")
                        .header("X-User-FullName", "Spoofed")
                        .header("X-User-Full-Name", "Also spoofed"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(USER.toString()))
                .andExpect(jsonPath("$.principalType").value("user"))
                .andExpect(jsonPath("$.permissions").isArray())
                .andExpect(jsonPath("$.permissions[0]").value("users.read"));
    }
    @ParameterizedTest @ValueSource(strings={"expired","signature","issuer","audience","sub","principal","permissions","permissionElement","names","missingExpiry"})
    void rejects_invalid_tokens(String flaw) throws Exception {
        var edits = new HashMap<String,Object>();
        switch(flaw) {
            case "expired" -> edits.put("exp",new Date(0));
            case "issuer" -> edits.put("iss","wrong");
            case "audience" -> edits.put("aud","wrong");
            case "sub" -> edits.put("sub","not-uuid");
            case "principal" -> edits.put("principal_type",List.of("user"));
            case "permissions" -> edits.put("permissions","users.read");
            case "permissionElement" -> edits.put("permissions",List.of(1));
            case "names" -> edits.put("names",5);
            case "missingExpiry" -> edits.put("exp",null);
        }
        String token=TestAuth.token(USER,"user",List.of("users.read"),edits,"signature".equals(flaw)?TestAuth.keys():TestAuth.KEYS);
        mvc.perform(get("/accounts/me/summary").header("Authorization","Bearer "+token)).andExpect(status().isUnauthorized());
    }
    @Test void permissions_and_principal_types_are_both_required() throws Exception {
        for (var type : List.of("user","admin")) {
            String token=TestAuth.token(USER,type,List.of(),Map.of(),TestAuth.KEYS);
            mvc.perform(get("/accounts/me/summary").header("Authorization","Bearer "+token)).andExpect(status().isForbidden());
        }
        mvc.perform(get("/admin/users/{id}/account",USER).with(TestAuth.user(USER))).andExpect(status().isForbidden());
        String userWithAdminPermission = TestAuth.token(USER,"user",List.of("admins.read"),Map.of(),TestAuth.KEYS);
        mvc.perform(get("/admin/users/{id}/account",USER).header("Authorization","Bearer "+userWithAdminPermission))
                .andExpect(status().isForbidden());
        String adminWithUserPermission = TestAuth.token(USER,"admin",List.of("users.read"),Map.of(),TestAuth.KEYS);
        mvc.perform(get("/accounts/me/summary").header("Authorization","Bearer "+adminWithUserPermission))
                .andExpect(status().isForbidden());
        String adminWithoutPermission = TestAuth.token(USER,"admin",List.of(),Map.of(),TestAuth.KEYS);
        mvc.perform(get("/admin/users/{id}/account",USER).header("Authorization","Bearer "+adminWithoutPermission))
                .andExpect(status().isForbidden());
        mvc.perform(get("/admin/users/{id}/account",USER).with(TestAuth.admin())).andExpect(status().isOk());
        mvc.perform(get("/admin/users/{id}/account",USER).header("X-Admin-Token","legacy")).andExpect(status().isUnauthorized());
    }
    @Test void internal_requires_its_own_secret() throws Exception {
        mvc.perform(put("/internal/accounts/{id}",USER).with(TestAuth.user(USER))).andExpect(status().isUnauthorized());
        mvc.perform(put("/internal/accounts/{id}",USER).header("X-Internal-Token","wrong")).andExpect(status().isUnauthorized());
        mvc.perform(put("/internal/accounts/{id}",USER).header("X-Internal-Token",TestAuth.INTERNAL_TOKEN)).andExpect(status().isOk());
    }
    @Test void write_routes_require_their_specific_permissions() throws Exception {
        String reader = TestAuth.token(USER,"user",List.of("users.read"),Map.of(),TestAuth.KEYS);
        mvc.perform(patch("/accounts/{id}/status",USER).header("Authorization","Bearer "+reader))
                .andExpect(status().isForbidden());
        String statusEditor = TestAuth.token(USER,"user",List.of("users.status.update"),Map.of(),TestAuth.KEYS);
        mvc.perform(patch("/accounts/{id}/status",USER).header("Authorization","Bearer "+statusEditor))
                .andExpect(status().isOk());
        String adminReader = TestAuth.token(USER,"admin",List.of("admins.read"),Map.of(),TestAuth.KEYS);
        mvc.perform(post("/admin/products/{id}/credit",USER).header("Authorization","Bearer "+adminReader))
                .andExpect(status().isForbidden());
        String adminEditor = TestAuth.token(USER,"admin",List.of("users.status.manage"),Map.of(),TestAuth.KEYS);
        mvc.perform(post("/admin/products/{id}/credit",USER).header("Authorization","Bearer "+adminEditor))
                .andExpect(status().isOk());
    }
}
