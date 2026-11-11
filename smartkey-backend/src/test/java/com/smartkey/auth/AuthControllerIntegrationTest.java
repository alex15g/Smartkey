package com.smartkey.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import java.time.Instant;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.smartkey.auth.domain.UserRepository;
import com.smartkey.auth.domain.User;
import com.smartkey.auth.domain.UserRole;
import com.smartkey.auth.service.JwtService;
import com.smartkey.property.domain.PropertyRepository;
import com.smartkey.support.PostgresTestBase;

@AutoConfigureMockMvc
class AuthControllerIntegrationTest extends PostgresTestBase {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository users;

    @Autowired
    private PropertyRepository properties;

    @Autowired
    private JwtService jwtService;

    @Test
    void registrationHashesPasswordCreatesDefaultPropertyAndReturnsTokens() throws Exception {
        String email = "owner-" + UUID.randomUUID() + "@example.com";
        MvcResult result = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(registerBody(email)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.refreshToken").isNotEmpty())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andReturn();

        var user = users.findByEmail(email).orElseThrow();
        assertThat(user.getPasswordHash()).isNotEqualTo("a-very-strong-test-password");
        assertThat(user.getPasswordHash()).startsWith("$2");
        assertThat(properties.findFirstByOwnerIdOrderByCreatedAtAsc(user.getId())).isPresent();
        assertThat(objectMapper.readTree(result.getResponse().getContentAsString()).get("accessToken").asText())
                .isNotBlank();
    }

    @Test
    void duplicateRegistrationReturnsConflict() throws Exception {
        String email = "duplicate-" + UUID.randomUUID() + "@example.com";
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(registerBody(email)))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(registerBody(email)))
                .andExpect(status().isConflict());
    }

    @Test
    void validLoginReturnsNewTokenPair() throws Exception {
        String email = "valid-login-" + UUID.randomUUID() + "@example.com";
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(registerBody(email)))
                .andExpect(status().isCreated());

        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"a-very-strong-test-password"}
                                """.formatted(email)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.refreshToken").isNotEmpty());
    }

    @Test
    void invalidPasswordLoginReturnsUnauthorized() throws Exception {
        String email = "login-" + UUID.randomUUID() + "@example.com";
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(registerBody(email)))
                .andExpect(status().isCreated());

        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"wrong-password"}
                                """.formatted(email)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void protectedCabinEndpointRejectsMissingToken() throws Exception {
        mvc.perform(get("/api/cabins")).andExpect(status().isUnauthorized());
    }

    @Test
    void authenticatedUserWithoutOwnerRoleGetsForbidden() throws Exception {
        User staff = users.save(new User("staff-" + UUID.randomUUID() + "@example.com",
                "not-used-in-this-test", UserRole.STAFF, Instant.now()));
        String staffToken = jwtService.createAccessToken(staff);

        mvc.perform(get("/api/cabins").header("Authorization", "Bearer " + staffToken))
                .andExpect(status().isForbidden());
    }

    @Test
    void refreshRotatesTokenAndReuseRevokesEntireFamily() throws Exception {
        String email = "rotation-" + UUID.randomUUID() + "@example.com";
        MvcResult registration = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON).content(registerBody(email)))
                .andExpect(status().isCreated()).andReturn();
        String firstRefresh = json(registration).get("refreshToken").asText();

        MvcResult refreshed = mvc.perform(post("/api/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"refreshToken":"%s"}
                                """.formatted(firstRefresh)))
                .andExpect(status().isOk()).andReturn();
        String secondRefresh = json(refreshed).get("refreshToken").asText();
        assertThat(secondRefresh).isNotEqualTo(firstRefresh);

        // Replaying the already-rotated token revokes the whole token family.
        mvc.perform(post("/api/auth/refresh").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"refreshToken":"%s"}
                                """.formatted(firstRefresh)))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/auth/refresh").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"refreshToken":"%s"}
                                """.formatted(secondRefresh)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void logoutRevokesRefreshToken() throws Exception {
        String email = "logout-" + UUID.randomUUID() + "@example.com";
        MvcResult registration = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON).content(registerBody(email)))
                .andExpect(status().isCreated()).andReturn();
        String refresh = json(registration).get("refreshToken").asText();

        mvc.perform(post("/api/auth/logout").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"refreshToken":"%s"}
                                """.formatted(refresh)))
                .andExpect(status().isNoContent());
        mvc.perform(post("/api/auth/refresh").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"refreshToken":"%s"}
                                """.formatted(refresh)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void ownersCannotReadOrModifyAnotherOwnersCabinsOrReservations() throws Exception {
        String ownerA = "a-" + UUID.randomUUID() + "@example.com";
        String ownerB = "b-" + UUID.randomUUID() + "@example.com";
        String tokenA = registerAndGetAccessToken(ownerA);
        String tokenB = registerAndGetAccessToken(ownerB);

        MvcResult cabinAResult = mvc.perform(post("/api/cabins")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Cabin A","description":"A","capacity":4}
                                """))
                .andExpect(status().isCreated()).andReturn();
        MvcResult cabinBResult = mvc.perform(post("/api/cabins")
                        .header("Authorization", "Bearer " + tokenB)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"Cabin B","description":"B","capacity":4}
                                """))
                .andExpect(status().isCreated()).andReturn();

        String cabinAId = json(cabinAResult).get("id").asText();
        String cabinBId = json(cabinBResult).get("id").asText();

        mvc.perform(get("/api/cabins").header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].name").value("Cabin A"));
        mvc.perform(get("/api/cabins/" + cabinBId).header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/cabins/" + cabinBId + "/deactivate")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isNotFound());

        MvcResult reservationResult = mvc.perform(post("/api/reservations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"cabinId":"%s","guestName":"Guest B","guestEmail":"guest@example.com",
                                 "guestCount":2,"checkIn":"2027-05-01T14:00:00Z","checkOut":"2027-05-03T11:00:00Z"}
                                """.formatted(cabinBId)))
                .andExpect(status().isCreated()).andReturn();
        String reservationId = json(reservationResult).get("id").asText();

        mvc.perform(get("/api/reservations/" + reservationId)
                        .header("Authorization", "Bearer " + tokenB))
                .andExpect(status().isOk());
        mvc.perform(get("/api/reservations/" + reservationId)
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/reservations/" + reservationId + "/cancel")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isNotFound());

        // Manual bookings are owner-only and must not target a cabin owned by someone else.
        mvc.perform(post("/api/reservations/manual")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"cabinId":"%s","guestName":"Intruder","guestEmail":"x@example.com",
                                 "guestCount":1,"checkIn":"2027-06-01T14:00:00Z","checkOut":"2027-06-02T11:00:00Z"}
                                """.formatted(cabinBId)))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/reservations/manual")
                        .header("Authorization", "Bearer " + tokenB)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"cabinId":"%s","guestName":"Manual Guest","guestEmail":"manual@example.com",
                                 "guestCount":1,"checkIn":"2027-06-01T14:00:00Z","checkOut":"2027-06-02T11:00:00Z"}
                                """.formatted(cabinBId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("CONFIRMED"));

        // Keep the local variable meaningful: owner A's own cabin remains addressable.
        mvc.perform(get("/api/cabins/" + cabinAId).header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk());
    }

    private String registerAndGetAccessToken(String email) throws Exception {
        MvcResult result = mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(registerBody(email)))
                .andExpect(status().isCreated()).andReturn();
        return json(result).get("accessToken").asText();
    }

    private JsonNode json(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private String registerBody(String email) {
        return """
                {"email":"%s","password":"a-very-strong-test-password","propertyName":"Test property"}
                """.formatted(email);
    }
}
