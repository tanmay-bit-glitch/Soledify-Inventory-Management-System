package com.soledify.warehouse;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.mockito.stubbing.Answer;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.core.simple.JdbcClient.MappedQuerySpec;
import org.springframework.jdbc.core.simple.JdbcClient.StatementSpec;
import org.springframework.web.server.ResponseStatusException;

class TransferMakerCheckerTest {
    private static final Instant NOW = Instant.parse("2026-12-08T07:00:00Z");

    @Test
    void creatorCannotSelfApproveOrSelfRejectEvenWithGlobalScopeAndApprovePermission() {
        JdbcClient db = mockDb("usr-maker", TransferModels.Status.PENDING_APPROVAL);
        TransferInventory inventory = mock(TransferInventory.class);
        TransferService service = new TransferService(db, inventory);

        WarehouseScope creatorGlobal = new WarehouseScope(true, true, true, false, List.of(), "usr-maker");
        Set<String> allPerms = Set.of("SUPER_ADMIN", "warehouse.all", "warehouse.manage", "transfer.create", "transfer.approve");

        ResponseStatusException approveEx = assertThrows(ResponseStatusException.class,
                () -> service.transition(creatorGlobal, 42L, TransferModels.Action.APPROVE, null, allPerms));
        assertEquals(HttpStatus.FORBIDDEN, approveEx.getStatusCode());

        ResponseStatusException rejectEx = assertThrows(ResponseStatusException.class,
                () -> service.transition(creatorGlobal, 42L, TransferModels.Action.REJECT,
                        new TransferModels.ActionInput("Self reject"), allPerms));
        assertEquals(HttpStatus.FORBIDDEN, rejectEx.getStatusCode());

        verifyNoInteractions(inventory);

        var creatorDetail = service.get(creatorGlobal, 42L, allPerms);
        assertFalse(creatorDetail.actions().contains(TransferModels.Action.APPROVE));
        assertFalse(creatorDetail.actions().contains(TransferModels.Action.REJECT));
        assertTrue(creatorDetail.actions().contains(TransferModels.Action.CANCEL));

        WarehouseScope checker = new WarehouseScope(false, false, false, false, List.of(1L, 2L), "usr-checker");
        var checkerDetail = service.get(checker, 42L, Set.of("transfer.approve", "warehouse.read"));
        assertTrue(checkerDetail.actions().contains(TransferModels.Action.APPROVE));
        assertTrue(checkerDetail.actions().contains(TransferModels.Action.REJECT));
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static JdbcClient mockDb(String creator, TransferModels.Status status) {
        JdbcClient db = mock(JdbcClient.class);
        var transfer = new TransferModels.Transfer(
                42L, 1L, "Pune Depot", 2L, "Nagpur Depot", 9L, "BIN-01",
                status, "Replenish", null, creator, NOW, NOW);

        when(db.sql(anyString())).thenAnswer((Answer<StatementSpec>) invocation -> {
            String sql = invocation.getArgument(0, String.class);
            StatementSpec spec = mock(StatementSpec.class);
            when(spec.param(anyString(), any())).thenReturn(spec);
            when(spec.query(Long.class)).thenAnswer(q -> {
                MappedQuerySpec<Long> mapped = mock(MappedQuerySpec.class);
                when(mapped.optional()).thenReturn(sql.contains("FOR UPDATE") ? Optional.of(42L) : Optional.empty());
                return mapped;
            });
            when(spec.query(any(RowMapper.class))).thenAnswer(q -> {
                MappedQuerySpec mapped = mock(MappedQuerySpec.class);
                if (sql.contains("FROM stock_transfers t")) {
                    when(mapped.optional()).thenReturn(Optional.of(transfer));
                } else {
                    when(mapped.list()).thenReturn(List.of());
                }
                return mapped;
            });
            return spec;
        });
        assertNotNull(Timestamp.from(NOW));
        return db;
    }
}
