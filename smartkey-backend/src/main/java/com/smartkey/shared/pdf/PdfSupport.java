package com.smartkey.shared.pdf;

import java.io.IOException;
import java.io.InputStream;

import org.openpdf.text.DocumentException;
import org.openpdf.text.Element;
import org.openpdf.text.Font;
import org.openpdf.text.Paragraph;
import org.openpdf.text.Phrase;
import org.openpdf.text.pdf.BaseFont;
import org.openpdf.text.pdf.PdfPCell;
import org.openpdf.text.pdf.PdfPTable;

//shared openpdf helpers: embedded dejavu fonts and simple table building blocks
public final class PdfSupport {

    private PdfSupport() {
    }

    public static BaseFont loadFont(String path) throws DocumentException, IOException {
        try (InputStream stream = PdfSupport.class.getClassLoader().getResourceAsStream(path)) {
            if (stream == null) {
                throw new IOException("font resource missing: " + path);
            }
            return BaseFont.createFont(path, BaseFont.IDENTITY_H, BaseFont.EMBEDDED, true, stream.readAllBytes(), null);
        }
    }

    public static Paragraph section(String name, Font font) {
        Paragraph paragraph = new Paragraph(name, font);
        paragraph.setSpacingBefore(14);
        paragraph.setSpacingAfter(4);
        return paragraph;
    }

    public static PdfPTable table(int columns, float... widths) throws DocumentException {
        PdfPTable table = new PdfPTable(columns);
        table.setWidthPercentage(100);
        table.setWidths(widths);
        return table;
    }

    public static PdfPCell cell(String value, Font font, int alignment) {
        PdfPCell cell = new PdfPCell(new Phrase(value, font));
        cell.setHorizontalAlignment(alignment);
        cell.setPadding(4);
        return cell;
    }

    public static void addRow(PdfPTable table, String label, String value, Font labelFont, Font valueFont) {
        table.addCell(cell(label, labelFont, Element.ALIGN_LEFT));
        table.addCell(cell(value, valueFont, Element.ALIGN_LEFT));
    }
}
