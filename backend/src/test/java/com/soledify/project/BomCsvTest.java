package com.soledify.project;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.StringReader;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class BomCsvTest {
    private static final String HEADER = String.join(",", BomCsv.HEADER) + "\n";

    @Test
    void acceptsQuotedFieldsAndEmptyTrailingRemarks() throws Exception {
        var rows = BomCsv.read(new StringReader(HEADER
                + "SKU-A,1,,2027-01-01,false,\"Line 1, \"\"quoted\"\"\nLine 2\"\n"
                + "SKU-B,2,,2027-01-01,true,"));
        assertEquals(List.of("SKU-A", "1", "", "2027-01-01", "false", "Line 1, \"quoted\"\nLine 2"), rows.getFirst());
        assertEquals("", rows.getLast().getLast());
    }

    @Test
    void rejectsMalformedQuotesAndExtraColumns() {
        assertThrows(ResponseStatusException.class, () -> BomCsv.read(new StringReader(HEADER
                + "SKU-A,1,,2027-01-01,false,\"unfinished")));
        assertThrows(ResponseStatusException.class, () -> BomCsv.read(new StringReader(HEADER
                + "SKU-A,1,,2027-01-01,false,remarks,extra")));
    }
}
