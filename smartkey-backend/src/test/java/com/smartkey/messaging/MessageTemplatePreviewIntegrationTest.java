package com.smartkey.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import com.smartkey.device.DeviceTestSupport;
import com.smartkey.messaging.smtp.EmailSender;

class MessageTemplatePreviewIntegrationTest extends DeviceTestSupport {

    @MockitoBean
    private EmailSender emailSender;

    @Test
    void everyDefaultTemplateRendersWithSampleValuesOnly() throws Exception {
        String token = createVerifiedOwnerToken();
        int messagesBefore = rows("guest_messages");
        int linksBefore = rows("reservation_guest_links");
        MvcResult list = mvc.perform(get("/api/message-templates").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andReturn();
        JsonNode templates = objectMapper.readTree(list.getResponse().getContentAsString());
        assertThat(templates).hasSize(11);

        for (JsonNode template : templates) {
            MvcResult result = preview(token, template.get("type").asText(), template.get("subjectTemplate").asText(),
                    template.get("bodyTemplate").asText()).andExpect(status().isOk()).andReturn();
            JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
            assertThat(body.get("subject").asText()).isNotBlank().doesNotContain("{{");
            assertThat(body.get("bodyHtml").asText()).isNotBlank().doesNotContain("{{");
        }
        assertThat(rows("guest_messages")).isEqualTo(messagesBefore);
        assertThat(rows("reservation_guest_links")).isEqualTo(linksBefore);
        verifyNoInteractions(emailSender);
    }

    @Test
    void anUnsavedTextIsRenderedEscapedWithPinPlaceholders() throws Exception {
        String token = createVerifiedOwnerToken();

        MvcResult result = preview(token, "D4_ACCESS_CODES", "Codes for {{cabinName}}",
                "<p>{{arrivalCode}} {{departureCode}} {{checkInInstructions}}</p><p>{{guestName}}</p>")
                .andExpect(status().isOk()).andReturn();

        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(body.get("subject").asText()).isEqualTo("Codes for Example Cabin");
        assertThat(body.get("bodyHtml").asText()).contains("[sample arrival PIN]", "[sample departure PIN]",
                "Maria Example").doesNotMatch("(?s).*\\d{6}.*");
    }

    @Test
    void invalidTemplatesAreRejectedLikeOnSave() throws Exception {
        String token = createVerifiedOwnerToken();

        preview(token, "D2_CONFIRMATION", "Hi", "<p>{{arbitrary}}</p>").andExpect(status().isBadRequest());
        preview(token, "D2_CONFIRMATION", "Hi", "<script>x</script>").andExpect(status().isBadRequest());
        preview(token, "D2_CONFIRMATION", "Hi", "<p>{{amountDue}}</p>").andExpect(status().isBadRequest());
        preview(token, "D7_CANCELLATION", "Hi", "<a href=\"{{reservationLink}}\">x</a>")
                .andExpect(status().isBadRequest());
        preview(token, "D7_PAYMENT_REMINDER", "Hi", "<p>{{amountDue}} {{dueDate}} {{totalPrice}}</p>")
                .andExpect(status().isOk());
    }

    @Test
    void anotherOwnersTemplateNeverAppearsInAPreview() throws Exception {
        String ownerA = createVerifiedOwnerToken();
        String ownerB = createVerifiedOwnerToken();
        mvc.perform(post("/api/message-templates").header("Authorization", "Bearer " + ownerA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("type", "D7_CANCELLATION",
                                "subjectTemplate", "secret subject of owner a",
                                "bodyTemplate", "<p>secret body of owner a</p>"))))
                .andExpect(status().isCreated());

        MvcResult result = preview(ownerB, "D7_CANCELLATION", "Cancelled {{cabinName}}", "<p>{{guestName}}</p>")
                .andExpect(status().isOk()).andReturn();

        assertThat(result.getResponse().getContentAsString()).doesNotContain("secret");
    }

    @Test
    void aPreviewNeedsAuthentication() throws Exception {
        mvc.perform(post("/api/message-templates/preview").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"D2_CONFIRMATION\",\"subjectTemplate\":\"Hi\",\"bodyTemplate\":\"<p>x</p>\"}"))
                .andExpect(status().isUnauthorized());
    }

    private ResultActions preview(String token, String type, String subject, String body) throws Exception {
        return mvc.perform(post("/api/message-templates/preview").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("type", type, "subjectTemplate", subject,
                        "bodyTemplate", body))));
    }

    private int rows(String table) {
        return jdbc.queryForObject("select count(*) from " + table, Integer.class);
    }
}
