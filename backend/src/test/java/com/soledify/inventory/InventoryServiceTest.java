package com.soledify.inventory;

import static com.soledify.inventory.InventoryModels.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.soledify.audit.AuditEventPublisher;
import com.soledify.audit.SecurityAuditEvent;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.server.ResponseStatusException;

class InventoryServiceTest {
    private InventoryRepository repository;
    private List<SecurityAuditEvent> events;
    private InventoryService service;
    private InventoryController controller;

    @BeforeEach
    void setUp() {
        repository = mock(InventoryRepository.class);
        events = new ArrayList<>();
        AuditEventPublisher audit = events::add;
        service = new InventoryService(repository, audit);
        controller = new InventoryController(service);
    }

    @Test
    void receiptValidatesBinVariantUnitAndCommitsMovementWithAudit() {
        when(repository.lockWarehousesOrdered(List.of(1L)))
                .thenReturn(List.of(new InventoryRepository.WarehouseLockRow(1L, true)));
        when(repository.findLocation(10L))
                .thenReturn(Optional.of(new InventoryRepository.LocationInfo(10L, 1L, "BIN-01", "BIN")));
        when(repository.findVariant(5L))
                .thenReturn(Optional.of(new InventoryRepository.VariantInfo(5L, "DEMO-PV550", "each")));
        when(repository.lockPositionByKey(1L, 10L, 5L))
                .thenReturn(Optional.of(new InventoryRepository.PositionLockRow(
                        77L, 1L, 10L, 5L, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                        BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO)));
        when(repository.applyReceiptBalance(77L, new BigDecimal("12"), new BigDecimal("2"))).thenReturn(1);
        when(repository.insertMovement(77L, "RECEIPT", new BigDecimal("10"), "GRN-100", "usr-1")).thenReturn(501L);
        when(repository.insertMovement(77L, "GRN_DAMAGED", new BigDecimal("2"), "GRN-100", "usr-1")).thenReturn(502L);

        var view = positionView(77L, new BigDecimal("12"), BigDecimal.ZERO, new BigDecimal("2"), new BigDecimal("10"), true);
        when(repository.findPositionView(77L, false)).thenReturn(Optional.of(view));
        when(repository.findMovementView(501L)).thenReturn(Optional.of(movementView(501L, "RECEIPT", new BigDecimal("10"))));
        when(repository.findMovementView(502L)).thenReturn(Optional.of(movementView(502L, "GRN_DAMAGED", new BigDecimal("2"))));

        var result = service.receiveStock(new ReceiptCommand(
                1L, 10L, 5L, new BigDecimal("10"), new BigDecimal("2"), MovementType.RECEIPT,
                new BigDecimal("8950.00"), new BigDecimal("5"), "GRN-100", "usr-1"));

        assertEquals(new BigDecimal("10"), result.position().available());
        assertTrue(result.position().costRedacted());
        assertEquals(2, result.movements().size());
        assertEquals("STOCK_RECEIVED", events.getLast().action());
    }

    @Test
    void issueRejectsFractionalDiscreteUnitInvalidMovementTypeAndInsufficientAvailableStock() {
        when(repository.lockWarehousesOrdered(List.of(1L)))
                .thenReturn(List.of(new InventoryRepository.WarehouseLockRow(1L, true)));
        when(repository.findLocation(10L))
                .thenReturn(Optional.of(new InventoryRepository.LocationInfo(10L, 1L, "BIN-01", "BIN")));
        when(repository.findVariant(5L))
                .thenReturn(Optional.of(new InventoryRepository.VariantInfo(5L, "DEMO-PV550", "each")));

        // Only SALE / DISPATCH allowed for issueStock
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
                () -> service.issueStock(new IssueCommand(
                        1L, 10L, 5L, new BigDecimal("1"), MovementType.RECEIPT, "REF-1", "usr-1"))).getStatusCode());

        // Fractional 'each' rejected without silent rounding
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
                () -> service.issueStock(new IssueCommand(
                        1L, 10L, 5L, new BigDecimal("1.5"), MovementType.SALE, "SO-1", "usr-1"))).getStatusCode());

        // Insufficient available stock (e.g. reserved/unavailable holds block issue even if physical > qty) -> 409
        when(repository.lockPositionByKey(1L, 10L, 5L))
                .thenReturn(Optional.of(new InventoryRepository.PositionLockRow(
                        77L, 1L, 10L, 5L, new BigDecimal("10"), new BigDecimal("3"), new BigDecimal("5"),
                        BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO)));
        when(repository.applyIssueBalance(77L, new BigDecimal("3"))).thenReturn(0);

        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> service.issueStock(new IssueCommand(
                        1L, 10L, 5L, new BigDecimal("3"), MovementType.SALE, "SO-2", "usr-1"))).getStatusCode());
        verify(repository, never()).insertMovement(anyLong(), anyString(), any(), anyString(), anyString());
    }

    @Test
    void rejectsNonBinInactiveWarehouseInvalidReferencesAndZeroAdjustments() {
        when(repository.lockWarehousesOrdered(List.of(1L)))
                .thenReturn(List.of(new InventoryRepository.WarehouseLockRow(1L, false)));
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> service.receiveStock(new ReceiptCommand(
                        1L, 10L, 5L, BigDecimal.ONE, BigDecimal.ZERO, MovementType.RECEIPT,
                        BigDecimal.ZERO, BigDecimal.ZERO, "GRN-1", "usr-1"))).getStatusCode());

        when(repository.lockWarehousesOrdered(List.of(1L)))
                .thenReturn(List.of(new InventoryRepository.WarehouseLockRow(1L, true)));
        when(repository.findLocation(10L))
                .thenReturn(Optional.of(new InventoryRepository.LocationInfo(10L, 1L, "RACK-01", "RACK")));
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
                () -> service.receiveStock(new ReceiptCommand(
                        1L, 10L, 5L, BigDecimal.ONE, BigDecimal.ZERO, MovementType.RECEIPT,
                        BigDecimal.ZERO, BigDecimal.ZERO, "GRN-1", "usr-1"))).getStatusCode());

        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
                () -> service.adjustStock(new AdjustCommand(
                        1L, 10L, 5L, BigDecimal.ZERO, false, "ADJ-0", "usr-1"))).getStatusCode());
    }

    @Test
    void readEndpointsEnforceInventoryReadPermissionAndWarehouseScope() {
        var warehouseReaderOnly = authWith(List.of("warehouse.read"), List.of(1L));
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class,
                () -> controller.summary(warehouseReaderOnly, null)).getStatusCode());

        var scopedInvReader = authWith(List.of("inventory.read"), List.of(1L));
        assertEquals(HttpStatus.NOT_FOUND, assertThrows(ResponseStatusException.class,
                () -> controller.warehousePositions(scopedInvReader, 2L, null, "", false, 0, 20)).getStatusCode());
    }

    @Test
    void enforcesWarehouseBeforePositionLockOrderAcrossPositionOperations() {
        when(repository.findPositionKey(77L))
                .thenReturn(Optional.of(new InventoryRepository.PositionKeyRow(77L, 1L, 10L, 5L)));
        when(repository.lockWarehousesOrdered(List.of(1L)))
                .thenReturn(List.of(new InventoryRepository.WarehouseLockRow(1L, true)));
        when(repository.lockPositionById(77L))
                .thenReturn(Optional.of(new InventoryRepository.PositionLockRow(
                        77L, 1L, 10L, 5L, new BigDecimal("20"), BigDecimal.ZERO, new BigDecimal("5"),
                        BigDecimal.ZERO, new BigDecimal("5"), BigDecimal.ZERO, BigDecimal.ZERO)));
        when(repository.findVariant(5L))
                .thenReturn(Optional.of(new InventoryRepository.VariantInfo(5L, "DEMO-PV550", "each")));
        when(repository.applyReservationDelta(77L, new BigDecimal("3"))).thenReturn(1);
        when(repository.findPositionView(77L, false))
                .thenReturn(Optional.of(positionView(77L, new BigDecimal("20"), new BigDecimal("8"),
                        BigDecimal.ZERO, new BigDecimal("12"), false)));

        service.reserveStock(new ReserveCommand(77L, new BigDecimal("3"), "usr-lock"));

        var inOrder = inOrder(repository);
        inOrder.verify(repository).findPositionKey(77L);
        inOrder.verify(repository).lockWarehousesOrdered(List.of(1L));
        inOrder.verify(repository).lockPositionById(77L);
    }

    @Test
    void allowsInactiveWarehouseOnlyForCompensatingOperationsAndBlocksPositiveWrites() {
        when(repository.findPositionKey(77L))
                .thenReturn(Optional.of(new InventoryRepository.PositionKeyRow(77L, 1L, 10L, 5L)));
        when(repository.lockWarehousesOrdered(List.of(1L)))
                .thenReturn(List.of(new InventoryRepository.WarehouseLockRow(1L, false)));

        // Positive reserve, dispatch-consume, and transfer approve must block on inactive warehouse
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> service.reserveStock(new ReserveCommand(77L, new BigDecimal("2"), "usr-1"))).getStatusCode());
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> service.consumeReservedStock(new ConsumeReservedCommand(
                        77L, new BigDecimal("2"), MovementType.PROJECT_DISPATCH, "PD-1", "usr-1"))).getStatusCode());
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> service.reserveForTransfer(new TransferReserveCommand(77L, new BigDecimal("2"), "usr-1"))).getStatusCode());

        // Compensating reservation release/expiry and transfer cancellation release must succeed on inactive warehouse
        when(repository.lockPositionById(77L))
                .thenReturn(Optional.of(new InventoryRepository.PositionLockRow(
                        77L, 1L, 10L, 5L, new BigDecimal("10"), BigDecimal.ZERO, new BigDecimal("4"),
                        BigDecimal.ZERO, new BigDecimal("4"), BigDecimal.ZERO, BigDecimal.ZERO)));
        when(repository.findVariant(5L))
                .thenReturn(Optional.of(new InventoryRepository.VariantInfo(5L, "DEMO-PV550", "each")));
        when(repository.applyReservationDelta(77L, new BigDecimal("-4"))).thenReturn(1);
        when(repository.applyTransferReserveDelta(77L, new BigDecimal("-4"))).thenReturn(1);
        when(repository.findPositionView(77L, false))
                .thenReturn(Optional.of(positionView(77L, new BigDecimal("10"), BigDecimal.ZERO,
                        BigDecimal.ZERO, new BigDecimal("10"), false)));

        service.reserveStock(new ReserveCommand(77L, new BigDecimal("-4"), "system"));
        service.reserveForTransfer(new TransferReserveCommand(77L, new BigDecimal("-4"), "usr-mgr"));
        assertEquals("system", events.get(0).actorSubject());
        assertEquals("STOCK_RESERVATION_RELEASED", events.get(0).action());
        assertEquals("usr-mgr", events.get(1).actorSubject());

        // Compensating in-transit transfer receipt succeeds even if destination/source became inactive
        when(repository.lockWarehousesOrdered(List.of(1L, 2L)))
                .thenReturn(List.of(
                        new InventoryRepository.WarehouseLockRow(1L, false),
                        new InventoryRepository.WarehouseLockRow(2L, false)));
        when(repository.findLocation(20L))
                .thenReturn(Optional.of(new InventoryRepository.LocationInfo(20L, 2L, "BIN-02", "BIN")));
        when(repository.lockPositionByKey(2L, 20L, 5L))
                .thenReturn(Optional.of(new InventoryRepository.PositionLockRow(
                        88L, 2L, 20L, 5L, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                        new BigDecimal("4"), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO)));
        when(repository.applyTransferReceive(88L, new BigDecimal("4"), new BigDecimal("4"), BigDecimal.ZERO))
                .thenReturn(1);
        when(repository.insertMovement(88L, "TRANSFER_IN", new BigDecimal("4"), "TR-1/R-1", "usr-rcv")).thenReturn(901L);
        when(repository.findMovementView(901L)).thenReturn(Optional.of(movementView(901L, "TRANSFER_IN", new BigDecimal("4"))));
        when(repository.findPositionView(88L, false))
                .thenReturn(Optional.of(positionView(88L, new BigDecimal("4"), BigDecimal.ZERO,
                        BigDecimal.ZERO, new BigDecimal("4"), false)));

        var received = service.receiveTransfer(new TransferReceiveCommand(
                77L, 2L, 20L, new BigDecimal("4"), BigDecimal.ZERO, BigDecimal.ZERO, "TR-1/R-1", "usr-rcv"));
        assertEquals("usr-rcv", events.get(2).actorSubject());
        assertEquals(1, received.movements().size());
    }

    @Test
    void validateAvailableForTransferEnforcesWarehouseOwnershipUnitAndBounds() {
        when(repository.lockWarehousesOrdered(List.of(1L)))
                .thenReturn(List.of(new InventoryRepository.WarehouseLockRow(1L, true)));
        when(repository.lockPositionById(77L))
                .thenReturn(Optional.of(new InventoryRepository.PositionLockRow(
                        77L, 2L, 10L, 5L, new BigDecimal("10"), BigDecimal.ZERO, BigDecimal.ZERO,
                        BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO)));
        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
                () -> service.validateAvailableForTransfer(1L, 77L, BigDecimal.ONE)).getStatusCode());

        when(repository.lockPositionById(77L))
                .thenReturn(Optional.of(new InventoryRepository.PositionLockRow(
                        77L, 1L, 10L, 5L, new BigDecimal("10"), BigDecimal.ZERO, new BigDecimal("3"),
                        BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO)));
        when(repository.findVariant(5L))
                .thenReturn(Optional.of(new InventoryRepository.VariantInfo(5L, "DEMO-PV550", "each")));

        assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
                () -> service.validateAvailableForTransfer(1L, 77L, new BigDecimal("1.5"))).getStatusCode());
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> service.validateAvailableForTransfer(1L, 77L, new BigDecimal("8"))).getStatusCode());
        assertDoesNotThrow(() -> service.validateAvailableForTransfer(1L, 77L, new BigDecimal("7")));
    }

    private static InventoryPositionView positionView(
            long id, BigDecimal phys, BigDecimal res, BigDecimal unavail, BigDecimal avail, boolean costRedacted) {
        return new InventoryPositionView(
                id, 1L, "DEMO-PNQ", "Pune Solar Depot", 10L, "BIN-01", "Stock bin",
                5L, "DEMO-PV550", "550 W Module", "Solar modules", "each",
                phys, res, unavail, avail, BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("5"),
                avail.compareTo(new BigDecimal("5")) <= 0, null, null, costRedacted, Instant.now());
    }

    private static StockMovementView movementView(long id, String type, BigDecimal delta) {
        return new StockMovementView(
                id, 77L, 1L, "DEMO-PNQ", "Pune Solar Depot", 10L, "BIN-01",
                5L, "DEMO-PV550", "550 W Module", "each", type, delta, "GRN-100", "usr-1", Instant.now());
    }

    private static JwtAuthenticationToken authWith(List<String> perms, List<Long> warehouseIds) {
        Jwt jwt = Jwt.withTokenValue("tok")
                .header("alg", "HS256")
                .issuer("soledify-auth")
                .subject("usr-inv")
                .audience(List.of("soledify-warehouse"))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(600))
                .claim("warehouse_ids", warehouseIds)
                .build();
        var authorities = perms.stream()
                .<org.springframework.security.core.GrantedAuthority>map(SimpleGrantedAuthority::new)
                .toList();
        return new JwtAuthenticationToken(jwt, authorities);
    }
}
