package com.soledify.project;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;

final class ReadinessMath {
    static final BigDecimal HUNDRED = new BigDecimal("100.00");
    static final BigDecimal ZERO = new BigDecimal("0.00");
    private static final BigDecimal MAX_INCOMPLETE = new BigDecimal("99.99");

    enum Status { READY, PARTIALLY_READY, NOT_READY, AT_RISK }
    record Line(BigDecimal outstanding, BigDecimal reserved, BigDecimal weight, BigDecimal shortage) {}
    record Result(Status status, BigDecimal percent) {}

    private ReadinessMath() {}

    static BigDecimal coverage(Line line) {
        if (line.outstanding().signum() <= 0) return BigDecimal.ONE;
        return line.reserved().divide(line.outstanding(),MathContext.DECIMAL128).min(BigDecimal.ONE);
    }

    static BigDecimal displayedPercent(BigDecimal coverage, boolean complete) {
        BigDecimal percent = coverage.movePointRight(2).setScale(2,RoundingMode.HALF_UP);
        return complete ? percent : percent.min(MAX_INCOMPLETE);
    }

    static Result summarize(List<Line> lines, boolean atRisk) {
        if (lines.isEmpty()) return new Result(Status.NOT_READY,ZERO);
        boolean complete = lines.stream().noneMatch(line -> line.shortage().signum() > 0);
        if (complete) return new Result(Status.READY,HUNDRED);
        BigDecimal weight = BigDecimal.ZERO;
        BigDecimal weightedCoverage = BigDecimal.ZERO;
        for (var line : lines) {
            weight = weight.add(line.weight());
            weightedCoverage = weightedCoverage.add(coverage(line).multiply(line.weight()));
        }
        BigDecimal ratio = weightedCoverage.divide(weight,MathContext.DECIMAL128);
        Status status = atRisk ? Status.AT_RISK : ratio.signum() == 0 ? Status.NOT_READY : Status.PARTIALLY_READY;
        return new Result(status,displayedPercent(ratio,false));
    }

    static boolean atRisk(BigDecimal shortage, boolean critical, LocalDate requiredBy, LocalDate deadline,
            LocalDate today, long warningDays) {
        LocalDate horizon = today.plusDays(warningDays);
        return shortage.signum() > 0 && (!requiredBy.isAfter(today) || !deadline.isAfter(horizon)
                || (critical && !requiredBy.isAfter(horizon)));
    }
}
