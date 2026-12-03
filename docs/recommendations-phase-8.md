# Phase 8 · Specification-based recommendations

Open **Recommendations** on a BOM or Material readiness line. **Compare** shows the requested and alternative specifications, differences, catalog unit prices, and available quantities by warehouse. Stock visibility follows the current user's warehouse scope.

## Matching and ranking

Flyway V10 adds product_technical_profiles and product_recommendation_reviews. Each supported catalog SKU uses a product family, manufacturer, structured specifications, and optional reference price and currency. The development profile includes fictional examples. Member 1's product catalog is the integration point for verified production profiles.

| Family | Required matches |
| --- | --- |
| PV module | Rated power, operating and open-circuit voltage, operating and short-circuit current, dimensions, connector, inverter compatibility profile |
| Inverter | Rated power, maximum input voltage, MPPT voltage range, input current, AC voltage and phase count, dimensions, connector, inverter compatibility profile |
| DC cable | Voltage and current ratings, cross-section, outer diameter, conductor and termination |

Every candidate must share the requested category, family and inventory unit, and cover all the requested certifications. Required numerical fields use normalized units and exact equality. Required text fields ignore case and surrounding space. Missing required values exclude the profile. Manufacturer, efficiency, warranty and additional certifications are shown for comparison.

Matches rank by stock in the preferred warehouse, then total available stock within scope, then lowest comparable price difference, then SKU. Price comparisons require prices in the same currency. Stock figures reflect available physical stock after reservations and unavailable stock.

## Engineering review

Project managers with recommendation access can request a review. A reviewer needs recommendations.approve and project access. Decisions save the reviewed specifications, reviewer, time and note. Approval rechecks the source and candidate profiles against the recorded comparison. Changed profiles require a fresh review. Apply any approved material change separately through the authorized BOM workflow.

All paths below start with /api/projects/{projectId}/bom/{lineId}/recommendations.

| Method and path | Purpose |
| --- | --- |
| GET / | Read catalog matches, comparison fields, price differences and scoped availability |
| GET /reviews | Read paginated engineering review history |
| POST /reviews | Request a review for a matching candidate SKU |
| POST /reviews/{reviewId}/decision | Record an approval or rejection and its review note |

Recommendation reads require recommendations.read or recommendations.approve alongside project access. Creating a review also requires project.manage.

Phase 9 adds forecasting and insights.
