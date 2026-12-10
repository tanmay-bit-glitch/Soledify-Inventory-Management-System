export const inventoryApi = '/api/inventory';

export type PermittedWarehouse = {
  id: number;
  code: string;
  name: string;
  active: boolean;
};

export type InventorySummary = {
  warehouseCount: number;
  positionCount: number;
  distinctVariants: number;
  totalPhysical: number;
  totalReserved: number;
  totalUnavailable: number;
  totalAvailable: number;
  lowStockCount: number;
  totalInventoryValue: number | null;
  costRedacted: boolean;
};

export type InventoryPosition = {
  id: number;
  warehouseId: number;
  warehouseCode: string;
  warehouseName: string;
  locationId: number;
  locationCode: string;
  locationName: string;
  variantId: number;
  sku: string;
  materialName: string;
  categoryName: string;
  unit: string;
  physical: number;
  reserved: number;
  unavailable: number;
  available: number;
  incoming: number;
  outgoing: number;
  reorderLevel: number;
  belowReorder: boolean;
  unitCost: number | null;
  inventoryValue: number | null;
  costRedacted: boolean;
  updatedAt: string;
};

export type StockMovement = {
  id: number;
  positionId: number;
  warehouseId: number;
  warehouseCode: string;
  warehouseName: string;
  locationId: number;
  locationCode: string;
  variantId: number;
  sku: string;
  materialName: string;
  unit: string;
  movementType: string;
  quantityDelta: number;
  reference: string;
  actor: string;
  occurredAt: string;
  sourceType?: string | null;
  sourceId?: string | null;
  reasonCode?: string | null;
  beforePhysical?: number | null;
  afterPhysical?: number | null;
  requestKey?: string | null;
};
