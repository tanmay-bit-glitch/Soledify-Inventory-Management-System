# Member 3 · Cross-warehouse stock transfers

Open **Transfers** in the warehouse workspace. Create a draft with two active warehouses, a receiving bin, a reason, and one or more source stock positions. Managers can search/filter the transfer register, review material lines and history, and download a transfer document. The existing development manager token command grants the transfer permissions.

## Workflow

```mermaid
flowchart LR
  Draft --> Pending["Pending approval"]
  Pending --> Approved
  Pending --> Rejected
  Approved --> Dispatched --> Transit["In transit"] --> Received --> Completed
  Transit -->|Partial receipt| Transit
  Draft --> Cancelled
  Pending --> Cancelled
  Approved --> Cancelled
```

| Action | Stock effect |
| --- | --- |
| Create or submit | Validate route, bin and available stock. No stock moves. |
| Approve | Reserve at the source and increase planned outgoing stock. |
| Cancel approved | Release the reservation and reduce planned outgoing stock. |
| Dispatch | Record the shipment reference, deduct physical stock at the source, consume its reservation, and add expected inbound stock at the destination bin. |
| Receive | Add good stock to available physical stock. Record damaged stock as physical but unavailable. Record missing stock against the shipment without adding physical stock. All three outcomes reduce outstanding in-transit stock. |
| Complete | Close the transfer once all quantities are accounted for. |

Each receipt submits a UUID in the `Idempotency-Key` header. The same key and quantities return the current transfer without reapplying inventory changes. Reusing a key with different quantities returns a conflict. The browser reuses the key for a retry of the same unconfirmed submission. The API locks the transfer, then warehouses in ascending ID order, and applies stock and audit changes in the same transaction. Source updates also check available/reserved stock in SQL. Warehouses with approved or moving shipments cannot be deactivated until those shipments are resolved.

## API

- `GET /api/transfers` lists authorized transfers with `search`, `status`, `page`, and `size`. `POST /api/transfers` creates a draft.
- `GET /api/transfers/capabilities` indicates whether the user can create drafts.
- `GET /api/transfers/{id}` returns items, receipt history, audit events, and actions allowed for the current user and status.
- `POST /api/transfers/{id}/{operation}` accepts `submit`, `approve`, `reject`, `dispatch`, `in-transit`, `complete`, or `cancel`. Dispatch and rejection require a JSON `detail`.
- `POST /api/transfers/{id}/receive` requires an idempotency key and item outcomes.
- `GET /api/transfers/{id}/document` downloads a plain-text transfer document.

Both warehouse IDs must be within the user's scope. Read access uses the warehouse read or manage permission. Mutations additionally require the corresponding `transfer.create`, `transfer.approve`, `transfer.dispatch`, or `transfer.receive` permission.

## Persistence and integration

Flyway migration V4 adds `stock_transfers`, `stock_transfer_items`, `stock_transfer_events`, `stock_transfer_receipts`, and `stock_transfer_receipt_items`. Warehouse overview pending transfers count visible requests from pending approval through received.

`TransferInventory` defines stock operations. The local adapter uses the existing development stock projection and movement ledger. Member 1's shared inventory implementation needs the same transaction and locking guarantees before this workflow can use live stock. Member 1's audit integration can consume the transfer events once the shared contract is available.

On a disposable development database, run `python3 scripts/test_transfer_api.py` alongside the warehouse API suite. The Playwright suite includes a full transfer through the browser.
