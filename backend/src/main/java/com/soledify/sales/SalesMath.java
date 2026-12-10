package com.soledify.sales;

import static com.soledify.sales.SalesModels.LineInput;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

final class SalesMath {
    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private SalesMath() {}

    record LineBreakdown(
            BigDecimal gross,
            BigDecimal discount,
            BigDecimal tax,
            BigDecimal lineTotal,
            BigDecimal discountPercent,
            BigDecimal taxPercent
    ) {}

    record Totals(
            BigDecimal subtotal,
            BigDecimal discountAmount,
            BigDecimal taxAmount,
            BigDecimal totalAmount
    ) {}

    static LineBreakdown line(LineInput item) {
        BigDecimal discPct = item.discountPercent() == null ? BigDecimal.ZERO : item.discountPercent();
        BigDecimal taxPct = item.taxPercent() == null ? BigDecimal.ZERO : item.taxPercent();
        BigDecimal gross = item.quantity().multiply(item.unitPrice());
        BigDecimal discount = gross.multiply(discPct).divide(HUNDRED, 4, RoundingMode.HALF_UP);
        BigDecimal net = gross.subtract(discount);
        BigDecimal tax = net.multiply(taxPct).divide(HUNDRED, 4, RoundingMode.HALF_UP);
        BigDecimal lineTotal = net.add(tax).setScale(2, RoundingMode.HALF_UP);
        return new LineBreakdown(gross, discount, tax, lineTotal, discPct.setScale(2, RoundingMode.HALF_UP), taxPct.setScale(2, RoundingMode.HALF_UP));
    }

    static Totals totals(List<LineInput> items) {
        BigDecimal gross = BigDecimal.ZERO;
        BigDecimal discount = BigDecimal.ZERO;
        BigDecimal tax = BigDecimal.ZERO;
        BigDecimal total = BigDecimal.ZERO;
        for (LineInput item : items) {
            LineBreakdown b = line(item);
            gross = gross.add(b.gross());
            discount = discount.add(b.discount());
            tax = tax.add(b.tax());
            total = total.add(b.lineTotal());
        }
        return new Totals(
                gross.setScale(2, RoundingMode.HALF_UP),
                discount.setScale(2, RoundingMode.HALF_UP),
                tax.setScale(2, RoundingMode.HALF_UP),
                total.setScale(2, RoundingMode.HALF_UP)
        );
    }
}
