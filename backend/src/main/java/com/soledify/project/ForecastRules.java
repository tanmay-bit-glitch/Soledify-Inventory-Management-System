package com.soledify.project;

import java.math.BigDecimal;
import java.math.RoundingMode;

final class ForecastRules {
    static final int HISTORY_WEEKS = 8;
    private static final int HISTORY_DAYS = HISTORY_WEEKS * 7;

    enum Confidence { INSUFFICIENT_HISTORY, LIMITED, MODERATE }
    record Estimate(BigDecimal demand, BigDecimal low, BigDecimal high, Confidence confidence) {}
    record Restock(BigDecimal historyDemand, BigDecimal projectDemand, BigDecimal planningDemand, BigDecimal quantity) {}

    private ForecastRules() {}

    static Estimate estimate(BigDecimal observed, int weeks, BigDecimal lowWeek, BigDecimal highWeek, int horizonDays) {
        if (weeks < 2) return new Estimate(null,null,null,Confidence.INSUFFICIENT_HISTORY);
        var confidence = weeks >= 6 ? Confidence.MODERATE : Confidence.LIMITED;
        return new Estimate(scale(observed,horizonDays,HISTORY_DAYS),scale(lowWeek,horizonDays,7),
                scale(highWeek,horizonDays,7),confidence);
    }

    static Restock restock(BigDecimal observed, int weeks, BigDecimal projectDemand, BigDecimal available,
            BigDecimal reorderPoint, int leadDays, String unit) {
        BigDecimal historical = weeks < 2 ? null : scale(observed,leadDays,HISTORY_DAYS);
        BigDecimal planningDemand = zeroIfUnknown(historical).max(zeroIfUnknown(projectDemand));
        BigDecimal shortage = planningDemand.add(reorderPoint).subtract(available).max(BigDecimal.ZERO);
        var quantity = shortage.setScale("each".equalsIgnoreCase(unit) ? 0 : 3,RoundingMode.CEILING);
        return new Restock(historical,projectDemand,planningDemand,quantity);
    }

    private static BigDecimal scale(BigDecimal quantity, int days, int period) {
        return quantity.multiply(BigDecimal.valueOf(days)).divide(BigDecimal.valueOf(period),3,RoundingMode.HALF_UP);
    }

    private static BigDecimal zeroIfUnknown(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }
}
