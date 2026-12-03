# Phase 4 · Project bills of materials

From a project's detail page, open **Bill of materials** to add catalog SKUs, set required quantities and dates, mark critical items, and record warehouse preferences and remarks. Each SKU has one line per project. Materials measured in individual units require whole numbers. Edits and removals use the last-read line version, and the revision history retains the values before and after each change.

The shortage column is required quantity minus project reservations and dispatches. **View stock** shows available quantities at active warehouses the current user can access. It also shows the remaining gap after that visible stock, which can change before an allocation. Project reservations and dispatches will populate as those workflows are added.

## CSV and sourcing

The BOM page can download all items or just shortages. Import starts with the downloadable template and adds new SKUs in a single transaction. Use UTF-8, ISO dates, and true or false for critical status. Existing SKUs and invalid rows reject the whole import. Each file can contain up to 500 material rows.

```csv
sku,required,warehouse_code,required_by,critical,remarks
DEMO-CAB6,12.5,DEMO-PNQ,2027-01-20,true,"Development example"
```

Stock transfers open the existing transfer request form with the preferred destination, material search, and project reference filled in. Choose the source bin and quantity before saving. Candidates with a catalog compatibility profile can be displayed for review. Phase 4 includes a development example with matching variants. Substitutions require approval.

The shared procurement integration needs Member 2's purchasing API and request contract. The shortages CSV provides the handoff data until that contract is available.

## API and access

All paths below start with /api/projects/{projectId}/bom.

| Method and path | Purpose |
| --- | --- |
| GET / | Search and page through materials, with an optional shortages filter |
| POST / | Add a catalog SKU to the project |
| GET /{lineId} | Read one BOM item |
| PUT /{lineId} | Edit a BOM item using its version |
| DELETE /{lineId}?version={version} | Remove an item without reserved or dispatched stock |
| GET /options | Read BOM edit permissions and accessible warehouse choices |
| GET /materials | Search and page through the catalog |
| GET /{lineId}/stock | View scoped availability and compatibility candidates |
| GET /revisions | Page through before-and-after snapshots |
| POST /import | Import new items from a text/csv request |
| GET /export | Download the BOM or shortages report |

Reads follow project scope. Writes require both project.manage and bom.manage. Stock and warehouse options follow warehouse scope. Flyway V6 adds project_bom, project_bom_revisions, and bom_material_profiles.

```mermaid
erDiagram
    projects ||--o{ project_bom : contains
    projects ||--o{ project_bom_revisions : records
    product_variants ||--o{ project_bom : identifies
    warehouses o|--o{ project_bom : preferred
    product_variants ||--o| bom_material_profiles : describes
```

Phase 5 adds stock reservations.
