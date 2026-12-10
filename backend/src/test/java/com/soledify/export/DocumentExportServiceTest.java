package com.soledify.export;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.soledify.export.DocumentExportService.MetaField;
import com.soledify.export.DocumentExportService.ReportDocument;
import com.soledify.export.DocumentExportService.SummaryLine;
import com.soledify.export.DocumentExportService.TableSpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class DocumentExportServiceTest {

    private final DocumentExportService service = new DocumentExportService();

    @Test
    void generatesValidPdfAndExcelBinaries() {
        var doc = new ReportDocument(
                "Sample Export Report",
                "Unit test verification",
                List.of(new MetaField("Reference", "TEST-001"), new MetaField("Status", "ACTIVE")),
                new TableSpec(
                        List.of("SKU", "Material", "Qty", "Value"),
                        List.of(List.of("DEMO-PV550", "550W Solar Module", 10, new BigDecimal("89500.00")))
                ),
                List.of(new SummaryLine("Total (INR)", "89500.00")),
                "Generated for verification."
        );

        byte[] pdf = service.renderPdf(doc, false);
        assertTrue(pdf.length > 500);
        assertEquals("%PDF-", new String(pdf, 0, 5, StandardCharsets.US_ASCII));

        byte[] xlsx = service.renderExcel("Test Report", doc);
        assertTrue(xlsx.length > 1000);
        assertEquals('P', (char) xlsx[0]);
        assertEquals('K', (char) xlsx[1]);
    }
}
