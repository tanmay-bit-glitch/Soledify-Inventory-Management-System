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
@RequestMapping("/api/portal/customer")
@Tag(name = "Customer Portal")
@SecurityRequirement(name = "warehouseBearer")
class CustomerPortalController {

    private final PortalService service;

    CustomerPortalController(PortalService service) {
        this.service = service;
    }

    @GetMapping("/dashboard")
    CustomerDashboard dashboard(
            @RequestParam(required = false) Long customerId,
            JwtAuthenticationToken auth) {
        Authz.require(auth, "portal.customer");
        return service.customerDashboard(customerId, Authz.longClaim(auth, "customer_id"), canPreview(auth));
    }

    @PostMapping("/quotations/{quoteId}/respond")
    CustomerQuotation respondToQuotation(
            @PathVariable long quoteId,
            @RequestParam(required = false) Long customerId,
            @Valid @RequestBody QuoteResponseInput input,
            JwtAuthenticationToken auth) {
        Authz.require(auth, "portal.customer");
        return service.respondToQuotation(quoteId, customerId, Authz.longClaim(auth, "customer_id"), canPreview(auth), input, auth.getName());
    }

    @PostMapping("/sales-orders/{orderId}/inquiry")
    PortalInteraction submitInquiry(
            @PathVariable long orderId,
            @RequestParam(required = false) Long customerId,
            @Valid @RequestBody MessageInput input,
            JwtAuthenticationToken auth) {
        Authz.require(auth, "portal.customer");
        return service.submitOrderInquiry(orderId, customerId, Authz.longClaim(auth, "customer_id"), canPreview(auth), input, auth.getName());
    }

    @GetMapping("/quotations/{quoteId}/export/pdf")
    ResponseEntity<byte[]> exportQuotePdf(
            @PathVariable long quoteId,
            @RequestParam(required = false) Long customerId,
            JwtAuthenticationToken auth) {
        Authz.require(auth, "portal.customer");
        return service.exportCustomerQuotationPdf(quoteId, customerId, Authz.longClaim(auth, "customer_id"), canPreview(auth));
    }

    @GetMapping("/sales-orders/{orderId}/export/pdf")
    ResponseEntity<byte[]> exportOrderPdf(
            @PathVariable long orderId,
            @RequestParam(required = false) Long customerId,
            JwtAuthenticationToken auth) {
        Authz.require(auth, "portal.customer");
        return service.exportCustomerOrderPdf(orderId, customerId, Authz.longClaim(auth, "customer_id"), canPreview(auth));
    }

    private static boolean canPreview(JwtAuthenticationToken auth) {
        return Authz.has(auth, "customer.read") || Authz.has(auth, "customer.manage");
    }
}
