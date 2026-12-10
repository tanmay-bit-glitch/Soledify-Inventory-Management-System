package com.soledify.warehouse;

import com.soledify.shared.Authz;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@SecurityRequirement(name = "warehouseBearer")
class WorkspaceAccess {
    private final boolean development;
    WorkspaceAccess(Environment environment) {
        development = environment.acceptsProfiles(Profiles.of("dev"));
    }

    record Session(
            boolean warehouses,
            boolean projects,
            boolean suppliers,
            boolean purchaseOrders,
            boolean purchaseOrderRead,
            boolean purchaseOrderManage,
            boolean purchaseOrderApprove,
            boolean grns,
            boolean grnManage,
            boolean customers,
            boolean customerManage,
            boolean quotations,
            boolean quotationManage,
            boolean salesOrders,
            boolean salesOrderManage,
            boolean analytics,
            boolean analyticsManage,
            boolean supplierPortal,
            boolean customerPortal,
            Long supplierPortalId,
            Long customerPortalId,
            boolean canCreate,
            boolean canManage,
            boolean admin,
            boolean catalog,
            boolean canManageCatalog,
            boolean inventory,
            boolean developmentData) {}

    @GetMapping("/api/workspace")
    Session session(JwtAuthenticationToken auth) {
        var permissions = auth.getAuthorities().stream().map(a -> a.getAuthority()).toList();
        boolean manage = permissions.contains("warehouse.manage");
        boolean admin = permissions.contains("users.read") || permissions.contains("users.manage") || permissions.contains("roles.manage");
        boolean canManageCatalog = permissions.contains("catalog.manage");
        boolean catalog = canManageCatalog || permissions.contains("catalog.read");
        boolean inventory = permissions.contains("inventory.read");

        boolean purchaseOrderManage = permissions.contains("purchase_order.manage");
        boolean purchaseOrderApprove = permissions.contains("purchase_order.approve");
        boolean purchaseOrderRead = purchaseOrderManage || purchaseOrderApprove || permissions.contains("purchase_order.read");
        boolean purchaseOrders = purchaseOrderRead;

        boolean suppliers = permissions.contains("supplier.manage")
                || permissions.contains("supplier.read")
                || purchaseOrderManage;

        boolean grnManage = permissions.contains("grn.manage");
        boolean grns = grnManage || permissions.contains("grn.read")
                || purchaseOrderManage || permissions.contains("purchase_order.read");

        boolean customerManage = permissions.contains("customer.manage");
        boolean quotationManage = permissions.contains("quotation.manage");
        boolean salesOrderManage = permissions.contains("sales_order.manage");

        boolean customers = customerManage || permissions.contains("customer.read")
                || quotationManage || salesOrderManage || permissions.contains("project.manage");

        boolean quotations = quotationManage || permissions.contains("quotation.read");
        boolean salesOrders = salesOrderManage || permissions.contains("sales_order.read");

        boolean analyticsManage = permissions.contains("analytics.manage");
        boolean analytics = analyticsManage || permissions.contains("analytics.read");

        Long supplierPortalId = Authz.longClaim(auth, "supplier_id");
        Long customerPortalId = Authz.longClaim(auth, "customer_id");
        boolean supplierPreview = development && (permissions.contains("supplier.read") || permissions.contains("supplier.manage"));
        boolean customerPreview = development && (permissions.contains("customer.read") || permissions.contains("customer.manage"));
        boolean supplierPortal = permissions.contains("portal.supplier") && (supplierPortalId != null || supplierPreview);
        boolean customerPortal = permissions.contains("portal.customer") && (customerPortalId != null || customerPreview);

        return new Session(
                manage || permissions.contains("warehouse.read"),
                permissions.contains("project.manage") || permissions.contains("project.read"),
                suppliers,
                purchaseOrders,
                purchaseOrderRead,
                purchaseOrderManage,
                purchaseOrderApprove,
                grns,
                grnManage,
                customers,
                customerManage,
                quotations,
                quotationManage,
                salesOrders,
                salesOrderManage,
                analytics,
                analyticsManage,
                supplierPortal,
                customerPortal,
                supplierPortalId,
                customerPortalId,
                permissions.contains("warehouse.create"),
                manage,
                admin,
                catalog,
                canManageCatalog,
                inventory,
                development);
    }
}
