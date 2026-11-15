package com.smartkey.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;

import org.junit.jupiter.api.Test;

import com.smartkey.messaging.domain.EmailContent;
import com.smartkey.messaging.domain.MessageType;
import com.smartkey.messaging.service.MessageTemplateRenderer;
import com.smartkey.messaging.service.DefaultMessageTemplates;

class MessageTemplateRendererTest {

    private final MessageTemplateRenderer renderer = new MessageTemplateRenderer();

    @Test
    void escapesValuesAndRendersOnlyApprovedPlaceholders() {
        EmailContent content = renderer.render(MessageType.D2_CONFIRMATION,
                "Booking for {{guestName}}",
                "<p>{{guestName}}</p><a href=\"{{reservationLink}}\">view</a>",
                Map.of("guestName", "<b>A & B</b>", "reservationLink", "https://example.test/reservation"));

        assertThat(content.subject()).isEqualTo("Booking for <b>A & B</b>");
        assertThat(content.htmlBody()).contains("&lt;b&gt;A &amp; B&lt;/b&gt;")
                .contains("href=\"https://example.test/reservation\"");
    }

    @Test
    void rejectsMissingAndUnknownValues() {
        assertThatThrownBy(() -> renderer.render(MessageType.D2_CONFIRMATION,
                "Booking", "<p>{{guestName}}</p><a href=\"{{reservationLink}}\">view</a>", Map.of()))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("missing template value");
        assertThatThrownBy(() -> renderer.validateTemplate(MessageType.D2_CONFIRMATION,
                "Booking", "<p>{{arbitraryExpression}}</p>"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("unsupported template variable");
    }

    @Test
    void rejectsActiveHtmlAndUnsafeLinks() {
        assertThatThrownBy(() -> renderer.validateTemplate(MessageType.D2_CONFIRMATION,
                "Booking", "<script>alert(1)</script>"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("unsupported HTML element");
        assertThatThrownBy(() -> renderer.validateTemplate(MessageType.D2_CONFIRMATION,
                "Booking", "<a href=\"https://example.test\">view</a>"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("only the reservation link");
        assertThatThrownBy(() -> renderer.validateTemplate(MessageType.D2_CONFIRMATION,
                "Booking", "<a href=\"{{reservationLink}}\" target=\"_blank\">view</a>"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("only the reservation link");
    }

    @Test
    void requiresBothCodesAndInstructionsInD4() {
        assertThatThrownBy(() -> renderer.validateTemplate(MessageType.D4_ACCESS_CODES,
                "Access", "<p>{{arrivalCode}}</p><p>{{checkInInstructions}}</p>"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("both access codes");
        renderer.validateTemplate(MessageType.D4_ACCESS_CODES, "Access",
                "<p>{{arrivalCode}}</p><p>{{departureCode}}</p><p>{{checkInInstructions}}</p>");
    }

    @Test
    void defaultD6TemplateThanksTheGuestAndRequestsAReview() {
        var template = new DefaultMessageTemplates().get(MessageType.D6_POST_STAY_REVIEW);
        assertThat(template.body().toLowerCase()).contains("thank", "review");
        renderer.validateTemplate(MessageType.D6_POST_STAY_REVIEW, template.subject(), template.body());
    }
}
