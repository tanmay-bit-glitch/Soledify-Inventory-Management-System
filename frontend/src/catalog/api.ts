export const catalogApi = '/api/catalog';

export type UnitDefinition = {
  code: string;
  name: string;
  fractionalAllowed: boolean;
  maxScale: number;
  description: string;
};

export type CategorySummary = {
  id: number;
  name: string;
  productCount: number;
  active: boolean;
  lifecycleToggleSupported: boolean;
};

export type BomMaterialProfileView = {
  specifications: string;
  compatibilityGroup: string | null;
};

export type TechnicalProfileView = {
  family: 'PV_MODULE' | 'INVERTER' | 'DC_CABLE';
  manufacturer: string;
  specifications: Record<string, unknown>;
  unitPrice: number | null;
  currency: string | null;
  costRedacted: boolean;
};

export type VariantSummary = {
  id: number;
  productId: number;
  productName: string;
  categoryId: number;
  categoryName: string;
  sku: string;
  inventoryUnit: string;
  sizeSystem: string | null;
  shoeSize: string | null;
  colour: string | null;
  active: boolean;
  lifecycleToggleSupported: boolean;
  referencedByOperations: boolean;
  hasTechnicalProfile: boolean;
  hasBomProfile: boolean;
};

export type VariantDetail = {
  id: number;
  productId: number;
  productName: string;
  categoryId: number;
  categoryName: string;
  sku: string;
  inventoryUnit: string;
  sizeSystem: string | null;
  shoeSize: string | null;
  colour: string | null;
  active: boolean;
  lifecycleToggleSupported: boolean;
  referencedByOperations: boolean;
  referenceSources: string[];
  bomProfile: BomMaterialProfileView | null;
  technicalProfile: TechnicalProfileView | null;
};

export type ProductSummary = {
  id: number;
  categoryId: number;
  categoryName: string;
  name: string;
  brand: string | null;
  description: string | null;
  variantCount: number;
  skus: string[];
  active: boolean;
  lifecycleToggleSupported: boolean;
};

export type ProductDetail = {
  id: number;
  categoryId: number;
  categoryName: string;
  name: string;
  brand: string | null;
  description: string | null;
  active: boolean;
  lifecycleToggleSupported: boolean;
  hasReferencedVariants: boolean;
  variants: VariantDetail[];
};
