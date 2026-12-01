package com.soledify.warehouse;

import static com.soledify.warehouse.TransferModels.*;

import com.soledify.warehouse.WarehouseModels.Page;
import com.soledify.warehouse.WarehouseModels.PageRequest;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/transfers")
@Tag(name = "Stock transfers")
@SecurityRequirement(name = "warehouseBearer")
class TransferController {
    private final TransferService transfers;

    TransferController(TransferService transfers) {
        this.transfers = transfers;
    }

    record Capabilities(boolean canCreate) {}

    @GetMapping("/capabilities")
    Capabilities capabilities(JwtAuthenticationToken auth) {
        return new Capabilities(permissions(auth).contains("transfer.create"));
    }

    @GetMapping
    Page<Transfer> list(JwtAuthenticationToken auth, @RequestParam(defaultValue = "") @Size(max = 120) String search,
            @RequestParam(required = false) Status status, @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return transfers.list(WarehouseScope.from(auth), search, status, new PageRequest(page, size));
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Detail> create(JwtAuthenticationToken auth, @Valid @RequestBody DraftInput input) {
        var detail = transfers.create(WarehouseScope.from(auth), input, permissions(auth));
        return ResponseEntity.created(URI.create("/api/transfers/" + detail.transfer().id())).body(detail);
    }

    @GetMapping("/{id}")
    Detail detail(JwtAuthenticationToken auth, @PathVariable @Positive long id) {
        return transfers.get(WarehouseScope.from(auth), id, permissions(auth));
    }

    @PostMapping("/{id}/{operation:submit|approve|reject|dispatch|in-transit|complete|cancel}")
    Detail transition(JwtAuthenticationToken auth, @PathVariable @Positive long id, @PathVariable String operation,
            @Valid @RequestBody(required = false) ActionInput input) {
        Action action = Action.valueOf(operation.toUpperCase(Locale.ROOT).replace('-', '_'));
        return transfers.transition(WarehouseScope.from(auth), id, action, input, permissions(auth));
    }

    @PostMapping(value = "/{id}/receive", consumes = MediaType.APPLICATION_JSON_VALUE)
    Detail receive(JwtAuthenticationToken auth, @PathVariable @Positive long id, @RequestHeader("Idempotency-Key") UUID key,
            @Valid @RequestBody ReceiveInput input) {
        return transfers.receive(WarehouseScope.from(auth), id, key, input, permissions(auth));
    }

    @GetMapping(value = "/{id}/document", produces = MediaType.TEXT_PLAIN_VALUE)
    ResponseEntity<String> document(JwtAuthenticationToken auth, @PathVariable @Positive long id) {
        var detail = transfers.get(WarehouseScope.from(auth), id, permissions(auth));
        var transfer = detail.transfer();
        var content = new StringBuilder().append("Stock transfer TR-").append(id)
                .append("\nSource: ").append(transfer.source()).append("\nDestination: ").append(transfer.destination())
                .append(" / ").append(transfer.destinationBin()).append("\nStatus: ").append(transfer.status())
                .append("\nRequested by: ").append(transfer.createdBy()).append("\nCreated: ").append(transfer.createdAt())
                .append("\nReason: ").append(transfer.reason()).append("\nDispatch reference: ")
                .append(transfer.dispatchReference() == null ? "—" : transfer.dispatchReference())
                .append("\n\nMaterials\n");
        for (var item : detail.items()) {
            content.append(item.sku()).append(" | ").append(item.material()).append(" | source bin ").append(item.sourceBin())
                    .append(" | ").append(item.quantity().toPlainString()).append(" ").append(item.unit())
                    .append(" | received ").append(item.received().toPlainString()).append(" | damaged ")
                    .append(item.damaged().toPlainString()).append(" | missing ").append(item.missing().toPlainString())
                    .append("\n");
        }
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"TR-" + id + ".txt\"")
                .contentType(MediaType.parseMediaType("text/plain;charset=UTF-8")).body(content.toString());
    }

    private static Set<String> permissions(JwtAuthenticationToken authentication) {
        return authentication.getAuthorities().stream().map(GrantedAuthority::getAuthority).collect(Collectors.toSet());
    }
}
