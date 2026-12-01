export const transferApi = '/api/transfers';

export const statuses = {
  DRAFT: 'Draft',
  PENDING_APPROVAL: 'Pending approval',
  APPROVED: 'Approved',
  DISPATCHED: 'Dispatched',
  IN_TRANSIT: 'In transit',
  RECEIVED: 'Received',
  COMPLETED: 'Completed',
  REJECTED: 'Rejected',
  CANCELLED: 'Cancelled',
} as const;

export const actionLabels = {
  SUBMIT: 'Submit for approval',
  APPROVE: 'Approve',
  REJECT: 'Reject',
  DISPATCH: 'Record dispatch',
  IN_TRANSIT: 'Mark in transit',
  RECEIVE: 'Record receipt',
  COMPLETE: 'Complete transfer',
  CANCEL: 'Cancel transfer',
} as const;

export type Transfer = {
  id: number;
  sourceId: number;
  source: string;
  destinationId: number;
  destination: string;
  destinationBin: string;
  reason: string;
  status: keyof typeof statuses;
  dispatchReference: string | null;
  createdBy: string;
  createdAt: string;
  updatedAt: string;
};

export type ReceiptLine = { itemId: number; received: number; damaged: number; missing: number };
export type TransferItem = Omit<ReceiptLine, 'itemId'> & {
  id: number;
  sku: string;
  material: string;
  unit: string;
  sourceBin: string;
  quantity: number;
  outstanding: number;
};
export type Action = keyof typeof actionLabels;
export type TransferDetail = {
  transfer: Transfer;
  items: TransferItem[];
  actions: Action[];
  events: { action: string; actor: string; detail: string | null; occurredAt: string }[];
  receipts: { id: number; actor: string; occurredAt: string; items: ReceiptLine[] }[];
};
