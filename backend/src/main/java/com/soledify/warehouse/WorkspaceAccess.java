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
        boolean developmentData
    ) {}

    @GetMapping("/api/workspace")
    Session session(JwtAuthenticationToken auth) {

        var permissions = auth.getAuthorities()
                .stream()
                .map(a -> a.getAuthority())
                .toList();

        boolean manage = permissions.contains("warehouse.manage");

        boolean suppliers =
                permissions.contains("supplier.manage")
                || permissions.contains("supplier.read");

        boolean purchaseOrderRead =
                permissions.contains("purchase_order.read");

        boolean purchaseOrderManage =
                permissions.contains("purchase_order.manage");

        boolean purchaseOrderApprove =
                permissions.contains("purchase_order.approve");

        boolean purchaseOrders =
                purchaseOrderRead || purchaseOrderManage || purchaseOrderApprove;

        boolean grnManage = permissions.contains("grn.manage");
        boolean grns = grnManage || permissions.contains("grn.read");

        boolean customerManage = permissions.contains("customer.manage");
        boolean customers = customerManage || permissions.contains("customer.read");

        boolean quotationManage = permissions.contains("quotation.manage");
        boolean quotations = quotationManage || permissions.contains("quotation.read");

        boolean salesOrderManage = permissions.contains("sales_order.manage");
        boolean salesOrders = salesOrderManage || permissions.contains("sales_order.read");

        boolean analyticsManage = permissions.contains("analytics.manage");
        boolean analytics = analyticsManage || permissions.contains("analytics.read");

        boolean supplierPortal = permissions.contains("portal.supplier");
        boolean customerPortal = permissions.contains("portal.customer");

        return new Session(
                manage || permissions.contains("warehouse.read"),
                permissions.contains("project.manage")
                        || permissions.contains("project.read"),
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
                Authz.longClaim(auth, "supplier_id"),
                Authz.longClaim(auth, "customer_id"),
                manage && permissions.contains("warehouse.all"),
                manage,
                development
        );
    }
}
