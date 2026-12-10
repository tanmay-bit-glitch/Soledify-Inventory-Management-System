import { formatMoney } from '../shared/exportDownload';
import { quantity } from '../warehouse/api';

type WarehouseMetrics = {
  totalWarehouses: number;
  activeWarehouses: number;
  skuCount: number;
  totalPhysicalUnits: number;
  totalAvailableUnits: number;
  totalReservedUnits: number;
  totalIncomingUnits: number;
  totalOutgoingUnits: number;
  lowStockPositions: number;
  pendingTransfers: number;
  totalInventoryValue?: number | null;
  costRedacted: boolean;
};

type ProcurementMetrics = {
  activeSuppliers?: number | null;
  draftPurchaseOrders?: number | null;
  submittedPurchaseOrders?: number | null;
  openPurchaseOrders?: number | null;
  draftGrns?: number | null;
  postedGrnsLast30Days?: number | null;
};

type CommercialMetrics = {
  activeCustomers?: number | null;
  openQuotations?: number | null;
  draftSalesOrders?: number | null;
  confirmedSalesOrders?: number | null;
  shippedSalesOrdersLast30Days?: number | null;
  salesRevenueLast30Days?: number | null;
};

type ProjectMetrics = {
  totalProjects: number;
  activeProjects: number;
  completedProjects: number;
  activeReservations: number;
};

type CatalogMetrics = {
  categories: number;
  products: number;
  variants: number;
};

type RecentMovement = {
  id: number;
  warehouseCode: string;
  warehouseName: string;
  binCode: string;
  sku: string;
  material: string;
  movementType: string;
  quantityDelta: number;
  reference: string;
  actor: string;
  occurredAt: string;
};

export type DashboardSummary = {
  actor: string;
  generatedAt: string;
  warehouseAll: boolean;
  costVisible: boolean;
  warehouse?: WarehouseMetrics | null;
  procurement?: ProcurementMetrics | null;
  commercial?: CommercialMetrics | null;
  projects?: ProjectMetrics | null;
  catalog?: CatalogMetrics | null;
  recentMovements?: RecentMovement[];
};

type Metric = [label: string, value: number | null | undefined, money?: boolean];
type Section = { title: string; path: string; link: string; rows: [string, string][] };

export function buildOperationsReport(data: DashboardSummary) {
  const sections: Section[] = [];
  function add(title: string, path: string, link: string, metrics: Metric[]) {
    const rows: [string, string][] = [];
    for (const [label, amount, money] of metrics) {
      if (amount != null) rows.push([label, money ? formatMoney(amount) : quantity(amount)]);
    }
    if (rows.length) sections.push({ title, path, link, rows });
  }

  const { warehouse: w, procurement: p, commercial: c, projects, catalog } = data;
  const stockValues = w ? [
    { label: 'Physical', value: w.totalPhysicalUnits, color: '#173a2e' },
    { label: 'Available', value: w.totalAvailableUnits, color: '#37775b' },
    { label: 'Reserved', value: w.totalReservedUnits, color: '#83964a' },
    { label: 'Incoming', value: w.totalIncomingUnits, color: '#418494' },
    { label: 'Outgoing', value: w.totalOutgoingUnits, color: '#b17836' },
  ] : [];
  const onHand = w ? [
    { label: 'Available', value: w.totalAvailableUnits, color: '#37775b' },
    { label: 'Reserved', value: w.totalReservedUnits, color: '#83964a' },
    { label: 'Unavailable', value: Number((w.totalPhysicalUnits - w.totalAvailableUnits - w.totalReservedUnits).toFixed(3)), color: '#b17836' },
  ] : [];
  const min = Math.min(0, ...stockValues.map(bar => bar.value));
  const max = Math.max(0, ...stockValues.map(bar => bar.value));
  const range = max - min || 1;
  const stock = stockValues.map(bar => ({
    ...bar,
    start: 100 * (Math.min(0, bar.value) - min) / range,
    width: 100 * Math.abs(bar.value) / range,
    zero: -100 * min / range,
  }));

  if (w) add('Warehouses & inventory', '/inventory', 'View inventory', [
    ['Warehouse sites', w.totalWarehouses], ['Active warehouses', w.activeWarehouses],
    ['Stocked SKUs', w.skuCount], ['Positions at or below reorder level', w.lowStockPositions],
    ['Pending transfers', w.pendingTransfers],
    ['Inventory value', data.costVisible && !w.costRedacted ? w.totalInventoryValue : null, true],
  ]);
  if (p) add('Procurement & receiving', '/purchase-orders', 'Open POs', [
    ['Active suppliers', p.activeSuppliers], ['Draft purchase orders', p.draftPurchaseOrders],
    ['Submitted purchase orders', p.submittedPurchaseOrders], ['Orders awaiting receipt', p.openPurchaseOrders],
    ['Draft goods receipts', p.draftGrns], ['Receipts posted in 30 days', p.postedGrnsLast30Days],
  ]);
  if (c) add('Commercial & sales orders', '/sales-orders', 'Open sales orders', [
    ['Active customers', c.activeCustomers], ['Open quotations', c.openQuotations],
    ['Draft sales orders', c.draftSalesOrders], ['Orders awaiting shipment', c.confirmedSalesOrders],
    ['Orders placed in 30 days and shipped or delivered', c.shippedSalesOrdersLast30Days],
    ['Non-cancelled order value in 30 days', c.salesRevenueLast30Days, true],
  ]);
  if (projects) add('Projects & allocations', '/projects', 'Open projects', [
    ['Total projects', projects.totalProjects], ['Active projects', projects.activeProjects],
    ['Completed projects', projects.completedProjects], ['Active reservations', projects.activeReservations],
  ]);
  if (catalog) add('Product catalogue', '/catalog', 'Open catalogue', [
    ['Categories', catalog.categories], ['Products', catalog.products], ['Variants', catalog.variants],
  ]);
  const highlights: string[] = [];
  if (w) highlights.push('Available stock totals ' + quantity(w.totalAvailableUnits) + ' of ' + quantity(w.totalPhysicalUnits) + ' on-hand units.');
  const workload: string[] = [];
  if (p?.openPurchaseOrders != null) {
    workload.push(quantity(p.openPurchaseOrders) + (p.openPurchaseOrders === 1 ? ' purchase order' : ' purchase orders') + ' awaiting receipt');
  }
  if (c?.confirmedSalesOrders != null) {
    workload.push(quantity(c.confirmedSalesOrders) + (c.confirmedSalesOrders === 1 ? ' sales order' : ' sales orders') + ' awaiting shipment');
  }
  if (workload.length) highlights.push('The current workload includes ' + workload.join(' and ') + '.');
  return { generatedAt: data.generatedAt, highlights: highlights.join(' '), stock, onHand, sections, movements: data.recentMovements ?? [] };
}
export type OperationsReport = ReturnType<typeof buildOperationsReport>;
