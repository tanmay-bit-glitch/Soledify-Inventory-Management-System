package com.soledify.warehouse;

import com.soledify.warehouse.WarehouseModels.StockPosition;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.stream.Stream;

public final class InventoryCsv {
    private InventoryCsv() {}

    static void write(OutputStream output, Stream<StockPosition> rows, String currency, boolean includeCost) throws IOException {
        Writer writer = new OutputStreamWriter(output, StandardCharsets.UTF_8);
        if (includeCost) {
            csvRow(writer, "SKU", "Material", "Category", "Bin", "Unit", "Physical", "Unavailable", "Reserved",
                    "Available", "Incoming", "Outgoing", "Reorder level", "Inventory value (" + currency + ")");
        } else {
            csvRow(writer, "SKU", "Material", "Category", "Bin", "Unit", "Physical", "Unavailable", "Reserved",
                    "Available", "Incoming", "Outgoing", "Reorder level");
        }
        var iterator = rows.iterator();
        while (iterator.hasNext()) {
            var item = iterator.next();
            if (includeCost) {
                csvRow(writer, item.sku(), item.material(), item.category(), item.location(), item.unit(), item.physical(),
                        item.unavailable(), item.reserved(), item.available(), item.incoming(), item.outgoing(),
                        item.reorderLevel(), item.inventoryValue());
            } else {
                csvRow(writer, item.sku(), item.material(), item.category(), item.location(), item.unit(), item.physical(),
                        item.unavailable(), item.reserved(), item.available(), item.incoming(), item.outgoing(),
                        item.reorderLevel());
            }
        }
        writer.flush();
    }

    public static void csvRow(Writer output, Object... values) throws IOException {
        for (int index = 0; index < values.length; index++) {
            if (index > 0) {
                output.write(',');
            }
            Object value = values[index];
            output.write(value instanceof Number ? value.toString() : textCell(value == null ? "" : value.toString()));
        }
        output.write("\r\n");
    }

    static String textCell(String value) {
        String trimmed = value.stripLeading();
        boolean formula = (!trimmed.isEmpty() && "=+-@＝＋－＠".indexOf(trimmed.charAt(0)) >= 0)
                || (!value.isEmpty() && "\t\r\n".indexOf(value.charAt(0)) >= 0);
        String safe = formula ? "'" + value : value;
        return "\"" + safe.replace("\"", "\"\"") + "\"";
    }
}
