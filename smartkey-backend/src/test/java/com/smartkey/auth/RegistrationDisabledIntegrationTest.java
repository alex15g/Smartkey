package com.smartkey.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import com.smartkey.auth.domain.UserRepository;
import com.smartkey.support.PostgresTestBase;

//L8: the operator can close the public owner registration with smartkey.auth.registration-enabled=false
@AutoConfigureMockMvc
@TestPropertySource(properties = "smartkey.auth.registration-enabled=false")
class RegistrationDisabledIntegrationTest extends PostgresTestBase {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private UserRepository users;

    @Test
    void registrationIsRefusedWithAClearMessageAndCreatesNothing() throws Exception {
        String email = "closed-" + UUID.randomUUID() + "@example.com";
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content("""
                        {"email":"%s","password":"a-very-strong-test-password","propertyName":"Test property"}
                        """.formatted(email)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value("Registration is disabled on this server"));
        assertThat(users.findByEmail(email)).isEmpty();
    }

    @Test
    void otherAccountEndpointsStayOpen() throws Exception {
        //a wrong token is a normal 4xx answer of the endpoint, not the registration refusal
        mvc.perform(post("/api/auth/verify-email").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"not-a-real-token\"}"))
                .andExpect(status().is4xxClientError())
                .andExpect(result -> assertThat(result.getResponse().getContentAsString())
                        .doesNotContain("Registration is disabled"));
    }
}
