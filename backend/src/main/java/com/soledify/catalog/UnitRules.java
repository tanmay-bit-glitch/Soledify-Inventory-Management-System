package com.soledify.catalog;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Controlled unit-of-measure registry matching V2/M3 product_variants.inventory_unit conventions
 * without requiring an extra database table.
 */
public final class UnitRules {
    public record UnitDefinition(
            String code,
            String name,
            boolean fractionalAllowed,
            int maxScale,
            String description) {}

    private static final List<UnitDefinition> SUPPORTED = List.of(
            new UnitDefinition("each", "Each", false, 0, "Discrete individual units (modules, inverters, connectors)"),
            new UnitDefinition("piece", "Piece", false, 0, "Discrete counted hardware piece"),
            new UnitDefinition("set", "Set / Pair", false, 0, "Matched kit or connector pair"),
            new UnitDefinition("box", "Box / Pack", false, 0, "Packaged multi-unit carton"),
            new UnitDefinition("m", "Metre", true, 3, "Continuous length (DC/AC cabling, conduit)"),
            new UnitDefinition("kg", "Kilogram", true, 3, "Continuous weight (mounting fasteners, consumables)"));

    private static final Map<String, UnitDefinition> BY_CODE = SUPPORTED.stream()
            .collect(java.util.stream.Collectors.toUnmodifiableMap(UnitDefinition::code, u -> u));

    private UnitRules() {}

    public static List<UnitDefinition> supportedUnits() {
        return SUPPORTED;
    }

    public static Optional<UnitDefinition> find(String rawUnit) {
        if (rawUnit == null || rawUnit.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(BY_CODE.get(rawUnit.strip().toLowerCase(Locale.ROOT)));
    }

    public static String normalizeAndValidate(String rawUnit) {
        return find(rawUnit)
                .map(UnitDefinition::code)
                .orElseThrow(() -> new IllegalArgumentException(
                        "Unsupported inventory unit. Allowed units: " + String.join(", ", BY_CODE.keySet()) + "."));
    }

    public static boolean isValidQuantity(String unitCode, BigDecimal quantity) {
        if (quantity == null || quantity.signum() <= 0) {
            return false;
        }
        var def = find(unitCode).orElse(null);
        if (def == null) {
            return false;
        }
        int scale = Math.max(0, quantity.stripTrailingZeros().scale());
        return def.fractionalAllowed() ? scale <= def.maxScale() : scale == 0;
    }
}
