package com.smartkey.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.parser.PdfTextExtractor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

class ProFormaPdfIntegrationTest extends PaymentFlowSupport {

    @Test
    void theProFormaListsTheAmountsPaymentsRefundsAndTheDisclaimer() throws Exception {
        Stay stay = pricedStay();
        terms(stay, "100.00", "\"2027-02-01T10:00:00Z\"", "null").andExpect(status().isOk());
        pay(stay, "150.00");
        refund(stay, "30.00").andExpect(status().isOk());
        cancel(stay);
        penalty(stay.token(), stay.reservationId(), "70.00", "late").andExpect(status().isOk());

        MvcResult result = mvc.perform(get("/api/reservations/" + stay.reservationId() + "/pro-forma.pdf")
                        .header("Authorization", "Bearer " + stay.token()))
                .andExpect(status().isOk()).andReturn();
        assertThat(result.getResponse().getContentType()).isEqualTo(MediaType.APPLICATION_PDF_VALUE);
        assertThat(result.getResponse().getHeader(HttpHeaders.CONTENT_DISPOSITION))
                .contains("attachment").contains("proforma-");
        assertThat(result.getResponse().getHeader(HttpHeaders.CACHE_CONTROL)).contains("no-store");
        byte[] pdf = result.getResponse().getContentAsByteArray();
        assertThat(new String(pdf, 0, 5, java.nio.charset.StandardCharsets.US_ASCII)).isEqualTo("%PDF-");

        String text = textOf(pdf);
        assertThat(text).contains("Proformă / Sumar de plată")
                .contains("Document informativ, nu este factură fiscală")
                .contains("ion popescu").contains("cabana lac")
                .contains("Total încasat").contains("150.00 RON")
                .contains("Total rambursat").contains("30.00 RON")
                .contains("Rest de plată").contains(stay.total().subtract(new java.math.BigDecimal("120.00"))
                        .setScale(2).toPlainString() + " RON")
                .contains("Penalizare de anulare").contains("70.00 RON")
                .contains("Rambursare").contains("-30.00")
                .contains("Transfer bancar")
                .contains("01.02.2027");
        //no guest contact data or tokens in the document
        assertThat(text).doesNotContain("@").doesNotContain("ion@example.com");
        assertThat(jdbc.queryForObject("select count(*) from owner_audit_log where entity_id = ? "
                + "and action = 'PRO_FORMA_DOWNLOADED'", Integer.class, UUID.fromString(stay.reservationId())))
                .isEqualTo(1);
    }

    @Test
    void aReservationWithoutPaymentsStillProducesADocument() throws Exception {
        Stay stay = pricedStay();
        MvcResult result = mvc.perform(get("/api/reservations/" + stay.reservationId() + "/pro-forma.pdf")
                        .header("Authorization", "Bearer " + stay.token()))
                .andExpect(status().isOk()).andReturn();
        String text = textOf(result.getResponse().getContentAsByteArray());
        assertThat(text).contains("Nu există încasări sau rambursări înregistrate.")
                .contains("Rest de plată").contains(stay.total().setScale(2).toPlainString() + " RON");
    }

    @Test
    void theProFormaStaysInsideTheOwnersReservationsAndNeedsAuthentication() throws Exception {
        Stay stay = pricedStay();
        String intruder = createVerifiedOwnerToken();

        mvc.perform(get("/api/reservations/" + stay.reservationId() + "/pro-forma.pdf")
                        .header("Authorization", "Bearer " + intruder))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/reservations/" + UUID.randomUUID() + "/pro-forma.pdf")
                        .header("Authorization", "Bearer " + stay.token()))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/reservations/" + stay.reservationId() + "/pro-forma.pdf"))
                .andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("select count(*) from owner_audit_log where entity_id = ? "
                + "and action = 'PRO_FORMA_DOWNLOADED'", Integer.class, UUID.fromString(stay.reservationId())))
                .isZero();
    }

    private static String textOf(byte[] pdf) throws Exception {
        PdfReader reader = new PdfReader(pdf);
        try {
            PdfTextExtractor extractor = new PdfTextExtractor(reader);
            StringBuilder text = new StringBuilder();
            for (int page = 1; page <= reader.getNumberOfPages(); page++) {
                text.append(extractor.getTextFromPage(page)).append('\n');
            }
            return text.toString();
        } finally {
            reader.close();
        }
    }
}
