package com.smartkey.payment;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.openpdf.text.Document;
import org.openpdf.text.DocumentException;
import org.openpdf.text.Element;
import org.openpdf.text.Font;
import org.openpdf.text.PageSize;
import org.openpdf.text.Paragraph;
import org.openpdf.text.Phrase;
import org.openpdf.text.pdf.BaseFont;
import org.openpdf.text.pdf.PdfPCell;
import org.openpdf.text.pdf.PdfPTable;
import org.openpdf.text.pdf.PdfWriter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.smartkey.shared.error.NotFoundException;

//informational pro-forma: a payment summary that is not a fiscal invoice
@Service
public class ProFormaService {

    static final String DISCLAIMER = "Document informativ, nu este factură fiscală și nu ține loc de factură.";

    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    private final JdbcTemplate jdbc;
    private final PaymentService payments;
    private final PaymentRecordRepository paymentRecords;
    private final RefundRecordRepository refundRecords;
    private final Clock clock;

    public ProFormaService(JdbcTemplate jdbc, PaymentService payments, PaymentRecordRepository paymentRecords,
                           RefundRecordRepository refundRecords, Clock clock) {
        this.jdbc = jdbc;
        this.payments = payments;
        this.paymentRecords = paymentRecords;
        this.refundRecords = refundRecords;
        this.clock = clock;
    }

    private record Movement(Instant at, String kind, String method, BigDecimal amount) {
    }

    @Transactional(readOnly = true)
    public byte[] generate(UUID ownerId, UUID reservationId) {
        List<Map<String, Object>> rows = jdbc.queryForList("select r.guest_name, r.guest_count, r.check_in_at, "
                + "r.check_out_at, r.status, r.deposit_due_at, r.balance_due_at, c.name as cabin_name, "
                + "p.name as property_name, p.timezone from reservations r join cabins c on c.id = r.cabin_id "
                + "join properties p on p.id = c.property_id where r.id = ? and p.owner_id = ?",
                reservationId, ownerId);
        if (rows.isEmpty()) {
            throw new NotFoundException("reservation not found");
        }
        Map<String, Object> row = rows.get(0);
        PaymentSummary summary = payments.summary(ownerId, reservationId);
        ZoneId zone = ZoneId.of((String) row.get("timezone"));
        List<Movement> movements = new ArrayList<>();
        paymentRecords.findAllByReservationIdOrderByReceivedAtDesc(reservationId).forEach(payment ->
                movements.add(new Movement(payment.getReceivedAt(), "Plată", methodLabel(payment.getMethod().name()),
                        payment.getAmount())));
        refundRecords.findAllByReservationIdOrderByRefundedAtDesc(reservationId).forEach(refund ->
                movements.add(new Movement(refund.getRefundedAt(), "Rambursare", methodLabel(refund.getMethod().name()),
                        refund.getAmount().negate())));
        movements.sort(Comparator.comparing(Movement::at));
        try {
            return render(reservationId, row, summary, movements, zone);
        } catch (DocumentException | IOException e) {
            throw new IllegalStateException("the pro-forma could not be generated", e);
        }
    }

    private byte[] render(UUID reservationId, Map<String, Object> row, PaymentSummary summary,
                          List<Movement> movements, ZoneId zone) throws DocumentException, IOException {
        BaseFont regular = loadFont("fonts/DejaVuSans.ttf");
        BaseFont bold = loadFont("fonts/DejaVuSans-Bold.ttf");
        Font title = new Font(bold, 16);
        Font heading = new Font(bold, 11);
        Font text = new Font(regular, 10);
        Font strong = new Font(bold, 10);
        Font small = new Font(regular, 8);
        String currency = summary.currency() == null ? "" : " " + summary.currency();

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document document = new Document(PageSize.A4, 40, 40, 40, 40);
        PdfWriter.getInstance(document, out);
        document.open();
        document.add(new Paragraph("Proformă / Sumar de plată", title));
        document.add(new Paragraph("Număr: PF-" + reservationId.toString().substring(0, 8).toUpperCase()
                + " · Emisă la " + DATE_TIME.format(clock.instant().atZone(zone)), text));
        Paragraph disclaimer = new Paragraph(DISCLAIMER, strong);
        disclaimer.setSpacingBefore(6);
        document.add(disclaimer);

        document.add(section("Rezervare", heading));
        PdfPTable details = table(2, 35, 65);
        addRow(details, "Proprietate", (String) row.get("property_name"), text, strong);
        addRow(details, "Cabană", (String) row.get("cabin_name"), text, strong);
        addRow(details, "Oaspete", (String) row.get("guest_name"), text, strong);
        addRow(details, "Număr oaspeți", String.valueOf(row.get("guest_count")), text, strong);
        addRow(details, "Sosire", formatInstant(row.get("check_in_at"), zone, DATE_TIME), text, strong);
        addRow(details, "Plecare", formatInstant(row.get("check_out_at"), zone, DATE_TIME), text, strong);
        document.add(details);

        document.add(section("Sume", heading));
        PdfPTable amounts = table(2, 55, 45);
        addRow(amounts, "Preț total", money(summary.totalPrice(), currency), text, strong);
        addRow(amounts, "Avans", money(summary.depositAmount(), currency), text, strong);
        addRow(amounts, "Scadență avans", formatInstant(row.get("deposit_due_at"), zone, DATE), text, strong);
        addRow(amounts, "Scadență sold", formatInstant(row.get("balance_due_at"), zone, DATE), text, strong);
        addRow(amounts, "Total încasat", money(summary.paidTotal(), currency), text, strong);
        addRow(amounts, "Total rambursat", money(summary.refundedTotal(), currency), text, strong);
        addRow(amounts, "Rest de plată", money(summary.balanceDue(), currency), strong, strong);
        if (summary.cancellationPenaltyAmount() != null) {
            addRow(amounts, "Penalizare de anulare", money(summary.cancellationPenaltyAmount(), currency), text, strong);
            addRow(amounts, "Rambursare sugerată", money(summary.suggestedRefund(), currency), text, strong);
        }
        document.add(amounts);

        document.add(section("Încasări și rambursări", heading));
        if (movements.isEmpty()) {
            document.add(new Paragraph("Nu există încasări sau rambursări înregistrate.", text));
        } else {
            PdfPTable list = table(4, 30, 25, 25, 20);
            for (String header : List.of("Data", "Tip", "Metodă", "Sumă")) {
                list.addCell(cell(header, strong, Element.ALIGN_LEFT));
            }
            for (Movement movement : movements) {
                list.addCell(cell(DATE_TIME.format(movement.at().atZone(zone)), text, Element.ALIGN_LEFT));
                list.addCell(cell(movement.kind(), text, Element.ALIGN_LEFT));
                list.addCell(cell(movement.method(), text, Element.ALIGN_LEFT));
                list.addCell(cell(movement.amount().setScale(2).toPlainString(), text, Element.ALIGN_RIGHT));
            }
            document.add(list);
        }

        Paragraph footer = new Paragraph(DISCLAIMER + " Sumele sunt cele înregistrate manual în SmartKey.", small);
        footer.setSpacingBefore(16);
        document.add(footer);
        document.close();
        return out.toByteArray();
    }

    private static BaseFont loadFont(String path) throws DocumentException, IOException {
        try (InputStream stream = ProFormaService.class.getClassLoader().getResourceAsStream(path)) {
            if (stream == null) {
                throw new IOException("font resource missing: " + path);
            }
            return BaseFont.createFont(path, BaseFont.IDENTITY_H, BaseFont.EMBEDDED, true, stream.readAllBytes(), null);
        }
    }

    private static Paragraph section(String name, Font font) {
        Paragraph paragraph = new Paragraph(name, font);
        paragraph.setSpacingBefore(14);
        paragraph.setSpacingAfter(4);
        return paragraph;
    }

    private static PdfPTable table(int columns, float... widths) throws DocumentException {
        PdfPTable table = new PdfPTable(columns);
        table.setWidthPercentage(100);
        table.setWidths(widths);
        return table;
    }

    private static void addRow(PdfPTable table, String label, String value, Font labelFont, Font valueFont) {
        table.addCell(cell(label, labelFont, Element.ALIGN_LEFT));
        table.addCell(cell(value, valueFont, Element.ALIGN_LEFT));
    }

    private static PdfPCell cell(String value, Font font, int alignment) {
        PdfPCell cell = new PdfPCell(new Phrase(value, font));
        cell.setHorizontalAlignment(alignment);
        cell.setPadding(4);
        return cell;
    }

    private static String money(BigDecimal amount, String currency) {
        return amount == null ? "-" : amount.setScale(2).toPlainString() + currency;
    }

    private static String formatInstant(Object value, ZoneId zone, DateTimeFormatter format) {
        if (value == null) {
            return "-";
        }
        Instant instant = value instanceof Timestamp timestamp ? timestamp.toInstant() : (Instant) value;
        return format.format(instant.atZone(zone));
    }

    private static String methodLabel(String method) {
        return switch (method) {
            case "CASH" -> "Numerar";
            case "BANK_TRANSFER" -> "Transfer bancar";
            case "REVOLUT" -> "Revolut";
            default -> method;
        };
    }
}
