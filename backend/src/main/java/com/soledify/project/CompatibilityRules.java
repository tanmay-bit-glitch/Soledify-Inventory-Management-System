package com.soledify.project;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

final class CompatibilityRules {
    enum Family { PV_MODULE, INVERTER, DC_CABLE }

    record Field(String key, String label, String unit) {
        boolean numeric() { return unit != null; }
    }

    private static final List<Field> MODULE = List.of(
            new Field("ratedPowerW","Rated power","W"), new Field("operatingVoltageV","Operating voltage (Vmp)","V"),
            new Field("openCircuitVoltageV","Open-circuit voltage","V"), new Field("operatingCurrentA","Operating current (Imp)","A"),
            new Field("shortCircuitCurrentA","Short-circuit current","A"), new Field("lengthMm","Length","mm"),
            new Field("widthMm","Width","mm"), new Field("depthMm","Depth","mm"), new Field("connector","Connector",null),
            new Field("inverterCompatibility","Inverter compatibility profile",null));
    private static final List<Field> INVERTER = List.of(
            new Field("ratedPowerW","Rated power","W"), new Field("maxInputVoltageV","Maximum DC input voltage","V"),
            new Field("mpptMinVoltageV","Minimum MPPT voltage","V"), new Field("mpptMaxVoltageV","Maximum MPPT voltage","V"),
            new Field("inputCurrentA","Rated input current","A"), new Field("acVoltageV","Rated AC voltage","V"),
            new Field("acPhases","AC phase count",""), new Field("lengthMm","Length","mm"), new Field("widthMm","Width","mm"),
            new Field("depthMm","Depth","mm"), new Field("connector","Connector",null),
            new Field("inverterCompatibility","Inverter compatibility profile",null));
    private static final List<Field> CABLE = List.of(
            new Field("voltageRatingV","Voltage rating","V"), new Field("currentRatingA","Current rating","A"),
            new Field("crossSectionMm2","Cable cross-section","mm²"), new Field("outerDiameterMm","Outer diameter","mm"),
            new Field("conductor","Conductor material",null),new Field("connector","Termination or connector",null));
    static final List<Field> PREFERENCES = List.of(
            new Field("efficiencyPercent","Efficiency","%"),new Field("warrantyYears","Warranty","years"));

    private CompatibilityRules() {}

    static List<Field> required(Family family) {
        return switch (family) {
            case PV_MODULE -> MODULE;
            case INVERTER -> INVERTER;
            case DC_CABLE -> CABLE;
        };
    }

    static boolean complete(Family family, JsonNode specs) {
        return required(family).stream().allMatch(field -> known(specs.path(field.key()),field))
                && !certifications(specs).isEmpty();
    }

    static boolean compatible(Family family, JsonNode requested, JsonNode candidate) {
        return complete(family,requested) && complete(family,candidate)
                && required(family).stream().allMatch(field -> equal(requested.path(field.key()),candidate.path(field.key()),field))
                && certifications(candidate).containsAll(certifications(requested));
    }

    static boolean equal(JsonNode left, JsonNode right, Field field) {
        if (!known(left,field) || !known(right,field)) return false;
        return field.numeric() ? left.decimalValue().compareTo(right.decimalValue()) == 0
                : left.asText().strip().equalsIgnoreCase(right.asText().strip());
    }

    static boolean known(JsonNode value, Field field) {
        return field.numeric() ? value.isNumber() && value.decimalValue().signum() > 0
                : value.isTextual() && !value.asText().isBlank();
    }

    static Set<String> certifications(JsonNode specs) {
        var values = specs.path("certifications");
        var result = new LinkedHashSet<String>();
        if (values.isArray()) {
            for (var value : values) {
                if (!value.isTextual() || value.asText().isBlank()) return Set.of();
                result.add(value.asText().strip().toUpperCase(Locale.ROOT));
            }
        }
        return result;
    }
}
