import { test, describe, before } from 'node:test';
import assert from 'node:assert/strict';
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const envPath = path.join(__dirname, '..', '.env');
const env = { ...process.env };
if (fs.existsSync(envPath)) {
  for (const line of fs.readFileSync(envPath, 'utf8').split(/\r?\n/)) {
    const match = line.match(/^\s*([^#=\s]+)\s*=\s*(.*?)\s*$/);
    if (match && !env[match[1]]) env[match[1]] = match[2].replace(/^["']|["']$/g, '');
  }
}

const ORIGIN = env.WAREHOUSE_API_ORIGIN || 'http://127.0.0.1:8080';
const SIGNING_KEY = env.WAREHOUSE_DEV_SIGNING_KEY;
const AUDIENCE = env.JWT_AUDIENCE || 'soledify-warehouse';

function signToken(permissions, subject = 'm2-node-test', extraClaims = {}) {
  const encode = (v) => Buffer.from(JSON.stringify(v)).toString('base64url');
  const now = Math.floor(Date.now() / 1000);
  const header = { alg: 'HS256', typ: 'JWT' };
  const claims = {
    iss: 'soledify-development',
    sub: subject,
    aud: [AUDIENCE],
    iat: now,
    exp: now + 3600,
    permissions,
    warehouse_ids: [],
    project_ids: [],
    ...extraClaims,
  };
  const message = `${encode(header)}.${encode(claims)}`;
  const sig = crypto.createHmac('sha256', SIGNING_KEY).update(message).digest('base64url');
  return `${message}.${sig}`;
}

async function api(method, urlPath, token, body = undefined) {
  const headers = {};
  if (token) headers.Authorization = `Bearer ${token}`;
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  const res = await fetch(ORIGIN + urlPath, {
    method,
    headers,
    body: body !== undefined ? JSON.stringify(body) : undefined,
  });
  const contentType = res.headers.get('content-type') || '';
  if (contentType.includes('json')) {
    const text = await res.text();
    return { status: res.status, data: text ? JSON.parse(text) : null, headers: res.headers };
  }
  const buf = Buffer.from(await res.arrayBuffer());
  return { status: res.status, data: buf, headers: res.headers };
}

const ALL_M2 = [
  'warehouse.read', 'warehouse.all', 'inventory.cost.read',
  'supplier.read', 'supplier.manage',
  'purchase_order.read', 'purchase_order.manage', 'purchase_order.approve',
  'grn.read', 'grn.manage',
  'customer.read', 'customer.manage',
  'quotation.read', 'quotation.manage',
  'sales_order.read', 'sales_order.manage',
  'analytics.read', 'analytics.manage',
  'portal.supplier', 'portal.customer',
];

const READ_ONLY_M2 = [
  'warehouse.read', 'warehouse.all', 'inventory.cost.read',
  'supplier.read', 'purchase_order.read', 'grn.read',
  'customer.read', 'quotation.read', 'sales_order.read', 'analytics.read',
];

describe('Member 2 End-to-End API Integration Suite', () => {
  let creator;
  let approver;
  let reader;
  let activeSupplier;
  let rackVariant;
  let nashik;
  let nashikBin;

  before(async () => {
    const uid = crypto.randomUUID().slice(0, 6);
    creator = signToken(ALL_M2, `m2-creator-${uid}`);
    approver = signToken(ALL_M2, `m2-approver-${uid}`);
    reader = signToken(READ_ONLY_M2, 'm2-reader');

    const supRes = await api('GET', '/api/suppliers', creator);
    assert.equal(supRes.status, 200);
    activeSupplier = supRes.data.find((s) => s.status === 'ACTIVE');
    assert.ok(activeSupplier, 'Active supplier seed must exist');

    const varRes = await api('GET', '/api/purchase-orders/variants?search=DEMO-MNT-RACK', creator);
    assert.equal(varRes.status, 200);
    rackVariant = varRes.data.find((v) => v.sku === 'DEMO-MNT-RACK');
    assert.ok(rackVariant, 'DEMO-MNT-RACK variant must exist');

    const whRes = await api('GET', '/api/grns/warehouses', creator);
    assert.equal(whRes.status, 200);
    nashik = whRes.data.find((w) => w.code === 'DEMO-NSK');
    assert.ok(nashik && nashik.bins.length > 0, 'DEMO-NSK warehouse and bin must exist');
    nashikBin = nashik.bins[0];
  });

  test('workspace session exposes all Member 2 flags', async () => {
    const res = await api('GET', '/api/workspace', creator);
    assert.equal(res.status, 200);
    for (const flag of [
      'suppliers', 'purchaseOrders', 'grns', 'customers',
      'quotations', 'salesOrders', 'analytics', 'supplierPortal', 'customerPortal',
    ]) {
      assert.equal(res.data[flag], true, `Expected workspace.${flag} === true`);
    }
  });

  test('Purchase Order 4-eyes approval, GRN stock posting, and binary exports', async () => {
    const expDate = new Date(Date.now() + 5 * 86400000).toISOString().slice(0, 10);
    const today = new Date().toISOString().slice(0, 10);

    const poPayload = {
      supplierId: activeSupplier.id,
      warehouseId: nashik.id,
      expectedDeliveryDate: expDate,
      notes: 'Node E2E PO test',
      items: [{ variantId: rackVariant.id, quantity: 10, unitPrice: 1500 }],
    };

    const created = await api('POST', '/api/purchase-orders', creator, poPayload);
    assert.equal(created.status, 201);
    assert.equal(created.data.status, 'DRAFT');
    assert.equal(created.data.totalAmount, 15000);

    poPayload.items[0].quantity = 12;
    const updated = await api('PUT', `/api/purchase-orders/${created.data.id}`, creator, poPayload);
    assert.equal(updated.status, 200);
    assert.equal(updated.data.totalAmount, 18000);

    const submitted = await api('POST', `/api/purchase-orders/${created.data.id}/submit`, creator);
    assert.equal(submitted.status, 200);
    assert.equal(submitted.data.status, 'SUBMITTED');

    // Creator cannot approve own PO, reader cannot approve
    assert.equal((await api('POST', `/api/purchase-orders/${created.data.id}/approve`, creator)).status, 403);
    assert.equal((await api('POST', `/api/purchase-orders/${created.data.id}/approve`, reader)).status, 403);

    const approved = await api('POST', `/api/purchase-orders/${created.data.id}/approve`, approver);
    assert.equal(approved.status, 200);
    assert.equal(approved.data.status, 'APPROVED');

    // Exports
    const poPdf = await api('GET', `/api/purchase-orders/${created.data.id}/export/pdf`, reader);
    assert.equal(poPdf.status, 200);
    assert.equal(poPdf.data.subarray(0, 5).toString('ascii'), '%PDF-');

    const poXls = await api('GET', `/api/purchase-orders/${created.data.id}/export/excel`, reader);
    assert.equal(poXls.status, 200);
    assert.equal(poXls.data.subarray(0, 2).toString('ascii'), 'PK');

    // Partial GRN: 5 good + 1 damaged + 1 rejected = 6 accepted against 12 ordered
    const poItemId = approved.data.items[0].id;
    const grnPayload = {
      purchaseOrderId: created.data.id,
      warehouseId: nashik.id,
      locationId: nashikBin.id,
      supplierInvoiceNo: `INV-${crypto.randomUUID().slice(0, 6)}`,
      receivedDate: today,
      notes: 'Partial shipment 1',
      postImmediately: true,
      items: [{
        poItemId,
        receivedQuantity: 5,
        damagedQuantity: 1,
        rejectedQuantity: 1,
        remarks: '1 scratched, 1 bent',
      }],
    };
    const grn1 = await api('POST', '/api/grns', creator, grnPayload);
    assert.equal(grn1.status, 201);
    assert.equal(grn1.data.status, 'POSTED');

    const poMid = await api('GET', `/api/purchase-orders/${created.data.id}`, reader);
    assert.equal(poMid.data.status, 'PARTIALLY_RECEIVED');
    assert.equal(poMid.data.items[0].receivedQuantity, 6);
    assert.equal(poMid.data.items[0].remainingQuantity, 6);

    // Over-receipt rejected with 409
    const overGrn = await api('POST', '/api/grns', creator, {
      ...grnPayload,
      items: [{ poItemId, receivedQuantity: 7, damagedQuantity: 0, rejectedQuantity: 0 }],
    });
    assert.equal(overGrn.status, 409);

    // Draft GRN then post remaining 6
    const grn2Draft = await api('POST', '/api/grns', creator, {
      ...grnPayload,
      postImmediately: false,
      items: [{ poItemId, receivedQuantity: 6, damagedQuantity: 0, rejectedQuantity: 0 }],
    });
    assert.equal(grn2Draft.status, 201);
    assert.equal(grn2Draft.data.status, 'DRAFT');

    const grn2Posted = await api('POST', `/api/grns/${grn2Draft.data.id}/post`, creator);
    assert.equal(grn2Posted.status, 200);
    assert.equal(grn2Posted.data.status, 'POSTED');

    const poDone = await api('GET', `/api/purchase-orders/${created.data.id}`, reader);
    assert.equal(poDone.data.status, 'RECEIVED');

    assert.equal((await api('GET', `/api/grns/${grn1.data.id}/export/pdf`, reader)).data.subarray(0, 5).toString('ascii'), '%PDF-');
    assert.equal((await api('GET', `/api/grns/${grn1.data.id}/export/excel`, reader)).data.subarray(0, 2).toString('ascii'), 'PK');
  });

  test('Customers, Quotations conversion, Sales Orders reservation & shipping, and exports', async () => {
    const uid = crypto.randomUUID().slice(0, 6).toUpperCase();
    const custPayload = {
      code: `C-${uid}`,
      companyName: `Solar Test Corp ${uid}`,
      contactPerson: 'Priya Nair',
      email: `buyer-${uid.toLowerCase()}@example.org`,
      phone: '+91 98200 11223',
      address: '101 Energy Park',
      city: 'Pune',
      region: 'Maharashtra',
      postalCode: '411001',
      country: 'India',
      taxId: '27AABCT1234Z1Z5',
      creditLimit: 1000000,
    };

    const cust = await api('POST', '/api/customers', creator, custPayload);
    assert.equal(cust.status, 201);
    assert.equal((await api('POST', '/api/customers', creator, custPayload)).status, 409);
    assert.equal((await api('PUT', `/api/customers/${cust.data.id}`, creator, { ...custPayload, city: 'Mumbai' })).status, 200);
    assert.equal((await api('POST', `/api/customers/${cust.data.id}/deactivate`, creator)).data.status, 'INACTIVE');
    assert.equal((await api('POST', `/api/customers/${cust.data.id}/reactivate`, creator)).data.status, 'ACTIVE');

    assert.equal((await api('GET', '/api/customers/export/pdf', reader)).data.subarray(0, 5).toString('ascii'), '%PDF-');
    assert.equal((await api('GET', '/api/customers/export/excel', reader)).data.subarray(0, 2).toString('ascii'), 'PK');

    // Quotation create -> send -> accept -> convert
    const validUntil = new Date(Date.now() + 20 * 86400000).toISOString().slice(0, 10);
    const quote = await api('POST', '/api/quotations', creator, {
      customerId: cust.data.id,
      warehouseId: nashik.id,
      validUntil,
      notes: 'Node E2E Quote',
      items: [{
        variantId: rackVariant.id,
        quantity: 4,
        unitPrice: 1600,
        discountPercent: 10,
        taxPercent: 18,
      }],
    });
    assert.equal(quote.status, 201);
    assert.equal(quote.data.totalAmount, 6796.8);
    assert.equal((await api('POST', `/api/quotations/${quote.data.id}/send`, creator)).data.status, 'SENT');
    assert.equal((await api('POST', `/api/quotations/${quote.data.id}/accept`, creator)).data.status, 'ACCEPTED');

    assert.equal((await api('GET', `/api/quotations/${quote.data.id}/export/pdf`, reader)).data.subarray(0, 5).toString('ascii'), '%PDF-');
    assert.equal((await api('GET', `/api/quotations/${quote.data.id}/export/excel`, reader)).data.subarray(0, 2).toString('ascii'), 'PK');

    const converted = await api('POST', `/api/quotations/${quote.data.id}/convert`, creator, {
      warehouseId: nashik.id,
    });
    assert.equal(converted.status, 201);
    assert.equal(converted.data.status, 'DRAFT');
    assert.equal((await api('GET', `/api/quotations/${quote.data.id}`, reader)).data.status, 'CONVERTED');

    const soId = converted.data.id;
    const confirmed = await api('POST', `/api/sales-orders/${soId}/confirm`, creator);
    assert.equal(confirmed.status, 200);
    assert.equal(confirmed.data.status, 'CONFIRMED');
    const soItemId = confirmed.data.items[0].id;

    // Partial + final shipment + delivery
    const partShip = await api('POST', `/api/sales-orders/${soId}/ship`, creator, {
      reference: 'AWB-1',
      items: [{ salesOrderItemId: soItemId, quantity: 2 }],
    });
    assert.equal(partShip.status, 200);
    assert.equal(partShip.data.status, 'PARTIALLY_SHIPPED');

    const fullShip = await api('POST', `/api/sales-orders/${soId}/ship`, creator, {
      reference: 'AWB-2',
      items: [{ salesOrderItemId: soItemId, quantity: 2 }],
    });
    assert.equal(fullShip.status, 200);
    assert.equal(fullShip.data.status, 'SHIPPED');

    const delivered = await api('POST', `/api/sales-orders/${soId}/deliver`, creator);
    assert.equal(delivered.status, 200);
    assert.equal(delivered.data.status, 'DELIVERED');

    assert.equal((await api('GET', `/api/sales-orders/${soId}/export/pdf`, reader)).data.subarray(0, 5).toString('ascii'), '%PDF-');
    assert.equal((await api('GET', `/api/sales-orders/${soId}/export/excel`, reader)).data.subarray(0, 2).toString('ascii'), 'PK');

    // Confirm and cancel releases stock
    const draft2 = await api('POST', '/api/sales-orders', creator, {
      customerId: cust.data.id,
      warehouseId: nashik.id,
      orderDate: new Date().toISOString().slice(0, 10),
      items: [{ variantId: rackVariant.id, quantity: 2, unitPrice: 1600 }],
    });
    assert.equal(draft2.status, 201);
    assert.equal((await api('POST', `/api/sales-orders/${draft2.data.id}/confirm`, creator)).status, 200);
    assert.equal((await api('POST', `/api/sales-orders/${draft2.data.id}/cancel`, creator)).data.status, 'CANCELLED');
  });

  test('Performance, Sales & Inventory Analytics, Slow/Dead Stock Reports & Exports', async () => {
    const supPerf = await api('GET', '/api/performance/suppliers', reader);
    assert.equal(supPerf.status, 200);
    assert.ok(supPerf.data.length >= 1);

    const empPerf = await api('GET', '/api/performance/employees', reader);
    assert.equal(empPerf.status, 200);
    assert.ok(empPerf.data.length >= 1);

    const empSub = `emp-${crypto.randomUUID().slice(0, 6)}`;
    const empCreate = await api('POST', '/api/performance/employees', creator, {
      subject: empSub,
      fullName: 'Node Test Rep',
      email: `${empSub}@example.org`,
      department: 'Sales',
      roleTitle: 'Account Exec',
      salesTarget: 800000,
    });
    assert.equal(empCreate.status, 201);

    const analytics = await api('GET', '/api/analytics/overview?days=30', reader);
    assert.equal(analytics.status, 200);
    assert.ok(analytics.data.totalInventoryValue > 0);
    assert.ok(analytics.data.totalSalesRevenue > 0);

    const aging = await api('GET', '/api/reports/stock-aging?slowDays=30&deadDays=90', reader);
    assert.equal(aging.status, 200);
    assert.ok(aging.data.deadCount > 0);
    assert.ok(aging.data.deadStockValue > 0);

    for (const [ep, prefix] of [
      ['/api/performance/suppliers/export/pdf', '%PDF-'],
      ['/api/performance/suppliers/export/excel', 'PK'],
      ['/api/performance/employees/export/pdf', '%PDF-'],
      ['/api/performance/employees/export/excel', 'PK'],
      ['/api/analytics/export/pdf', '%PDF-'],
      ['/api/analytics/export/excel', 'PK'],
      ['/api/reports/stock-aging/export/pdf', '%PDF-'],
      ['/api/reports/stock-aging/export/excel', 'PK'],
    ]) {
      const r = await api('GET', ep, reader);
      assert.equal(r.status, 200, ep);
      assert.equal(r.data.subarray(0, prefix.length).toString('ascii'), prefix, ep);
    }
  });

  test('Supplier and Customer Portals respect partner scoping and actions', async () => {
    const supTok = signToken(['portal.supplier'], 'sup-portal-user', { supplier_id: activeSupplier.id });
    const supDash = await api('GET', '/api/portal/supplier/dashboard', supTok);
    assert.equal(supDash.status, 200);
    assert.equal(supDash.data.scoped, true);
    assert.equal((await api('GET', `/api/portal/supplier/dashboard?supplierId=${activeSupplier.id + 999}`, supTok)).status, 403);

    const ackPo = supDash.data.purchaseOrders.find((p) => ['SUBMITTED', 'APPROVED', 'PARTIALLY_RECEIVED'].includes(p.status));
    if (ackPo) {
      const promised = new Date(Date.now() + 3 * 86400000).toISOString().slice(0, 10);
      const ackRes = await api('POST', `/api/portal/supplier/purchase-orders/${ackPo.id}/acknowledge`, supTok, {
        promisedDeliveryDate: promised,
        note: 'Acknowledged in Node test',
      });
      assert.equal(ackRes.status, 200);
      assert.equal(ackRes.data.supplierPromisedDate, promised);
      const pdf = await api('GET', `/api/portal/supplier/purchase-orders/${ackPo.id}/export/pdf`, supTok);
      assert.equal(pdf.data.subarray(0, 5).toString('ascii'), '%PDF-');
    }

    const custList = await api('GET', '/api/customers?search=DEMO-C01', creator);
    const c01 = custList.data[0];
    const custTok = signToken(['portal.customer'], 'cust-portal-user', { customer_id: c01.id });
    assert.equal((await api('GET', `/api/portal/customer/dashboard?customerId=${c01.id + 999}`, custTok)).status, 403);

    const sentQuote = await api('POST', '/api/quotations', creator, {
      customerId: c01.id,
      warehouseId: nashik.id,
      validUntil: new Date(Date.now() + 10 * 86400000).toISOString().slice(0, 10),
      items: [{ variantId: rackVariant.id, quantity: 1, unitPrice: 1500 }],
    });
    await api('POST', `/api/quotations/${sentQuote.data.id}/send`, creator);

    const accepted = await api('POST', `/api/portal/customer/quotations/${sentQuote.data.id}/respond`, custTok, {
      accept: true,
      note: 'Approved via Customer Portal test',
    });
    assert.equal(accepted.status, 200);
    assert.equal(accepted.data.status, 'ACCEPTED');

    const custDash = await api('GET', '/api/portal/customer/dashboard', custTok);
    assert.equal(custDash.status, 200);
    assert.equal(custDash.data.scoped, true);
    if (custDash.data.salesOrders.length > 0) {
      const oid = custDash.data.salesOrders[0].id;
      const inq = await api('POST', `/api/portal/customer/sales-orders/${oid}/inquiry`, custTok, {
        message: 'Check delivery date please',
      });
      assert.equal(inq.status, 200);
      const pdf = await api('GET', `/api/portal/customer/sales-orders/${oid}/export/pdf`, custTok);
      assert.equal(pdf.data.subarray(0, 5).toString('ascii'), '%PDF-');
    }
  });
});
