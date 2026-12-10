package com.soledify.portal;

import static com.soledify.portal.PortalModels.*;

import com.soledify.shared.Authz;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/portal/supplier")
@Tag(name = "Supplier Portal")
@SecurityRequirement(name = "warehouseBearer")
class SupplierPortalController {

    private final PortalService service;

    SupplierPortalController(PortalService service) {
        this.service = service;
    }

    @GetMapping("/dashboard")
    SupplierDashboard dashboard(
            @RequestParam(required = false) Long supplierId,
            JwtAuthenticationToken auth) {
        Authz.require(auth, "portal.supplier");
        return service.supplierDashboard(supplierId, Authz.longClaim(auth, "supplier_id"), canPreview(auth));
    }

    @PostMapping("/purchase-orders/{poId}/acknowledge")
    SupplierPo acknowledge(
            @PathVariable long poId,
            @RequestParam(required = false) Long supplierId,
            @Valid @RequestBody AcknowledgeInput input,
            JwtAuthenticationToken auth) {
        Authz.require(auth, "portal.supplier");
        return service.acknowledgePo(poId, supplierId, Authz.longClaim(auth, "supplier_id"), canPreview(auth), input, auth.getName());
    }

    @PostMapping("/purchase-orders/{poId}/message")
    PortalInteraction message(
            @PathVariable long poId,
            @RequestParam(required = false) Long supplierId,
            @Valid @RequestBody MessageInput input,
            JwtAuthenticationToken auth) {
        Authz.require(auth, "portal.supplier");
        return service.postSupplierMessage(poId, supplierId, Authz.longClaim(auth, "supplier_id"), canPreview(auth), input, auth.getName());
    }

    @GetMapping("/purchase-orders/{poId}/export/pdf")
    ResponseEntity<byte[]> exportPoPdf(
            @PathVariable long poId,
            @RequestParam(required = false) Long supplierId,
            JwtAuthenticationToken auth) {
        Authz.require(auth, "portal.supplier");
        return service.exportSupplierPoPdf(poId, supplierId, Authz.longClaim(auth, "supplier_id"), canPreview(auth));
    }

    private static boolean canPreview(JwtAuthenticationToken auth) {
        return Authz.has(auth, "supplier.read") || Authz.has(auth, "supplier.manage");
    }
}
