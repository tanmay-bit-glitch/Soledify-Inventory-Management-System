package com.soledify.project;

import java.io.IOException;
import java.io.PushbackReader;
import java.io.Reader;
import java.util.ArrayList;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

final class BomCsv {
    static final List<String> HEADER = List.of("sku", "required", "warehouse_code", "required_by", "critical", "remarks");
    private static final int MAX_CHARS = 400_000;
    private static final int MAX_ROWS = 501;

    private BomCsv() {}

    static List<List<String>> read(Reader input) throws IOException {
        var reader = new PushbackReader(input, 1);
        int first = reader.read();
        if (first != -1 && first != '\uFEFF') reader.unread(first);

        var rows = new ArrayList<List<String>>();
        var fields = new ArrayList<String>();
        var cell = new StringBuilder();
        boolean quoted = false;
        boolean closed = false;
        boolean touched = false;
        int count = 0;
        for (int next; (next = reader.read()) != -1;) {
            if (++count > MAX_CHARS) throw invalid("CSV files must contain at most 400,000 characters.");
            char c = (char) next;
            touched = true;
            if (quoted) {
                if (c == '"') {
                    quoted = false;
                    closed = true;
                } else {
                    cell.append(c);
                }
                continue;
            }
            if (closed && c == '"') {
                cell.append('"');
                quoted = true;
                closed = false;
                continue;
            }
            if (c == ',' || c == '\r' || c == '\n') {
                fields.add(cell.toString());
                cell.setLength(0);
                closed = false;
                if (fields.size() > HEADER.size() || (fields.size() == HEADER.size() && c == ',')) {
                    throw invalid("CSV rows must have six columns.");
                }
                if (c == ',') continue;
                if (c == '\r') {
                    int following = reader.read();
                    if (following != '\n' && following != -1) reader.unread(following);
                }
                if (fields.size() > 1 || !fields.getFirst().isBlank()) addRow(rows, fields);
                fields = new ArrayList<>();
                touched = false;
            } else if (c == '"' && cell.isEmpty() && !closed) {
                quoted = true;
            } else if (closed || c == '"') {
                throw invalid("Invalid CSV quoting.");
            } else {
                cell.append(c);
            }
        }
        if (quoted) throw invalid("A quoted CSV field is missing its closing quote.");
        if (touched) {
            fields.add(cell.toString());
            addRow(rows, fields);
        }
        if (rows.size() < 2 || !rows.getFirst().equals(HEADER)) {
            throw invalid("Use the BOM import header and include at least one material row.");
        }
        return rows.subList(1, rows.size());
    }

    private static void addRow(List<List<String>> rows, List<String> fields) {
        if (rows.size() == MAX_ROWS) throw invalid("Import at most 500 material rows at a time.");
        if (fields.size() != HEADER.size()) throw invalid("CSV rows must have six columns.");
        rows.add(fields);
    }

    private static ResponseStatusException invalid(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
