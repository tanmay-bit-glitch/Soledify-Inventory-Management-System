package com.soledify.export;

import com.lowagie.text.Document;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.Rectangle;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;

@Service
public class DocumentExportService {

    public static final MediaType XLSX_MEDIA_TYPE = MediaType.parseMediaType(
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    );

    private static final Color NAVY = new Color(25, 45, 70);
    private static final Color SLATE = new Color(86, 103, 122);
    private static final Color HEADER_BG = new Color(241, 244, 248);
    private static final Color STRIPE_BG = new Color(248, 250, 253);
    private static final Color BORDER = new Color(220, 226, 234);
    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm z")
            .withZone(ZoneId.of("Asia/Kolkata"));

    public record MetaField(String label, String value) {}

    public record SummaryLine(String label, String value) {}

    public record TableSpec(
            List<String> headers,
            List<List<Object>> rows,
            float[] columnWidths,
            boolean[] rightAlign
    ) {
        public TableSpec(List<String> headers, List<List<Object>> rows) {
            this(headers, rows, null, null);
        }
    }

    public record ReportDocument(
            String title,
            String subtitle,
            List<MetaField> metadata,
            TableSpec table,
            List<SummaryLine> summary,
            String footerNote
    ) {}

    public ResponseEntity<byte[]> pdfResponse(String filename, ReportDocument doc, boolean landscape) {
        byte[] bytes = renderPdf(doc, landscape);
        return attachment(filename, MediaType.APPLICATION_PDF, bytes);
    }

    public ResponseEntity<byte[]> excelResponse(String filename, String sheetName, ReportDocument doc) {
        byte[] bytes = renderExcel(sheetName, doc);
        return attachment(filename, XLSX_MEDIA_TYPE, bytes);
    }

    private ResponseEntity<byte[]> attachment(String filename, MediaType type, byte[] bytes) {
        var headers = new HttpHeaders();
        headers.setContentType(type);
        headers.setContentDisposition(ContentDisposition.attachment().filename(filename).build());
        headers.setContentLength(bytes.length);
        return ResponseEntity.ok().headers(headers).body(bytes);
    }

    public byte[] renderPdf(ReportDocument doc, boolean landscape) {
        var pageSize = landscape ? PageSize.A4.rotate() : PageSize.A4;
        var out = new ByteArrayOutputStream();
        try (var pdf = new Document(pageSize, 32, 32, 34, 34)) {
            PdfWriter.getInstance(pdf, out);
            pdf.open();

            Font brandFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 10, NAVY);
            Font titleFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 17, NAVY);
            Font subFont = FontFactory.getFont(FontFactory.HELVETICA, 9.5f, SLATE);
            Font labelFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 8.5f, SLATE);
            Font valFont = FontFactory.getFont(FontFactory.HELVETICA, 9.5f, Color.DARK_GRAY);
            Font thFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 8.5f, NAVY);
            Font tdFont = FontFactory.getFont(FontFactory.HELVETICA, 8.5f, Color.DARK_GRAY);
            Font summaryFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 9.5f, NAVY);

            var brand = new Paragraph("SOLEDIFY SYSTEMS · OPERATIONS & COMMERCIAL EXPORT", brandFont);
            brand.setSpacingAfter(4);
            pdf.add(brand);

            var title = new Paragraph(doc.title(), titleFont);
            title.setSpacingAfter(2);
            pdf.add(title);

            String subText = (doc.subtitle() == null || doc.subtitle().isBlank())
                    ? "Generated " + TS_FMT.format(Instant.now())
                    : doc.subtitle() + " · Generated " + TS_FMT.format(Instant.now());
            var sub = new Paragraph(subText, subFont);
            sub.setSpacingAfter(12);
            pdf.add(sub);

            if (doc.metadata() != null && !doc.metadata().isEmpty()) {
                int cols = Math.min(4, Math.max(2, doc.metadata().size()));
                var metaTable = new PdfPTable(cols);
                metaTable.setWidthPercentage(100);
                metaTable.setSpacingAfter(14);
                for (MetaField field : doc.metadata()) {
                    var cell = new PdfPCell();
                    cell.setBorderColor(BORDER);
                    cell.setBackgroundColor(HEADER_BG);
                    cell.setPadding(6);
                    var p = new Paragraph();
                    p.add(new Phrase(field.label() + "\n", labelFont));
                    p.add(new Phrase(safe(field.value()), valFont));
                    cell.addElement(p);
                    metaTable.addCell(cell);
                }
                int remainder = doc.metadata().size() % cols;
                if (remainder != 0) {
                    for (int i = remainder; i < cols; i++) {
                        var blank = new PdfPCell(new Phrase(""));
                        blank.setBorderColor(BORDER);
                        blank.setBackgroundColor(HEADER_BG);
                        metaTable.addCell(blank);
                    }
                }
                pdf.add(metaTable);
            }

            if (doc.table() != null && !doc.table().headers().isEmpty()) {
                var spec = doc.table();
                int colCount = spec.headers().size();
                var table = new PdfPTable(colCount);
                table.setWidthPercentage(100);
                table.setHeaderRows(1);
                if (spec.columnWidths() != null && spec.columnWidths().length == colCount) {
                    table.setWidths(spec.columnWidths());
                }

                for (int c = 0; c < colCount; c++) {
                    var cell = new PdfPCell(new Phrase(spec.headers().get(c), thFont));
                    cell.setBackgroundColor(HEADER_BG);
                    cell.setBorderColor(BORDER);
                    cell.setPadding(6);
                    if (spec.rightAlign() != null && c < spec.rightAlign().length && spec.rightAlign()[c]) {
                        cell.setHorizontalAlignment(Element.ALIGN_RIGHT);
                    }
                    table.addCell(cell);
                }

                List<List<Object>> rows = spec.rows() == null ? List.of() : spec.rows();
                if (rows.isEmpty()) {
                    var empty = new PdfPCell(new Phrase("No records found.", tdFont));
                    empty.setColspan(colCount);
                    empty.setPadding(10);
                    empty.setBorderColor(BORDER);
                    table.addCell(empty);
                } else {
                    for (int r = 0; r < rows.size(); r++) {
                        List<Object> row = rows.get(r);
                        Color bg = (r % 2 == 1) ? STRIPE_BG : Color.WHITE;
                        for (int c = 0; c < colCount; c++) {
                            Object val = c < row.size() ? row.get(c) : "";
                            var cell = new PdfPCell(new Phrase(formatCell(val), tdFont));
                            cell.setBackgroundColor(bg);
                            cell.setBorderColor(BORDER);
                            cell.setPadding(5);
                            boolean alignRight = (spec.rightAlign() != null && c < spec.rightAlign().length && spec.rightAlign()[c])
                                    || val instanceof Number;
                            if (alignRight) {
                                cell.setHorizontalAlignment(Element.ALIGN_RIGHT);
                            }
                            table.addCell(cell);
                        }
                    }
                }
                table.setSpacingAfter(12);
                pdf.add(table);
            }

            if (doc.summary() != null && !doc.summary().isEmpty()) {
                var sumTable = new PdfPTable(2);
                sumTable.setWidthPercentage(45);
                sumTable.setHorizontalAlignment(Element.ALIGN_RIGHT);
                sumTable.setSpacingAfter(10);
                for (SummaryLine line : doc.summary()) {
                    var lCell = new PdfPCell(new Phrase(line.label(), labelFont));
                    lCell.setBorder(Rectangle.TOP | Rectangle.BOTTOM);
                    lCell.setBorderColor(BORDER);
                    lCell.setPadding(5);
                    var vCell = new PdfPCell(new Phrase(safe(line.value()), summaryFont));
                    vCell.setBorder(Rectangle.TOP | Rectangle.BOTTOM);
                    vCell.setBorderColor(BORDER);
                    vCell.setHorizontalAlignment(Element.ALIGN_RIGHT);
                    vCell.setPadding(5);
                    sumTable.addCell(lCell);
                    sumTable.addCell(vCell);
                }
                pdf.add(sumTable);
            }

            if (doc.footerNote() != null && !doc.footerNote().isBlank()) {
                var note = new Paragraph(doc.footerNote(), subFont);
                note.setSpacingBefore(6);
                pdf.add(note);
            }
        }
        return out.toByteArray();
    }

    public byte[] renderExcel(String sheetName, ReportDocument doc) {
        try (var workbook = new XSSFWorkbook(); var out = new ByteArrayOutputStream()) {
            String safeSheet = sanitizeSheetName(sheetName);
            var sheet = workbook.createSheet(safeSheet);

            var titleFont = workbook.createFont();
            titleFont.setBold(true);
            titleFont.setFontHeightInPoints((short) 14);
            titleFont.setColor(IndexedColors.DARK_BLUE.getIndex());

            var headerFont = workbook.createFont();
            headerFont.setBold(true);
            headerFont.setColor(IndexedColors.WHITE.getIndex());

            var boldFont = workbook.createFont();
            boldFont.setBold(true);

            CellStyle titleStyle = workbook.createCellStyle();
            titleStyle.setFont(titleFont);

            CellStyle headerStyle = workbook.createCellStyle();
            headerStyle.setFont(headerFont);
            headerStyle.setFillForegroundColor(IndexedColors.DARK_TEAL.getIndex());
            headerStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            headerStyle.setBorderBottom(BorderStyle.THIN);

            CellStyle labelStyle = workbook.createCellStyle();
            labelStyle.setFont(boldFont);

            CellStyle numStyle = workbook.createCellStyle();
            numStyle.setAlignment(HorizontalAlignment.RIGHT);

            int rowIdx = 0;
            Row titleRow = sheet.createRow(rowIdx++);
            Cell titleCell = titleRow.createCell(0);
            titleCell.setCellValue(doc.title());
            titleCell.setCellStyle(titleStyle);

            if (doc.subtitle() != null && !doc.subtitle().isBlank()) {
                Row subRow = sheet.createRow(rowIdx++);
                subRow.createCell(0).setCellValue(doc.subtitle());
            }

            if (doc.metadata() != null && !doc.metadata().isEmpty()) {
                rowIdx++;
                for (MetaField field : doc.metadata()) {
                    Row metaRow = sheet.createRow(rowIdx++);
                    Cell lc = metaRow.createCell(0);
                    lc.setCellValue(field.label());
                    lc.setCellStyle(labelStyle);
                    metaRow.createCell(1).setCellValue(safe(field.value()));
                }
            }

            rowIdx++;
            int colCount = 2;
            if (doc.table() != null && !doc.table().headers().isEmpty()) {
                var spec = doc.table();
                colCount = spec.headers().size();
                Row hRow = sheet.createRow(rowIdx++);
                for (int c = 0; c < colCount; c++) {
                    Cell cell = hRow.createCell(c);
                    cell.setCellValue(spec.headers().get(c));
                    cell.setCellStyle(headerStyle);
                }

                if (spec.rows() != null) {
                    for (List<Object> data : spec.rows()) {
                        Row r = sheet.createRow(rowIdx++);
                        for (int c = 0; c < colCount; c++) {
                            Cell cell = r.createCell(c);
                            Object val = c < data.size() ? data.get(c) : "";
                            if (val instanceof BigDecimal bd) {
                                cell.setCellValue(bd.doubleValue());
                                cell.setCellStyle(numStyle);
                            } else if (val instanceof Number num) {
                                cell.setCellValue(num.doubleValue());
                                cell.setCellStyle(numStyle);
                            } else {
                                cell.setCellValue(safe(val == null ? "" : val.toString()));
                            }
                        }
                    }
                }
            }

            if (doc.summary() != null && !doc.summary().isEmpty()) {
                rowIdx++;
                for (SummaryLine line : doc.summary()) {
                    Row sRow = sheet.createRow(rowIdx++);
                    Cell lc = sRow.createCell(0);
                    lc.setCellValue(line.label());
                    lc.setCellStyle(labelStyle);
                    Cell vc = sRow.createCell(1);
                    vc.setCellValue(safe(line.value()));
                    vc.setCellStyle(numStyle);
                }
            }

            for (int c = 0; c < colCount; c++) {
                sheet.autoSizeColumn(c);
                int width = sheet.getColumnWidth(c);
                sheet.setColumnWidth(c, Math.min(Math.max(width + 512, 3200), 16000));
            }

            workbook.write(out);
            return out.toByteArray();
        } catch (IOException error) {
            throw new IllegalStateException("Failed to build Excel workbook.", error);
        }
    }

    private static String sanitizeSheetName(String name) {
        String cleaned = (name == null || name.isBlank()) ? "Report" : name.replaceAll("[\\\\/?*\\[\\]:]", "-");
        return cleaned.length() > 31 ? cleaned.substring(0, 31) : cleaned;
    }

    private static String formatCell(Object val) {
        if (val == null) return "—";
        if (val instanceof BigDecimal bd) {
            return bd.stripTrailingZeros().scale() <= 0
                    ? bd.toBigInteger().toString()
                    : bd.toPlainString();
        }
        return val.toString();
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }
}
