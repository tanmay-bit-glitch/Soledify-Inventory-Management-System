package com.soledify.project;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import static com.soledify.project.CompatibilityRules.Family.DC_CABLE;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CompatibilityRulesTest {
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void requiresExactHardFieldsAndTheRequestedCertifications() {
        var source = cable();
        var matching = cable().put("voltageRatingV",1500.0).put("connector","unterminated");
        matching.withArray("certifications").add("Extra certification");
        assertTrue(CompatibilityRules.compatible(DC_CABLE,source,matching));

        var wrongConnector = matching.deepCopy().put("connector","Different termination");
        assertFalse(CompatibilityRules.compatible(DC_CABLE,source,wrongConnector));
        var missingCertification = matching.deepCopy();
        missingCertification.putArray("certifications").add("Different certification");
        assertFalse(CompatibilityRules.compatible(DC_CABLE,source,missingCertification));
    }

    @Test
    void rejectsMissingOrInvalidElectricalData() {
        var source = cable();
        var missing = cable();
        missing.remove("currentRatingA");
        assertFalse(CompatibilityRules.complete(DC_CABLE,missing));
        assertFalse(CompatibilityRules.compatible(DC_CABLE,source,missing));
        assertFalse(CompatibilityRules.compatible(DC_CABLE,source,cable().put("currentRatingA","70")));
    }

    private ObjectNode cable() {
        var profile = json.createObjectNode().put("voltageRatingV",1500).put("currentRatingA",70)
                .put("crossSectionMm2",6).put("outerDiameterMm",6.2).put("conductor","Copper").put("connector","Unterminated");
        profile.putArray("certifications").add("IEC 62930");
        return profile;
    }
}
