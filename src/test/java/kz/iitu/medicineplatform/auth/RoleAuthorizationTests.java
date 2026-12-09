package kz.iitu.medicineplatform.auth;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class RoleAuthorizationTests {
    @Autowired private MockMvc mockMvc;
    @Autowired private UserAccountRepository users;

    @Test
    void adminCanOpenAdminAndExpertApis() throws Exception {
        mockMvc.perform(get("/api/admin/users").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/expert/claims/queue").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk());
    }

    @Test
    void expertCanOpenExpertApiButNotAdminApi() throws Exception {
        mockMvc.perform(get("/api/expert/claims/queue").with(user("expert").roles("EXPERT")))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/admin/users").with(user("expert").roles("EXPERT")))
                .andExpect(status().isForbidden());
    }

    @Test
    void regularUserCannotOpenPrivilegedApis() throws Exception {
        mockMvc.perform(get("/api/admin/users").with(user("member").roles("USER")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/expert/claims/queue").with(user("member").roles("USER")))
                .andExpect(status().isForbidden());
    }

    @Test
    void anonymousUnsafeRequestWithoutCsrfTokenIsRejected() throws Exception {
        mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void adminCanAssignExpertRole() throws Exception {
        UserAccount target = users.save(new UserAccount("role-target-" + UUID.randomUUID() + "@example.test",
                "Role target", "not-used", UserRole.USER));
        Csrf token = getCsrf();

        mockMvc.perform(patch("/api/admin/users/{id}/role", target.getId())
                        .with(user("admin").roles("ADMIN")).cookie(token.cookie())
                        .header("X-XSRF-TOKEN", token.value())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"EXPERT\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("EXPERT"));
    }

    @Test
    void expertCannotAssignRoles() throws Exception {
        UserAccount target = users.save(new UserAccount("role-target-" + UUID.randomUUID() + "@example.test",
                "Role target", "not-used", UserRole.USER));
        Csrf token = getCsrf();

        mockMvc.perform(patch("/api/admin/users/{id}/role", target.getId())
                        .with(user("expert").roles("EXPERT")).cookie(token.cookie())
                        .header("X-XSRF-TOKEN", token.value())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"ADMIN\"}"))
                .andExpect(status().isForbidden());
    }

    private Csrf getCsrf() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/auth/csrf")).andExpect(status().isOk()).andReturn();
        Cookie cookie = result.getResponse().getCookie("XSRF-TOKEN");
        if (cookie == null) throw new AssertionError("Expected the configured XSRF-TOKEN cookie");
        Matcher token = Pattern.compile("\\\"token\\\"\\s*:\\s*\\\"([^\\\"]+)\\\"")
                .matcher(result.getResponse().getContentAsString());
        if (!token.find()) throw new AssertionError("CSRF response did not include a token");
        return new Csrf(cookie, token.group(1));
    }

    private record Csrf(Cookie cookie, String value) { }
}
