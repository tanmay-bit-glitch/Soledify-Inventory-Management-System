import { createContext, useCallback, useContext, useEffect, useState } from 'react';

export const warehouseApi = '/api/warehouses';

export type CapacityUnit = 'PALLET_POSITIONS' | 'SQUARE_METRES' | 'CUBIC_METRES';
export type LocationKind = 'ZONE' | 'RACK' | 'BIN';
export type Warehouse = {
  id: number;
  code: string;
  name: string;
  address: string;
  city: string;
  region: string;
  postalCode: string;
  country: string;
  contactName: string | null;
  contactEmail: string | null;
  contactPhone: string | null;
  managerName: string | null;
  managerSubject: string | null;
  capacityUnit: CapacityUnit | null;
  capacity: number | null;
  usedCapacity: number | null;
  utilizationPercent: number | null;
  active: boolean;
  version: number;
};
export type Overview = {
  totalWarehouses: number;
  activeWarehouses: number;
  averageUtilization: number | null;
  measuredWarehouses: number;
  currency: string;
  canManage: boolean;
  canCreate: boolean;
  developmentData: boolean;
  stock: {
    inventoryValue?: number | null;
    materialSkus: number;
    reservedSkus: number;
    availableSkus: number;
    incomingSkus: number;
    outgoingSkus: number;
    criticalShortages: number;
    pendingTransfers: number | null;
  };
};
export type StorageLocation = {
  id: number;
  parentId: number | null;
  code: string;
  name: string;
  kind: LocationKind;
};
export type StockPosition = {
  id: number;
  sku: string;
  material: string;
  category: string;
  location: string;
  unit: string;
  physical: number;
  unavailable: number;
  reserved: number;
  available: number;
  incoming: number;
  outgoing: number;
  reorderLevel: number;
  inventoryValue?: number | null;
};
export type Movement = {
  id: number;
  sku: string;
  material: string;
  location: string;
  type: string;
  quantity: number;
  unit: string;
  reference: string;
  actor: string;
  occurredAt: string;
};
export type Activity = {
  id: number;
  action: string;
  actor: string;
  detail: string;
  occurredAt: string;
};
export type Page<T> = { items: T[]; total: number; page: number; size: number };

export class ApiError extends Error {
  constructor(public status: number, message: string, public fields: Record<string, string> = {}) {
    super(message);
  }
}

export type Session = {
  warehouses: boolean;
  projects: boolean;
  suppliers: boolean;
  purchaseOrders: boolean;
  purchaseOrderRead: boolean;
  purchaseOrderManage: boolean;
  purchaseOrderApprove: boolean;
  grns: boolean;
  grnManage: boolean;
  customers: boolean;
  customerManage: boolean;
  quotations: boolean;
  quotationManage: boolean;
  salesOrders: boolean;
  salesOrderManage: boolean;
  analytics: boolean;
  analyticsManage: boolean;
  supplierPortal: boolean;
  customerPortal: boolean;
  supplierPortalId: number | null;
  customerPortalId: number | null;
  canCreate: boolean;
  canManage: boolean;
  admin?: boolean;
  catalog?: boolean;
  canManageCatalog?: boolean;
  inventory?: boolean;
  developmentData: boolean;
};

export const AccessContext = createContext('');

let tokenRefresher: (() => Promise<string | null>) | null = null;

export function registerTokenRefresher(refresher: (() => Promise<string | null>) | null) {
  tokenRefresher = refresher;
}

export async function apiResponse(path: string, token: string, options: RequestInit = {}, retried = false): Promise<Response> {
  const headers = new Headers(options.headers);
  headers.set('Authorization', 'Bearer ' + token);
  if (options.body && !headers.has('Content-Type')) headers.set('Content-Type', 'application/json');
  let response: Response;
  try {
    response = await fetch(path, { ...options, headers });
  } catch (error) {
    if (options.signal?.aborted) throw error;
    throw new ApiError(0, 'The API could not be reached. Check that it is running and try again.');
  }
  if (response.status === 401 && !retried && tokenRefresher) {
    const nextToken = await tokenRefresher();
    if (nextToken) {
      return apiResponse(path, nextToken, options, true);
    }
  }
  if (!response.ok) {
    const problem = await response.json().catch(() => ({}));
    const details = response.status === 401 ? 'Your access token is missing, invalid or expired.'
      : response.status === 403 ? 'Your account does not have permission to perform this action.'
        : problem.detail ?? 'The request could not be completed.';
    throw new ApiError(response.status, details, problem.errors);
  }
  return response;
}

export async function request<T>(path: string, token: string, options?: RequestInit): Promise<T> {
  return (await apiResponse(path, token, options)).json();
}

type Resource<T> = { value?: T; error?: Error; loading: boolean };

export function useResource<T>(path: string | null) {
  const token = useContext(AccessContext);
  const [revision, setRevision] = useState(0);
  const [response, setResponse] = useState<{
    key: string; revision: number; state: Resource<T>;
  }>();
  const reload = useCallback(() => setRevision((value) => value + 1), []);

  useEffect(() => {
    if (!path) return;
    const controller = new AbortController();
    request<T>(path, token, { signal: controller.signal }).then(
      (value) => {
        if (!controller.signal.aborted) setResponse({ key: path, revision, state: { value, loading: false } });
      },
      (error: Error) => {
        if (!controller.signal.aborted) setResponse({ key: path, revision, state: { error, loading: false } });
      },
    );
    return () => controller.abort();
  }, [path, revision, token]);

  const samePath = response?.key === path;
  const state: Resource<T> = samePath && response.revision === revision
    ? response.state : { value: samePath ? response.state.value : undefined, loading: !!path };
  return { ...state, reload };
}

export function queryPath(path: string, params: Record<string, string | number | boolean | undefined>) {
  const search = new URLSearchParams();
  Object.entries(params).forEach(([key, value]) => {
    if (value !== undefined && value !== '') search.set(key, String(value));
  });
  return path + (search.size ? '?' + search.toString() : '');
}

const numberFormat = new Intl.NumberFormat('en-IN', { maximumFractionDigits: 3 });
const dateFormat = new Intl.DateTimeFormat('en-IN', { dateStyle: 'medium', timeStyle: 'short' });

export function quantity(value: number | null) {
  return value === null ? '—' : numberFormat.format(value);
}

export function timestamp(value: string) {
  return dateFormat.format(new Date(value));
}

export const capacityUnits: Record<CapacityUnit, string> = {
  PALLET_POSITIONS: 'pallet positions',
  SQUARE_METRES: 'm²',
  CUBIC_METRES: 'm³',
};
