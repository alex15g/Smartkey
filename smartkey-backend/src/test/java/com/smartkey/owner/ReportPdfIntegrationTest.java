package com.smartkey.owner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.parser.PdfTextExtractor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import com.smartkey.device.DeviceTestSupport;

class ReportPdfIntegrationTest extends DeviceTestSupport {

    private final String from = LocalDate.now().minusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC).toString();
    private final String to = LocalDate.now().plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC).toString();

    @Test
    void thePdfHasTheSameRowsAsTheCsvAndIsAudited() throws Exception {
        Setup setup = setupAroundNow();
        jdbc.update("update cabins set name = ? where id = ?", "Cabană Șură Țării", UUID.fromString(setup.cabinId()));
        expense(setup.token(), setup.cabinId(), "18.25");

        MvcResult result = pdf(setup.token()).andExpect(status().isOk()).andReturn();
        assertThat(result.getResponse().getContentType()).isEqualTo(MediaType.APPLICATION_PDF_VALUE);
        assertThat(result.getResponse().getHeader(HttpHeaders.CONTENT_DISPOSITION))
                .contains("attachment").contains("smartkey-report.pdf");
        assertThat(result.getResponse().getHeader(HttpHeaders.CACHE_CONTROL)).contains("no-store");
        byte[] bytes = result.getResponse().getContentAsByteArray();
        assertThat(new String(bytes, 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");

        String text = textOf(bytes);
        assertThat(text).contains("Raport SmartKey").contains("Perioada:").contains("Cheltuieli")
                .contains("Încasat").contains("Profit net").contains("Cabană Șură Țării");

        //every non empty csv value of the owner appears in the pdf
        String csv = mvc.perform(get("/api/reports/summary.csv").header("Authorization", "Bearer " + setup.token())
                        .param("from", from).param("to", to))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        String[] lines = csv.split("\r\n");
        assertThat(lines.length).isGreaterThan(1);
        for (int line = 1; line < lines.length; line++) {
            for (String cell : lines[line].split(",")) {
                String value = cell.replace("\"", "");
                if (!value.isEmpty()) {
                    assertThat(text).as("csv value " + value).contains(value);
                }
            }
        }
        assertThat(text).contains("18.25").contains("-18.25");

        assertThat(jdbc.queryForObject("select count(*) from owner_audit_log where action = 'REPORT_PDF_DOWNLOADED' "
                + "and entity_type = 'REPORT' and owner_id = ? and entity_id = owner_id and detail like 'period %'",
                Integer.class, ownerIdOf(setup.token()))).isEqualTo(1);
    }

    @Test
    void thePdfNeverContainsAnotherOwnersData() throws Exception {
        Setup setup = setupAroundNow();
        String otherOwner = createVerifiedOwnerToken();
        String otherCabin = createCabin(otherOwner);
        expense(otherOwner, otherCabin, "77.00");

        String text = textOf(pdf(setup.token()).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsByteArray());
        assertThat(text).doesNotContain("77.00").doesNotContain("@");
    }

    @Test
    void anEmptyPeriodShowsTheEmptyMessage() throws Exception {
        String token = createVerifiedOwnerToken();
        String text = textOf(pdf(token).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
        assertThat(text).contains("Nu există date în perioada aleasă.");
    }

    @Test
    void thePdfNeedsAuthenticationAndValidParameters() throws Exception {
        String token = createVerifiedOwnerToken();
        mvc.perform(get("/api/reports/summary.pdf").param("from", from).param("to", to))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/reports/summary.pdf").header("Authorization", "Bearer " + token).param("to", to))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/reports/summary.pdf").header("Authorization", "Bearer " + token)
                        .param("from", "not-a-date").param("to", to))
                .andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("select count(*) from owner_audit_log where owner_id = ? "
                + "and action = 'REPORT_PDF_DOWNLOADED'", Integer.class, ownerIdOf(token))).isZero();
    }

    private org.springframework.test.web.servlet.ResultActions pdf(String token) throws Exception {
        return mvc.perform(get("/api/reports/summary.pdf").header("Authorization", "Bearer " + token)
                .param("from", from).param("to", to));
    }

    private void expense(String token, String cabinId, String amount) throws Exception {
        mvc.perform(post("/api/expenses").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"cabinId\":\"" + cabinId + "\",\"category\":\"Cleaning\",\"amount\":" + amount
                                + ",\"currency\":\"EUR\",\"spentAt\":\"" + LocalDate.now() + "\"}"))
                .andExpect(status().isOk());
    }

    private UUID ownerIdOf(String token) throws Exception {
        String payload = new String(java.util.Base64.getUrlDecoder().decode(token.split("\\.")[1]),
                StandardCharsets.UTF_8);
        return UUID.fromString(objectMapper.readTree(payload).get("sub").asText());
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
