package com.soledify.warehouse;

import static com.soledify.warehouse.TransferModels.*;

import com.soledify.warehouse.WarehouseModels.Page;
import com.soledify.warehouse.WarehouseModels.PageRequest;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class TransferService {
    private static final String FROM = """
             FROM stock_transfers t JOIN warehouses source ON t.source_id = source.id
             JOIN warehouses destination ON t.destination_id = destination.id
             JOIN warehouse_locations bin ON t.destination_bin_id = bin.id
            """;
    private static final String FIELDS = "SELECT t.*, source.name AS source_name, destination.name AS destination_name, bin.code AS bin ";
    private static final RowMapper<Transfer> TRANSFER = (r, n) -> new Transfer(r.getLong("id"), r.getLong("source_id"),
            r.getString("source_name"), r.getLong("destination_id"), r.getString("destination_name"), r.getLong("destination_bin_id"),
            r.getString("bin"), Status.valueOf(r.getString("status")), r.getString("reason"), r.getString("dispatch_reference"),
            r.getString("created_by"), r.getTimestamp("created_at").toInstant(), r.getTimestamp("updated_at").toInstant());

    private final JdbcClient db;
    private final TransferInventory inventory;

    TransferService(JdbcClient db, TransferInventory inventory) {
        this.db = db;
        this.inventory = inventory;
    }

    @Transactional(readOnly = true)
    Page<Transfer> list(WarehouseScope scope, String search, Status status, PageRequest page) {
        String filter = FROM + " WHERE " + scope.condition("t.source_id") + " AND " + scope.condition("t.destination_id") + """
                 AND (:status IS NULL OR t.status = :status)
                 AND LOCATE(:search, CONCAT_WS(' ', CONCAT('TR-', t.id), source.name, source.code,
                     destination.name, destination.code, t.dispatch_reference, t.reason)) > 0
                """;
        var params = new HashMap<>(scope.parameters());
        params.put("search", search.strip());
        params.put("status", status == null ? null : status.name());
        long total = db.sql("SELECT COUNT(*)" + filter).params(params).query(Long.class).single();
        var transfers = db.sql(FIELDS + filter + " ORDER BY t.id DESC LIMIT :size OFFSET :offset").params(params)
                .param("size", page.size()).param("offset", page.offset()).query(TRANSFER).list();
        return new Page<>(transfers, total, page.page(), page.size());
    }

    @Transactional(readOnly = true)
    Detail get(WarehouseScope scope, long id, Set<String> permissions) {
        var transfer = find(id);
        requireAccess(scope, transfer);
        return detail(scope, transfer, permissions);
    }

    @Transactional
    Detail create(WarehouseScope scope, DraftInput input, Set<String> permissions) {
        requirePermission(permissions, "transfer.create");
        if (input.sourceId() == input.destinationId()) {
            throw badRequest("Choose different source and destination warehouses.");
        }
        scope.requireAccess(input.sourceId());
        scope.requireAccess(input.destinationId());
        lockActiveWarehouses(input.sourceId(), input.destinationId());
        boolean validBin = db.sql("""
                SELECT EXISTS (SELECT 1 FROM warehouse_locations WHERE warehouse_id = :warehouse
                    AND id = :bin AND kind = 'BIN')
                """).param("warehouse", input.destinationId()).param("bin", input.destinationBinId()).query(Boolean.class).single();
        if (!validBin) {
            throw badRequest("Choose a bin in the destination warehouse.");
        }
        var distinct = new HashSet<Long>();
        for (var line : input.items()) {
            if (!distinct.add(line.positionId())) {
                throw badRequest("Include each source stock position once.");
            }
        }
        for (var line : input.items().stream().sorted(Comparator.comparingLong(DraftLine::positionId)).toList()) {
            inventory.checkAvailable(input.sourceId(), line.positionId(), line.quantity());
        }
        var key = new GeneratedKeyHolder();
        db.sql("""
                INSERT INTO stock_transfers (source_id, destination_id, destination_bin_id, reason, created_by)
                VALUES (:source, :destination, :bin, :reason, :actor)
                """).param("source", input.sourceId()).param("destination", input.destinationId()).param("bin", input.destinationBinId())
                .param("reason", input.reason().strip()).param("actor", scope.actor()).update(key, "id");
        long id = key.getKey().longValue();
        for (var line : input.items()) {
            db.sql("""
                    INSERT INTO stock_transfer_items (transfer_id, source_position_id, quantity) VALUES (:id, :position, :quantity)
                    """).param("id", id).param("position", line.positionId()).param("quantity", line.quantity()).update();
        }
        event(id, "CREATE", scope.actor(), input.reason().strip());
        return detail(scope, find(id), permissions);
    }

    @Transactional
    Detail transition(WarehouseScope scope, long id, Action action, ActionInput input, Set<String> permissions) {
        requirePermission(permissions, action.permission());
        var transfer = lockTransfer(scope, id);
        if (!action.allowedFrom(transfer.status())) {
            throw conflict("This action is unavailable for the current transfer status.");
        }
        if (isCreatorRestricted(action, transfer, scope.actor())) {
            throw forbidden("The transfer creator cannot approve or reject their own transfer.");
        }
        String note = input == null ? null : input.detail().strip();
        if ((action == Action.DISPATCH || action == Action.REJECT) && note == null) {
            throw badRequest(action == Action.DISPATCH ? "A dispatch reference is required." : "A rejection reason is required.");
        }
        if (action == Action.DISPATCH && note.length() > 120) {
            throw badRequest("The dispatch reference must be at most 120 characters.");
        }
        switch (action) {
            case SUBMIT, APPROVE, DISPATCH -> lockActiveWarehouses(transfer.sourceId(), transfer.destinationId());
            case CANCEL -> {
                if (transfer.status() == Status.APPROVED) {
                    lockWarehouses(transfer.sourceId(), transfer.destinationId());
                }
            }
            default -> { }
        }
        switch (action) {
            case SUBMIT -> items(id).forEach(item -> inventory.checkAvailable(transfer.sourceId(), item.sourcePositionId(), item.quantity()));
            case APPROVE -> items(id).forEach(item -> inventory.reserve(item.sourcePositionId(), item.quantity(), scope.actor()));
            case DISPATCH -> items(id).forEach(item -> inventory.dispatch(item.sourcePositionId(), transfer.destinationId(),
                    transfer.destinationBinId(), item.quantity(), "TR-" + id, scope.actor()));
            case CANCEL -> {
                if (transfer.status() == Status.APPROVED) {
                    items(id).forEach(item -> inventory.release(item.sourcePositionId(), item.quantity(), scope.actor()));
                }
            }
            default -> { }
        }
        db.sql("""
                UPDATE stock_transfers SET status = :status,
                    dispatch_reference = COALESCE(:reference, dispatch_reference) WHERE id = :id
                """).param("id", id).param("status", action.nextStatus().name())
                .param("reference", action == Action.DISPATCH ? note : null).update();
        event(id, action.name(), scope.actor(), note);
        return detail(scope, find(id), permissions);
    }

    @Transactional
    Detail receive(WarehouseScope scope, long id, UUID requestKey, ReceiveInput input, Set<String> permissions) {
        requirePermission(permissions, Action.RECEIVE.permission());
        var transfer = lockTransfer(scope, id);
        String fingerprint = fingerprint(input.items());
        String previous = db.sql("SELECT fingerprint FROM stock_transfer_receipts WHERE transfer_id = :id AND request_key = :key")
                .param("id", id).param("key", requestKey.toString()).query(String.class).optional().orElse(null);
        if (previous != null) {
            if (!previous.equals(fingerprint)) {
                throw conflict("This receipt key was already used with different quantities.");
            }
            return detail(scope, transfer, permissions);
        }
        if (!Action.RECEIVE.allowedFrom(transfer.status())) {
            throw conflict("Only an in-transit transfer can be received.");
        }
        lockWarehouses(transfer.sourceId(), transfer.destinationId());
        var transferItems = items(id);
        var byId = transferItems.stream().collect(Collectors.toMap(Item::id, Function.identity()));
        var lines = new HashMap<Long, ReceiptLine>();
        for (var line : input.items()) {
            var item = byId.get(line.itemId());
            if (item == null || lines.putIfAbsent(line.itemId(), line) != null || line.total().signum() <= 0) {
                throw badRequest("Use a transfer item once with a positive received, damaged or missing quantity.");
            }
            if (line.total().compareTo(item.getOutstanding()) > 0) {
                throw conflict("An item exceeds the outstanding in-transit quantity.");
            }
            if ("each".equalsIgnoreCase(item.unit()) && List.of(line.received(), line.damaged(), line.missing()).stream()
                    .anyMatch(amount -> amount.stripTrailingZeros().scale() > 0)) {
                throw badRequest("Materials measured in each must use whole units.");
            }
        }

        var key = new GeneratedKeyHolder();
        db.sql("""
                INSERT INTO stock_transfer_receipts (transfer_id, request_key, fingerprint, actor)
                VALUES (:id, :key, :fingerprint, :actor)
                """).param("id", id).param("key", requestKey.toString()).param("fingerprint", fingerprint)
                .param("actor", scope.actor()).update(key, "id");
        long receiptId = key.getKey().longValue();
        boolean fullyAccounted = true;
        for (var item : transferItems) {
            var line = lines.get(item.id());
            if (line == null) {
                fullyAccounted &= item.getOutstanding().signum() == 0;
                continue;
            }
            inventory.receive(item.sourcePositionId(), transfer.destinationId(), transfer.destinationBinId(), line,
                    "TR-" + id + "/R-" + receiptId, scope.actor());
            db.sql("""
                    UPDATE stock_transfer_items SET received = received + :received, damaged = damaged + :damaged,
                        missing = missing + :missing WHERE id = :item
                    """).param("received", line.received()).param("damaged", line.damaged())
                    .param("missing", line.missing()).param("item", item.id()).update();
            db.sql("""
                    INSERT INTO stock_transfer_receipt_items (receipt_id, item_id, received, damaged, missing)
                    VALUES (:receipt, :item, :received, :damaged, :missing)
                    """).param("receipt", receiptId).param("item", item.id()).param("received", line.received())
                    .param("damaged", line.damaged()).param("missing", line.missing()).update();
            fullyAccounted &= item.getOutstanding().compareTo(line.total()) == 0;
        }
        db.sql("UPDATE stock_transfers SET status = :status, updated_at = CURRENT_TIMESTAMP(6) WHERE id = :id")
                .param("status", fullyAccounted ? Status.RECEIVED.name() : Status.IN_TRANSIT.name()).param("id", id).update();
        event(id, Action.RECEIVE.name(), scope.actor(), "Receipt R-" + receiptId);
        return detail(scope, find(id), permissions);
    }

    private Transfer lockTransfer(WarehouseScope scope, long id) {
        db.sql("SELECT id FROM stock_transfers WHERE id = :id FOR UPDATE").param("id", id).query(Long.class).optional()
                .orElseThrow(TransferService::notFound);
        var transfer = find(id);
        requireAccess(scope, transfer);
        return transfer;
    }

    private Transfer find(long id) {
        return db.sql(FIELDS + FROM + " WHERE t.id = :id").param("id", id).query(TRANSFER).optional()
                .orElseThrow(TransferService::notFound);
    }

    private Detail detail(WarehouseScope scope, Transfer transfer, Set<String> permissions) {
        long id = transfer.id();
        var history = db.sql("SELECT * FROM stock_transfer_events WHERE transfer_id = :id ORDER BY id DESC").param("id", id)
                .query((r, n) -> new Event(r.getString("action"), r.getString("actor"), r.getString("detail"),
                        r.getTimestamp("occurred_at").toInstant())).list();
        record ReceiptHeader(long id, String actor, java.time.Instant occurredAt) {}
        var receiptHeaders = db.sql("SELECT * FROM stock_transfer_receipts WHERE transfer_id = :id ORDER BY id DESC")
                .param("id", id).query((r, n) -> new ReceiptHeader(r.getLong("id"), r.getString("actor"),
                        r.getTimestamp("occurred_at").toInstant())).list();
        record ReceiptEntry(long receipt, ReceiptLine line) {}
        var receiptItems = db.sql("""
                SELECT ri.* FROM stock_transfer_receipt_items ri
                JOIN stock_transfer_receipts receipts ON ri.receipt_id = receipts.id
                WHERE receipts.transfer_id = :id ORDER BY ri.item_id
                """).param("id", id).query((r, n) -> new ReceiptEntry(r.getLong("receipt_id"), new ReceiptLine(
                        r.getLong("item_id"), r.getBigDecimal("received"), r.getBigDecimal("damaged"), r.getBigDecimal("missing"))))
                .list().stream().collect(Collectors.groupingBy(ReceiptEntry::receipt,
                        Collectors.mapping(ReceiptEntry::line, Collectors.toList())));
        var receipts = receiptHeaders.stream().map(r -> new Receipt(r.id(), r.actor(), r.occurredAt(), receiptItems.get(r.id()))).toList();
        var actions = Arrays.stream(Action.values())
                .filter(action -> permissions.contains(action.permission()))
                .filter(action -> action.allowedFrom(transfer.status()))
                .filter(action -> !isCreatorRestricted(action, transfer, scope.actor()))
                .toList();
        return new Detail(transfer, items(id), history, receipts, actions);
    }

    private static boolean isCreatorRestricted(Action action, Transfer transfer, String actor) {
        if (action != Action.APPROVE && action != Action.REJECT) {
            return false;
        }
        return actor != null && transfer.createdBy() != null
                && actor.strip().equals(transfer.createdBy().strip());
    }

    private List<Item> items(long id) {
        return db.sql("""
                SELECT item.*, variant.sku, product.name AS material, variant.inventory_unit, bin.code AS bin
                FROM stock_transfer_items item JOIN warehouse_inventory_positions source ON item.source_position_id = source.id
                JOIN product_variants variant ON source.variant_id = variant.id JOIN products product ON variant.product_id = product.id
                JOIN warehouse_locations bin ON source.location_id = bin.id
                WHERE item.transfer_id = :id ORDER BY item.source_position_id
                """).param("id", id).query((r, n) -> new Item(r.getLong("id"), r.getLong("source_position_id"), r.getString("sku"),
                        r.getString("material"), r.getString("bin"), r.getString("inventory_unit"), r.getBigDecimal("quantity"),
                        r.getBigDecimal("received"), r.getBigDecimal("damaged"), r.getBigDecimal("missing"))).list();
    }

    private void event(long id, String action, String actor, String detail) {
        db.sql("INSERT INTO stock_transfer_events (transfer_id, action, actor, detail) VALUES (:id, :action, :actor, :detail)")
                .param("id", id).param("action", action).param("actor", actor).param("detail", detail).update();
    }

    private void lockActiveWarehouses(long source, long destination) {
        if (lockWarehouses(source, destination).stream().anyMatch(active -> !active)) {
            throw conflict("Both warehouses must be active.");
        }
    }

    private List<Boolean> lockWarehouses(long source, long destination) {
        var rows = db.sql("SELECT active FROM warehouses WHERE id IN (:ids) ORDER BY id FOR UPDATE")
                .param("ids", List.of(source, destination)).query(Boolean.class).list();
        if (rows.size() != 2) {
            throw notFound();
        }
        return rows;
    }

    private static void requireAccess(WarehouseScope scope, Transfer transfer) {
        if (!scope.canAccess(transfer.sourceId()) || !scope.canAccess(transfer.destinationId())) {
            throw notFound();
        }
    }

    private static void requirePermission(Set<String> permissions, String name) {
        if (!permissions.contains(name)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You do not have permission for this transfer action.");
        }
    }

    private static String fingerprint(List<ReceiptLine> items) {
        String content = items.stream().sorted(Comparator.comparingLong(ReceiptLine::itemId))
                .map(line -> String.format(Locale.ROOT, "%d:%s:%s:%s", line.itemId(), decimal(line.received()),
                        decimal(line.damaged()), decimal(line.missing()))).collect(Collectors.joining(";"));
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }

    private static String decimal(BigDecimal amount) {
        return amount.stripTrailingZeros().toPlainString();
    }

    private static ResponseStatusException forbidden(String message) {
        return new ResponseStatusException(HttpStatus.FORBIDDEN, message);
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Transfer or warehouse not found.");
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
