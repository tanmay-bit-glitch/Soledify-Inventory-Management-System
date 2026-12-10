package com.soledify.analytics;

import static com.soledify.analytics.AnalyticsModels.*;

import com.soledify.export.DocumentExportService;
import com.soledify.export.DocumentExportService.MetaField;
import com.soledify.export.DocumentExportService.ReportDocument;
import com.soledify.export.DocumentExportService.SummaryLine;
import com.soledify.export.DocumentExportService.TableSpec;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class PerformanceService {

    private final JdbcClient db;
    private final DocumentExportService exports;

    PerformanceService(JdbcClient db, DocumentExportService exports) {
        this.db = db;
        this.exports = exports;
    }

    @Transactional(readOnly = true)
    List<SupplierPerformance> supplierPerformance() {
        record Row(
                long id, String companyName, String contactPerson, String status,
                long totalOrders, long completedOrders, long cancelledOrders, BigDecimal totalSpend,
                long grnCount, long onTimeDeliveries, long datedDeliveries,
                BigDecimal avgLeadDays, BigDecimal goodQty, BigDecimal totalInspectedQty
        ) {}

        var rows = db.sql("""
                SELECT s.id, s.company_name, s.contact_person, s.status,
                       COUNT(DISTINCT po.id) AS total_orders,
                       COUNT(DISTINCT CASE WHEN po.status IN ('APPROVED','PARTIALLY_RECEIVED','RECEIVED') THEN po.id END) AS completed_orders,
                       COUNT(DISTINCT CASE WHEN po.status = 'CANCELLED' THEN po.id END) AS cancelled_orders,
                       COALESCE((
                           SELECT SUM(po2.total_amount)
                           FROM purchase_orders po2
                           WHERE po2.supplier_id = s.id AND po2.status <> 'CANCELLED'
                       ), 0) AS total_spend,
                       COUNT(DISTINCT g.id) AS grn_count,
                       COUNT(DISTINCT CASE WHEN g.status = 'POSTED' AND po.expected_delivery_date IS NOT NULL
                           AND g.received_date <= po.expected_delivery_date THEN g.id END) AS on_time_deliveries,
                       COUNT(DISTINCT CASE WHEN g.status = 'POSTED' AND po.expected_delivery_date IS NOT NULL
                           THEN g.id END) AS dated_deliveries,
                       COALESCE((
                           SELECT AVG(DATEDIFF(g2.received_date, DATE(po3.created_at)))
                           FROM goods_receipt_notes g2
                           JOIN purchase_orders po3 ON po3.id = g2.purchase_order_id
                           WHERE g2.supplier_id = s.id AND g2.status = 'POSTED'
                       ), 0) AS avg_lead_days,
                       COALESCE((
                           SELECT SUM(gi.received_quantity)
                           FROM goods_receipt_note_items gi
                           JOIN goods_receipt_notes g3 ON g3.id = gi.grn_id
                           WHERE g3.supplier_id = s.id AND g3.status = 'POSTED'
                       ), 0) AS good_qty,
                       COALESCE((
                           SELECT SUM(gi.received_quantity + gi.damaged_quantity + gi.rejected_quantity)
                           FROM goods_receipt_note_items gi
                           JOIN goods_receipt_notes g3 ON g3.id = gi.grn_id
                           WHERE g3.supplier_id = s.id AND g3.status = 'POSTED'
                       ), 0) AS total_inspected_qty
                FROM suppliers s
                LEFT JOIN purchase_orders po ON po.supplier_id = s.id
                LEFT JOIN goods_receipt_notes g ON g.supplier_id = s.id
                GROUP BY s.id, s.company_name, s.contact_person, s.status
                ORDER BY total_spend DESC, s.company_name
                """).query(Row.class).list();

        return rows.stream().map(r -> {
            BigDecimal onTime = r.datedDeliveries() > 0
                    ? pct(BigDecimal.valueOf(r.onTimeDeliveries()), BigDecimal.valueOf(r.datedDeliveries()))
                    : new BigDecimal("100.0");
            BigDecimal quality = r.totalInspectedQty().signum() > 0
                    ? pct(r.goodQty(), r.totalInspectedQty())
                    : new BigDecimal("100.0");
            BigDecimal fulfillmentReliability = r.totalOrders() > 0
                    ? pct(BigDecimal.valueOf(r.totalOrders() - r.cancelledOrders()), BigDecimal.valueOf(r.totalOrders()))
                    : new BigDecimal("100.0");
            BigDecimal score = onTime.multiply(new BigDecimal("0.40"))
                    .add(quality.multiply(new BigDecimal("0.45")))
                    .add(fulfillmentReliability.multiply(new BigDecimal("0.15")))
                    .setScale(1, RoundingMode.HALF_UP);
            if (r.totalOrders() == 0 && r.grnCount() == 0) {
                score = BigDecimal.ZERO.setScale(1, RoundingMode.HALF_UP);
            }
            String tier = scoreTier(score, r.totalOrders() > 0 || r.grnCount() > 0);
            return new SupplierPerformance(
                    r.id(), r.companyName(), r.contactPerson(), r.status(),
                    r.totalOrders(), r.completedOrders(), r.cancelledOrders(),
                    r.totalSpend().setScale(2, RoundingMode.HALF_UP),
                    r.grnCount(),
                    r.datedDeliveries() > 0 ? onTime : BigDecimal.ZERO.setScale(1, RoundingMode.HALF_UP),
                    r.avgLeadDays().setScale(1, RoundingMode.HALF_UP),
                    r.totalInspectedQty().signum() > 0 ? quality : BigDecimal.ZERO.setScale(1, RoundingMode.HALF_UP),
                    score,
                    tier
            );
        }).toList();
    }

    @Transactional(readOnly = true)
    List<EmployeePerformance> employeePerformance() {
        record Row(
                long id, String subject, String fullName, String email, String department,
                String roleTitle, BigDecimal salesTarget, boolean active,
                long salesOrderCount, BigDecimal salesRevenue,
                long quotationCount, long convertedQuotationCount,
                long posCreated, long posApproved, long grnsProcessed
        ) {}

        var rows = db.sql("""
                SELECT e.id, e.subject,
                       COALESCE(u.display_name, e.full_name) AS full_name,
                       COALESCE(u.email, e.email) AS email,
                       e.department, e.role_title, e.sales_target,
                       COALESCE(u.active, e.active) AS active,
                       (SELECT COUNT(*) FROM sales_orders so WHERE so.salesperson_subject = e.subject AND so.status <> 'CANCELLED') AS sales_order_count,
                       (SELECT COALESCE(SUM(so.total_amount), 0) FROM sales_orders so WHERE so.salesperson_subject = e.subject AND so.status <> 'CANCELLED') AS sales_revenue,
                       (SELECT COUNT(*) FROM quotations q WHERE q.created_by = e.subject) AS quotation_count,
                       (SELECT COUNT(*) FROM quotations q WHERE q.created_by = e.subject AND q.status = 'CONVERTED') AS converted_quotation_count,
                       (SELECT COUNT(*) FROM purchase_orders po WHERE po.created_by = e.subject) AS pos_created,
                       (SELECT COUNT(*) FROM purchase_orders po WHERE po.approved_by = e.subject) AS pos_approved,
                       (SELECT COUNT(*) FROM goods_receipt_notes g WHERE g.received_by = e.subject AND g.status = 'POSTED') AS grns_processed
                FROM employees e
                LEFT JOIN users u ON u.id = e.user_id
                ORDER BY sales_revenue DESC, (pos_created + pos_approved + grns_processed) DESC, full_name
                """).query(Row.class).list();

        return rows.stream().map(r -> {
            BigDecimal attainment = r.salesTarget().signum() > 0
                    ? pct(r.salesRevenue(), r.salesTarget())
                    : BigDecimal.ZERO.setScale(1, RoundingMode.HALF_UP);
            BigDecimal conversion = r.quotationCount() > 0
                    ? pct(BigDecimal.valueOf(r.convertedQuotationCount()), BigDecimal.valueOf(r.quotationCount()))
                    : BigDecimal.ZERO.setScale(1, RoundingMode.HALF_UP);
            BigDecimal activityPoints = BigDecimal.valueOf(r.salesOrderCount() * 10L
                    + r.convertedQuotationCount() * 8L
                    + r.posCreated() * 5L
                    + r.posApproved() * 4L
                    + r.grnsProcessed() * 6L);
            BigDecimal score = attainment.min(new BigDecimal("100"))
                    .multiply(new BigDecimal("0.60"))
                    .add(activityPoints.min(new BigDecimal("100")).multiply(new BigDecimal("0.40")))
                    .setScale(1, RoundingMode.HALF_UP);
            return new EmployeePerformance(
                    r.id(), r.subject(), r.fullName(), r.email(), r.department(), r.roleTitle(),
                    r.salesTarget().setScale(2, RoundingMode.HALF_UP), r.active(),
                    r.salesOrderCount(), r.salesRevenue().setScale(2, RoundingMode.HALF_UP),
                    attainment, r.quotationCount(), r.convertedQuotationCount(), conversion,
                    r.posCreated(), r.posApproved(), r.grnsProcessed(), score
            );
        }).toList();
    }

    @Transactional
    EmployeePerformance createEmployee(EmployeeInput input) {
        var key = new GeneratedKeyHolder();
        String subject = input.subject().strip();
        Long userId = resolveM1UserId(subject);
        BigDecimal target = input.salesTarget() == null ? BigDecimal.ZERO : input.salesTarget().setScale(2, RoundingMode.HALF_UP);
        boolean active = input.active() == null || input.active();
        try {
            db.sql("""
                    INSERT INTO employees (user_id, subject, full_name, email, department, role_title, sales_target, active)
                    VALUES (:userId, :subject, :name, :email, :dept, :role, :target, :active)
                    """)
                    .param("userId", userId)
                    .param("subject", subject)
                    .param("name", input.fullName().strip())
                    .param("email", input.email().strip())
                    .param("dept", input.department().strip())
                    .param("role", input.roleTitle().strip())
                    .param("target", target)
                    .param("active", active)
                    .update(key, "id");
        } catch (DuplicateKeyException error) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "An employee with this subject already exists.");
        }
        long id = key.getKey().longValue();
        return employeePerformance().stream().filter(e -> e.employeeId() == id).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Employee not found."));
    }

    @Transactional
    EmployeePerformance updateEmployee(long id, EmployeeInput input) {
        Integer exists = db.sql("SELECT COUNT(*) FROM employees WHERE id = :id").param("id", id).query(Integer.class).single();
        if (exists == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Employee not found.");
        }
        String subject = input.subject().strip();
        Long userId = resolveM1UserId(subject);
        BigDecimal target = input.salesTarget() == null ? BigDecimal.ZERO : input.salesTarget().setScale(2, RoundingMode.HALF_UP);
        boolean active = input.active() == null || input.active();
        try {
            db.sql("""
                    UPDATE employees
                    SET user_id = :userId, subject = :subject, full_name = :name, email = :email,
                        department = :dept, role_title = :role, sales_target = :target, active = :active
                    WHERE id = :id
                    """)
                    .param("userId", userId)
                    .param("subject", subject)
                    .param("name", input.fullName().strip())
                    .param("email", input.email().strip())
                    .param("dept", input.department().strip())
                    .param("role", input.roleTitle().strip())
                    .param("target", target)
                    .param("active", active)
                    .param("id", id)
                    .update();
        } catch (DuplicateKeyException error) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "An employee with this subject already exists.");
        }
        return employeePerformance().stream().filter(e -> e.employeeId() == id).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Employee not found."));
    }

    private Long resolveM1UserId(String subject) {
        return db.sql("SELECT id FROM users WHERE subject = CONVERT(:subject USING utf8mb4) COLLATE utf8mb4_0900_as_cs")
                .param("subject", subject)
                .query(Long.class)
                .optional()
                .orElse(null);
    }

    @Transactional(readOnly = true)
    ResponseEntity<byte[]> exportSuppliersPdf() {
        return exports.pdfResponse("supplier-performance.pdf", buildSupplierDoc(supplierPerformance()), true);
    }

    @Transactional(readOnly = true)
    ResponseEntity<byte[]> exportSuppliersExcel() {
        return exports.excelResponse("supplier-performance.xlsx", "Supplier Performance", buildSupplierDoc(supplierPerformance()));
    }

    @Transactional(readOnly = true)
    ResponseEntity<byte[]> exportEmployeesPdf() {
        return exports.pdfResponse("employee-performance.pdf", buildEmployeeDoc(employeePerformance()), true);
    }

    @Transactional(readOnly = true)
    ResponseEntity<byte[]> exportEmployeesExcel() {
        return exports.excelResponse("employee-performance.xlsx", "Employee Performance", buildEmployeeDoc(employeePerformance()));
    }

    private ReportDocument buildSupplierDoc(List<SupplierPerformance> list) {
        var rows = new ArrayList<List<Object>>();
        BigDecimal spend = BigDecimal.ZERO;
        for (SupplierPerformance s : list) {
            spend = spend.add(s.totalSpend());
            rows.add(List.of(
                    s.companyName(),
                    s.status(),
                    s.totalOrders(),
                    s.grnCount(),
                    s.onTimeDeliveryRate() + "%",
                    s.averageLeadDays() + " d",
                    s.qualityAcceptanceRate() + "%",
                    s.overallScore(),
                    s.ratingTier(),
                    s.totalSpend()
            ));
        }
        return new ReportDocument(
                "Supplier Performance Scorecard",
                "Delivery reliability, quality acceptance, and spend",
                List.of(new MetaField("Suppliers Evaluated", String.valueOf(list.size()))),
                new TableSpec(
                        List.of("Supplier", "Status", "POs", "GRNs", "On-Time %", "Avg Lead", "Quality %", "Score", "Tier", "Spend (INR)"),
                        rows
                ),
                List.of(new SummaryLine("Total Procurement Spend (INR)", spend.setScale(2, RoundingMode.HALF_UP).toPlainString())),
                null
        );
    }

    private ReportDocument buildEmployeeDoc(List<EmployeePerformance> list) {
        var rows = new ArrayList<List<Object>>();
        BigDecimal revenue = BigDecimal.ZERO;
        for (EmployeePerformance e : list) {
            revenue = revenue.add(e.salesRevenue());
            rows.add(List.of(
                    e.fullName(),
                    e.department(),
                    e.salesOrderCount(),
                    e.salesRevenue(),
                    e.salesTarget(),
                    e.targetAttainmentPercent() + "%",
                    e.quoteConversionPercent() + "%",
                    e.purchaseOrdersCreated(),
                    e.grnsProcessed(),
                    e.totalScore()
            ));
        }
        return new ReportDocument(
                "Employee Performance Report",
                "Sales revenue, target attainment, and operational throughput",
                List.of(new MetaField("Employees Tracked", String.valueOf(list.size()))),
                new TableSpec(
                        List.of("Employee", "Department", "SOs", "Sales Revenue (INR)", "Target (INR)", "Attainment", "Quote Conv.", "POs", "GRNs", "Score"),
                        rows
                ),
                List.of(new SummaryLine("Total Employee Sales (INR)", revenue.setScale(2, RoundingMode.HALF_UP).toPlainString())),
                null
        );
    }

    private static BigDecimal pct(BigDecimal num, BigDecimal den) {
        return num.multiply(new BigDecimal("100")).divide(den, 1, RoundingMode.HALF_UP);
    }

    private static String scoreTier(BigDecimal score, boolean hasActivity) {
        if (!hasActivity) return "NO_DATA";
        if (score.compareTo(new BigDecimal("85")) >= 0) return "EXCELLENT";
        if (score.compareTo(new BigDecimal("70")) >= 0) return "GOOD";
        if (score.compareTo(new BigDecimal("50")) >= 0) return "FAIR";
        return "NEEDS_REVIEW";
    }
}
