const crypto = require('crypto');
const fs = require('fs');
const path = require('path');

const envPath = path.join(__dirname, '..', '.env');

if (fs.existsSync(envPath)) {
  for (const line of fs.readFileSync(envPath, 'utf8').split(/\r?\n/)) {
    const match = line.match(/^\s*([^#=\s]+)\s*=\s*(.*?)\s*$/);
    if (match && !process.env[match[1]]) {
      process.env[match[1]] = match[2].replace(/^["']|["']$/g, '');
    }
  }
}

const key = process.env.WAREHOUSE_DEV_SIGNING_KEY;
if (!key || Buffer.byteLength(key) < 32) {
  console.error('Missing or invalid WAREHOUSE_DEV_SIGNING_KEY in .env');
  process.exit(1);
}

const args = process.argv.slice(2);
const argValue = (flag) => {
  const idx = args.indexOf(flag);
  return idx >= 0 && idx + 1 < args.length ? args[idx + 1] : null;
};

const audience = process.env.JWT_AUDIENCE || 'soledify-warehouse';
const subject = argValue('--subject') || 'dev-procurement-manager';
const supplierPortalId = argValue('--supplier-portal-id');
const customerPortalId = argValue('--customer-portal-id');
const readOnly = args.includes('--read-only');

let permissions;
const extraClaims = {};

if (supplierPortalId) {
  permissions = ['portal.supplier'];
  extraClaims.supplier_id = Number(supplierPortalId);
} else if (customerPortalId) {
  permissions = ['portal.customer'];
  extraClaims.customer_id = Number(customerPortalId);
} else if (readOnly) {
  permissions = [
    'warehouse.read', 'warehouse.all',
    'project.read', 'project.all', 'recommendations.read',
    'supplier.read', 'purchase_order.read', 'grn.read',
    'customer.read', 'quotation.read', 'sales_order.read',
    'analytics.read',
  ];
} else {
  permissions = [
    'warehouse.read', 'warehouse.manage', 'warehouse.all',
    'transfer.create', 'transfer.approve', 'transfer.dispatch', 'transfer.receive',
    'project.read', 'project.manage', 'project.all', 'bom.manage',
    'reservation.create', 'reservation.release', 'dispatch.manage',
    'recommendations.read', 'recommendations.approve',
    'supplier.read', 'supplier.manage',
    'purchase_order.read', 'purchase_order.manage', 'purchase_order.approve',
    'grn.read', 'grn.manage',
    'customer.read', 'customer.manage',
    'quotation.read', 'quotation.manage',
    'sales_order.read', 'sales_order.manage',
    'analytics.read', 'analytics.manage',
    'portal.supplier', 'portal.customer',
  ];
}

const encode = (value) => Buffer.from(value).toString('base64url');
const now = Math.floor(Date.now() / 1000);
const header = { alg: 'HS256', typ: 'JWT' };
const claims = {
  iss: 'soledify-development',
  sub: subject,
  aud: [audience],
  iat: now,
  exp: now + 3600,
  permissions,
  warehouse_ids: [],
  project_ids: [],
  ...extraClaims,
};

const message = encode(JSON.stringify(header)) + '.' + encode(JSON.stringify(claims));
const signature = crypto.createHmac('sha256', key).update(message).digest('base64url');
console.log(message + '.' + signature);
