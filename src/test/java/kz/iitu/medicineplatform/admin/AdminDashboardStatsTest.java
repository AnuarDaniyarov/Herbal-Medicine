package kz.iitu.medicineplatform.admin;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

/**
 * The dashboard answered 500 in production because its counting queries returned
 * {@code Object[]}: Spring Data wrapped the single result row in another array, so
 * reading element zero as a Number threw ClassCastException. Nothing exercised the
 * endpoint, so it shipped broken. These tests call it for real.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class AdminDashboardStatsTest {

    @Autowired private MockMvc mockMvc;

    @Test
    @DisplayName("Stats return every counter as a number rather than failing")
    void statsReturnNumbers() throws Exception {
        mockMvc.perform(get("/api/admin/stats").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalPlants").isNumber())
                .andExpect(jsonPath("$.verifiedPlants").isNumber())
                .andExpect(jsonPath("$.totalCompounds").isNumber())
                .andExpect(jsonPath("$.totalPreparations").isNumber())
                .andExpect(jsonPath("$.verifiedPreparations").isNumber())
                .andExpect(jsonPath("$.totalClaims").isNumber())
                .andExpect(jsonPath("$.verifiedClaims").isNumber())
                .andExpect(jsonPath("$.sourceCitedClaims").isNumber())
                .andExpect(jsonPath("$.pendingClaims").isNumber())
                .andExpect(jsonPath("$.unverifiedClaims").isNumber())
                .andExpect(jsonPath("$.rejectedClaims").isNumber())
                .andExpect(jsonPath("$.totalSources").isNumber())
                .andExpect(jsonPath("$.totalUsers").isNumber())
                .andExpect(jsonPath("$.usersByRole").exists());
    }

    @Test
    @DisplayName("Verified counts never exceed their totals")
    void verifiedCountsAreConsistent() throws Exception {
        String body = mockMvc.perform(get("/api/admin/stats").with(user("admin").roles("ADMIN")))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        var json = new com.fasterxml.jackson.databind.ObjectMapper().readTree(body);
        org.junit.jupiter.api.Assertions.assertTrue(
                json.get("verifiedPlants").asLong() <= json.get("totalPlants").asLong(),
                "verified plants must not exceed the total");
        org.junit.jupiter.api.Assertions.assertTrue(
                json.get("verifiedPreparations").asLong() <= json.get("totalPreparations").asLong(),
                "verified preparations must not exceed the total");

        long byStatus = json.get("verifiedClaims").asLong() + json.get("sourceCitedClaims").asLong()
                + json.get("pendingClaims").asLong() + json.get("unverifiedClaims").asLong()
                + json.get("rejectedClaims").asLong();
        org.junit.jupiter.api.Assertions.assertEquals(json.get("totalClaims").asLong(), byStatus,
                "the per-status claim counts must add up to the total, including SOURCE_CITED");
    }

    @Test
    @DisplayName("Stats stay behind the ADMIN role")
    void statsRequireAdmin() throws Exception {
        mockMvc.perform(get("/api/admin/stats")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/admin/stats").with(user("user").roles("USER")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/admin/stats").with(user("expert").roles("EXPERT")))
                .andExpect(status().isForbidden());
    }
}
