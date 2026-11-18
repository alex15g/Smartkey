package com.smartkey.cabin;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import com.smartkey.device.DeviceTestSupport;

class CabinControllerIntegrationTest extends DeviceTestSupport {

    @Test
    void listReturnsCabinsWithAndWithoutFacilities() throws Exception {
        String token = registerAndGetToken();
        mvc.perform(post("/api/cabins").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"cabană fără facilități","description":"","capacity":2,
                                 "houseRules":"","facilities":[],"featured":false}
                                """))
                .andExpect(status().isCreated());
        createCabin(token);

        mvc.perform(get("/api/cabins").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].facilities[0]").value("Wi-Fi"))
                .andExpect(jsonPath("$[1].facilities").isEmpty());
    }

    @Test
    void createReloadGetUpdateAndDeactivateAllReturnFacilityData() throws Exception {
        String token = registerAndGetToken();
        String cabinId = createCabin(token);

        mvc.perform(get("/api/cabins").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].facilities[0]").value("Wi-Fi"));
        mvc.perform(get("/api/cabins/" + cabinId).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.facilities[0]").value("Wi-Fi"));
        mvc.perform(put("/api/cabins/" + cabinId).header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"cabana actualizată","description":"","capacity":4,
                                 "houseRules":"","facilities":["Saună"],"featured":true}
                                """))
                .andExpect(status().isOk()).andExpect(jsonPath("$.facilities[0]").value("Saună"));
        mvc.perform(post("/api/cabins/" + cabinId + "/deactivate").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false))
                .andExpect(jsonPath("$.facilities[0]").value("Saună"));
    }
}
