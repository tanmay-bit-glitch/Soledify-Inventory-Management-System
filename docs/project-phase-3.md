# Phase 3 · Solar project management

The Projects directory supports search, status filtering and pagination. Its overview counts active projects across all open statuses and shows the next ten deadlines within 30 days. Each project stores its site, manager, customer reference and display name, rated installation capacity with its kW or MW unit, start date, deadline and workflow status.

## API and access

| Route | Purpose |
| --- | --- |
| GET /api/workspace | Accessible modules for the current token |
| GET /api/projects/overview | Scoped counts, upcoming deadlines and management permissions |
| GET /api/projects | Search and paginate projects by status |
| POST /api/projects | Create a project |
| GET /api/projects/{id} | Read a project |
| PUT /api/projects/{id} | Update using the last-read version |
| GET /api/projects/{id}/activity | Page through changes, actors and timestamps |
| GET /api/projects/customers | Available customer references and display names |

A JWT needs project.read or project.manage for read access. Writes require project.manage. Project creation also requires project.all. Individual records are visible through project.all, an explicit numeric ID in project_ids, or a matching manager subject. Reassignment requires global or explicit project scope. A stale edit returns 409. The project update and its audit entry commit in one transaction.

The development token helper supports --projects-only, --project-id and --read-only. Example customer and project records load in the dev profile. ProjectCustomers is the integration point for Member 2's customer directory. Existing records retain their customer name snapshot. Manager user IDs come from Member 1's identity service and can be entered manually.

## Data and next phase

Flyway V5 creates projects and project_activity. Project codes are unique, installation capacity must be positive and the deadline must be on or after the start date.

```mermaid
erDiagram
    projects ||--o{ project_activity : records
```

The next phase adds bills of materials. BOM, allocation, dispatch and readiness reporting depend on their corresponding material workflows. The project API prevents manually assigning Material Ready before those checks exist.
