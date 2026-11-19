package com.smartkey.owner;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

import org.openpdf.text.Document;
import org.openpdf.text.DocumentException;
import org.openpdf.text.Element;
import org.openpdf.text.Font;
import org.openpdf.text.PageSize;
import org.openpdf.text.Paragraph;
import org.openpdf.text.pdf.BaseFont;
import org.openpdf.text.pdf.PdfPTable;
import org.openpdf.text.pdf.PdfWriter;
import org.springframework.stereotype.Service;

import com.smartkey.shared.pdf.PdfSupport;

//pdf version of the cabin report, same rows and columns as the csv export
@Service
public class OwnerReportPdfService {

    static final ZoneId DISPLAY_ZONE = ZoneId.of("Europe/Bucharest");
    static final String EMPTY = "Nu există date în perioada aleasă.";
    static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");

    //header label and the row key of each column, in csv order
    private static final String[][] COLUMNS = {
            {"Cabană", "cabinName"}, {"Monedă", "currency"}, {"Rezervări", "reservations"},
            {"Valoare rezervări", "bookingValue"}, {"Încasat", "collected"}, {"Cheltuieli", "expenses"},
            {"Profit net", "netProfit"}, {"Nopți ocupate", "occupiedNights"}, {"Ocupare %", "occupancyPercent"},
            {"Tarif mediu/noapte", "averageNightlyRate"}, {"Șederea medie (nopți)", "averageStayNights"}};
    private static final float[] WIDTHS = {16, 7, 8, 10, 9, 9, 9, 8, 8, 8, 8};

    public byte[] render(List<Map<String, Object>> rows, Instant from, Instant to, Instant generatedAt) {
        try {
            return write(rows, from, to, generatedAt);
        } catch (DocumentException | IOException e) {
            throw new IllegalStateException("the report pdf could not be generated", e);
        }
    }

    private byte[] write(List<Map<String, Object>> rows, Instant from, Instant to, Instant generatedAt)
            throws DocumentException, IOException {
        BaseFont regular = PdfSupport.loadFont("fonts/DejaVuSans.ttf");
        BaseFont bold = PdfSupport.loadFont("fonts/DejaVuSans-Bold.ttf");
        Font title = new Font(bold, 16);
        Font head = new Font(bold, 8);
        Font text = new Font(regular, 8);
        Font normal = new Font(regular, 10);
        Font small = new Font(regular, 8);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document document = new Document(PageSize.A4.rotate(), 30, 30, 30, 30);
        PdfWriter.getInstance(document, out);
        document.open();
        document.add(new Paragraph("Raport SmartKey", title));
        document.add(new Paragraph("Perioada: " + DATE.format(from.atZone(DISPLAY_ZONE)) + " – "
                + DATE.format(to.atZone(DISPLAY_ZONE)) + " · Generat la "
                + DATE_TIME.format(generatedAt.atZone(DISPLAY_ZONE)) + " (ora României)", normal));
        document.add(PdfSupport.section("Rezumat pe cabană și monedă", new Font(bold, 11)));
        if (rows.isEmpty()) {
            document.add(new Paragraph(EMPTY, normal));
        } else {
            PdfPTable table = PdfSupport.table(COLUMNS.length, WIDTHS);
            table.setHeaderRows(1);
            for (String[] column : COLUMNS) {
                table.addCell(PdfSupport.cell(column[0], head, Element.ALIGN_LEFT));
            }
            for (Map<String, Object> row : rows) {
                for (int i = 0; i < COLUMNS.length; i++) {
                    int alignment = i < 2 ? Element.ALIGN_LEFT : Element.ALIGN_RIGHT;
                    table.addCell(PdfSupport.cell(format(row.get(COLUMNS[i][1])), text, alignment));
                }
            }
            document.add(table);
        }
        Paragraph footer = new Paragraph("Sumele sunt cele înregistrate în SmartKey. Profitul net este încasările "
                + "minus cheltuielile din aceeași monedă.", small);
        footer.setSpacingBefore(12);
        document.add(footer);
        document.close();
        return out.toByteArray();
    }

    private static String format(Object value) {
        if (value == null) {
            return "-";
        }
        return value instanceof BigDecimal number ? number.toPlainString() : String.valueOf(value);
    }
}
