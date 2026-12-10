import { useContext, useState, type FormEvent } from 'react';
import { Layers, Plus, Save, ShieldAlert, Trash2 } from 'lucide-react';
import { useNavigate, useParams } from 'react-router-dom';
import { useAuth } from '../auth/api';
import { AccessContext, ApiError, type Page, request, useResource } from '../warehouse/api';
import { BackLink, Empty, Feedback, Loading, PageHeading, Status } from '../warehouse/ui';
import { catalogApi, type CategorySummary, type ProductDetail, type UnitDefinition, type VariantDetail } from './api';

export default function ProductDetailPage() {
  const { id } = useParams();
  const navigate = useNavigate();
  const token = useContext(AccessContext);
  const { hasPermission, hasAnyPermission } = useAuth();
  const canRead = hasAnyPermission('catalog.read', 'catalog.manage');
  const canManage = hasPermission('catalog.manage');

  const product = useResource<ProductDetail>(canRead && id ? catalogApi + '/products/' + id : null);
  const categories = useResource<Page<CategorySummary>>(canRead ? catalogApi + '/categories?size=100' : null);
  const units = useResource<UnitDefinition[]>(canRead ? catalogApi + '/units' : null);

  const [name, setName] = useState<string>();
  const [brand, setBrand] = useState<string>();
  const [categoryId, setCategoryId] = useState<string>();
  const [description, setDescription] = useState<string>();
  const [addingVariant, setAddingVariant] = useState(false);
  const [banner, setBanner] = useState<string>();
  const [error, setError] = useState<Error>();
  const [saving, setSaving] = useState(false);

  if (!canRead) {
    return <Feedback error={new Error('You do not have permission to view this product.')} />;
  }
  if (product.loading && !product.value) return <Loading>Loading product details…</Loading>;
  if (product.error) return <Feedback error={product.error} retry={product.reload} />;
  if (!product.value) return null;

  const p = product.value;
  const activeName = name ?? p.name;
  const activeBrand = brand ?? (p.brand ?? '');
  const activeCategoryId = categoryId ?? String(p.categoryId);
  const activeDescription = description ?? (p.description ?? '');

  async function saveProduct(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setError(undefined);
    setSaving(true);
    try {
      await request<ProductDetail>(catalogApi + '/products/' + p.id, token, {
        method: 'PUT',
        body: JSON.stringify({
          categoryId: Number(activeCategoryId),
          name: activeName.trim(),
          brand: activeBrand.trim() || null,
          description: activeDescription.trim() || null,
        }),
      });
      setName(undefined);
      setBrand(undefined);
      setCategoryId(undefined);
      setDescription(undefined);
      setBanner('Updated product details.');
      product.reload();
    } catch (failure) {
      setError(failure as Error);
    } finally {
      setSaving(false);
    }
  }

  async function removeProduct() {
    setError(undefined);
    setSaving(true);
    try {
      const response = await fetch(catalogApi + '/products/' + p.id, {
        method: 'DELETE',
        headers: { Authorization: 'Bearer ' + token },
      });
      if (!response.ok) {
        const problem = await response.json().catch(() => ({}));
        throw new ApiError(response.status, problem.detail ?? 'Could not delete product.');
      }
      navigate('/catalog');
    } catch (failure) {
      setError(failure as Error);
      setSaving(false);
    }
  }

  async function toggleProductActive() {
    setError(undefined);
    setSaving(true);
    try {
      const action = p.active ? 'deactivate' : 'activate';
      await request<ProductDetail>(`${catalogApi}/products/${p.id}/${action}`, token, {
        method: 'POST',
      });
      setBanner(`${p.active ? 'Deactivated' : 'Activated'} product ${p.name}.`);
      product.reload();
    } catch (failure) {
      setError(failure as Error);
    } finally {
      setSaving(false);
    }
  }

  return (
    <>
      <BackLink to="/catalog">Back to catalogue</BackLink>
      <PageHeading
        title={p.name}
        description={`${p.categoryName}${p.brand ? ` · ${p.brand}` : ''} · Product #${p.id}`}
        action={
          <div className="actions">
            <Status active={p.active} />
            {canManage && p.lifecycleToggleSupported && (
              <button type="button" className="button" disabled={saving} onClick={() => void toggleProductActive()}>
                {p.active ? 'Deactivate product' : 'Activate product'}
              </button>
            )}
            {canManage && p.variants.length === 0 && (
              <button type="button" className="button danger" disabled={saving} onClick={removeProduct}>
                <Trash2 size={16} aria-hidden="true" />
                Delete product
              </button>
            )}
          </div>
        }
      />

      {banner && (
        <div className="feedback success" role="status">
          <span>{banner}</span>
        </div>
      )}
      {error && <Feedback error={error} />}

      <section className="panel info-panel" aria-labelledby="product-overview-heading">
        <h2 id="product-overview-heading">Product specification</h2>
        {canManage && categories.value ? (
          <form className="form-layout" onSubmit={saveProduct}>
            <div className="form-grid">
              <label className="field">
                <span>Category *</span>
                <select value={activeCategoryId} onChange={(e) => setCategoryId(e.target.value)} required>
                  {categories.value.items.map((c) => (
                    <option key={c.id} value={String(c.id)}>
                      {c.name}
                    </option>
                  ))}
                </select>
              </label>
              <label className="field">
                <span>Product name *</span>
                <input value={activeName} onChange={(e) => setName(e.target.value)} required maxLength={160} />
              </label>
              <label className="field">
                <span>Brand</span>
                <input value={activeBrand} onChange={(e) => setBrand(e.target.value)} maxLength={120} />
              </label>
              <label className="field full">
                <span>Description</span>
                <textarea
                  value={activeDescription}
                  onChange={(e) => setDescription(e.target.value)}
                  maxLength={4000}
                  rows={2}
                />
              </label>
            </div>
            <div className="actions">
              <button type="submit" className="button primary" disabled={saving}>
                <Save size={16} aria-hidden="true" />
                Save product
              </button>
            </div>
          </form>
        ) : (
          <dl className="site-fields">
            <div>
              <dt>Category</dt>
              <dd>{p.categoryName}</dd>
            </div>
            <div>
              <dt>Brand</dt>
              <dd>{p.brand ?? '—'}</dd>
            </div>
            <div>
              <dt>Description</dt>
              <dd>{p.description ?? '—'}</dd>
            </div>
            <div>
              <dt>Operational references</dt>
              <dd>{p.hasReferencedVariants ? 'Referenced by M3 / inventory' : 'None'}</dd>
            </div>
          </dl>
        )}
      </section>

      <section className="panel" aria-labelledby="product-variants-heading">
        <div className="panel-header">
          <div className="panel-title">
            <Layers size={19} aria-hidden="true" />
            <h2 id="product-variants-heading">Product variants ({p.variants.length})</h2>
          </div>
          {canManage && (
            <button type="button" className="button primary" onClick={() => setAddingVariant((v) => !v)}>
              <Plus size={17} aria-hidden="true" />
              {addingVariant ? 'Close form' : 'Add variant'}
            </button>
          )}
        </div>

        {addingVariant && canManage && units.value && (
          <AddVariantForm
            productId={p.id}
            units={units.value}
            onCreated={(created) => {
              setAddingVariant(false);
              setBanner(`Created variant ${created.sku} (product_variants.id = ${created.id}).`);
              product.reload();
            }}
            onCancel={() => setAddingVariant(false)}
          />
        )}

        {p.variants.length ? (
          <div className="variant-cards">
            {p.variants.map((v) => (
              <VariantCard
                key={v.id}
                variant={v}
                canManage={canManage}
                units={units.value ?? []}
                onUpdated={(msg) => {
                  setBanner(msg);
                  product.reload();
                }}
              />
            ))}
          </div>
        ) : (
          <Empty>No variants defined for this product yet.</Empty>
        )}
      </section>
    </>
  );
}

function AddVariantForm({
  productId,
  units,
  onCreated,
  onCancel,
}: {
  productId: number;
  units: UnitDefinition[];
  onCreated: (v: VariantDetail) => void;
  onCancel: () => void;
}) {
  const token = useContext(AccessContext);
  const [sku, setSku] = useState('');
  const [inventoryUnit, setInventoryUnit] = useState(units[0]?.code ?? 'each');
  const [sizeSystem, setSizeSystem] = useState('');
  const [shoeSize, setShoeSize] = useState('');
  const [colour, setColour] = useState('');
  const [error, setError] = useState<Error>();
  const [saving, setSaving] = useState(false);
  const fieldErrors = error instanceof ApiError ? error.fields : {};

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setError(undefined);
    setSaving(true);
    try {
      const created = await request<VariantDetail>(catalogApi + `/products/${productId}/variants`, token, {
        method: 'POST',
        body: JSON.stringify({
          sku: sku.trim(),
          inventoryUnit,
          sizeSystem: sizeSystem.trim() || null,
          shoeSize: shoeSize.trim() || null,
          colour: colour.trim() || null,
        }),
      });
      onCreated(created);
    } catch (failure) {
      setError(failure as Error);
    } finally {
      setSaving(false);
    }
  }

  return (
    <form className="location-form" onSubmit={submit}>
      <h3>New variant</h3>
      {error && <Feedback error={error} />}
      <div className="form-grid">
        <label className="field">
          <span>SKU *</span>
          <input value={sku} onChange={(e) => setSku(e.target.value)} placeholder="e.g. SOL-PV550-B" required maxLength={64} />
          {fieldErrors.sku && <small className="field-error">{fieldErrors.sku}</small>}
        </label>
        <label className="field">
          <span>Inventory unit *</span>
          <select value={inventoryUnit} onChange={(e) => setInventoryUnit(e.target.value)} required>
            {units.map((u) => (
              <option key={u.code} value={u.code}>
                {u.code} · {u.name}
              </option>
            ))}
          </select>
        </label>
        <label className="field">
          <span>Finish / colour (optional)</span>
          <input value={colour} onChange={(e) => setColour(e.target.value)} maxLength={64} />
        </label>
        <label className="field">
          <span>Rating / system code (optional)</span>
          <input value={sizeSystem} onChange={(e) => setSizeSystem(e.target.value)} maxLength={12} />
        </label>
        <label className="field">
          <span>Frame / size spec (optional)</span>
          <input value={shoeSize} onChange={(e) => setShoeSize(e.target.value)} maxLength={16} />
        </label>
      </div>
      <div className="actions">
        <button type="button" className="button" onClick={onCancel}>
          Cancel
        </button>
        <button type="submit" className="button primary" disabled={saving}>
          {saving ? 'Adding…' : 'Add variant'}
        </button>
      </div>
    </form>
  );
}

function VariantCard({
  variant,
  canManage,
  units,
  onUpdated,
}: {
  variant: VariantDetail;
  canManage: boolean;
  units: UnitDefinition[];
  onUpdated: (msg: string) => void;
}) {
  const token = useContext(AccessContext);
  const [editing, setEditing] = useState(false);
  const [editingTech, setEditingTech] = useState(false);
  const [sku, setSku] = useState(variant.sku);
  const [inventoryUnit, setInventoryUnit] = useState(variant.inventoryUnit);
  const [colour, setColour] = useState(variant.colour ?? '');
  const [sizeSystem, setSizeSystem] = useState(variant.sizeSystem ?? '');
  const [shoeSize, setShoeSize] = useState(variant.shoeSize ?? '');

  const [family, setFamily] = useState<'PV_MODULE' | 'INVERTER' | 'DC_CABLE'>(variant.technicalProfile?.family ?? 'PV_MODULE');
  const [manufacturer, setManufacturer] = useState(variant.technicalProfile?.manufacturer ?? '');
  const [specsJson, setSpecsJson] = useState(
    variant.technicalProfile ? JSON.stringify(variant.technicalProfile.specifications, null, 2) : '{\n  "ratedPowerW": 550\n}',
  );
  const [error, setError] = useState<Error>();
  const [saving, setSaving] = useState(false);

  async function saveVariant(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setError(undefined);
    setSaving(true);
    try {
      await request<VariantDetail>(catalogApi + '/variants/' + variant.id, token, {
        method: 'PUT',
        body: JSON.stringify({
          sku: sku.trim(),
          inventoryUnit,
          sizeSystem: sizeSystem.trim() || null,
          shoeSize: shoeSize.trim() || null,
          colour: colour.trim() || null,
        }),
      });
      setEditing(false);
      onUpdated(`Updated variant ${sku.trim().toUpperCase()} (ID #${variant.id} preserved).`);
    } catch (failure) {
      setError(failure as Error);
    } finally {
      setSaving(false);
    }
  }

  async function saveTechnicalProfile(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setError(undefined);
    let parsed: Record<string, unknown>;
    try {
      parsed = JSON.parse(specsJson) as Record<string, unknown>;
      if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
        throw new Error('Specifications must be a JSON object.');
      }
    } catch (err) {
      setError(err instanceof Error ? err : new Error('Invalid JSON object.'));
      return;
    }
    setSaving(true);
    try {
      await request<VariantDetail>(catalogApi + `/variants/${variant.id}/technical-profile`, token, {
        method: 'PUT',
        body: JSON.stringify({
          family,
          manufacturer: manufacturer.trim(),
          specifications: parsed,
          unitPrice: variant.technicalProfile?.unitPrice ?? null,
          currency: variant.technicalProfile?.currency ?? null,
        }),
      });
      setEditingTech(false);
      onUpdated(`Saved technical profile for ${variant.sku}.`);
    } catch (failure) {
      setError(failure as Error);
    } finally {
      setSaving(false);
    }
  }

  async function deleteVariant() {
    setError(undefined);
    setSaving(true);
    try {
      const response = await fetch(catalogApi + '/variants/' + variant.id, {
        method: 'DELETE',
        headers: { Authorization: 'Bearer ' + token },
      });
      if (!response.ok) {
        const problem = await response.json().catch(() => ({}));
        throw new ApiError(response.status, problem.detail ?? 'Variant could not be deleted.');
      }
      onUpdated(`Deleted unreferenced variant ${variant.sku}.`);
    } catch (failure) {
      setError(failure as Error);
    } finally {
      setSaving(false);
    }
  }

  async function toggleVariantActive() {
    setError(undefined);
    setSaving(true);
    try {
      const action = variant.active ? 'deactivate' : 'activate';
      await request<VariantDetail>(`${catalogApi}/variants/${variant.id}/${action}`, token, {
        method: 'POST',
      });
      onUpdated(`${variant.active ? 'Deactivated' : 'Activated'} variant ${variant.sku}.`);
    } catch (failure) {
      setError(failure as Error);
    } finally {
      setSaving(false);
    }
  }

  return (
    <article className="variant-card">
      <div className="panel-header">
        <div>
          <strong className="mono">{variant.sku}</strong>
          <small>
            Variant ID #{variant.id} · Unit: {variant.inventoryUnit}
            {variant.colour ? ` · ${variant.colour}` : ''}
          </small>
        </div>
        <div className="actions">
          <Status active={variant.active} />
          {canManage && (
            <>
              <button type="button" className="button" onClick={() => setEditing((v) => !v)}>
                {editing ? 'Close edit' : 'Edit variant'}
              </button>
              <button type="button" className="button" onClick={() => setEditingTech((v) => !v)}>
                {editingTech ? 'Close profile' : 'Technical profile'}
              </button>
              {variant.lifecycleToggleSupported && (
                <button type="button" className="button" disabled={saving} onClick={() => void toggleVariantActive()}>
                  {variant.active ? 'Deactivate' : 'Activate'}
                </button>
              )}
              {!variant.referencedByOperations && (
                <button type="button" className="button danger" disabled={saving} onClick={deleteVariant}>
                  Delete
                </button>
              )}
            </>
          )}
        </div>
      </div>

      {variant.referencedByOperations && (
        <p className="muted variant-ref-note">
          <ShieldAlert size={14} aria-hidden="true" /> Protected reference ({variant.referenceSources.join(', ')}) — ID #{variant.id} cannot be deleted.
        </p>
      )}

      {variant.bomProfile && (
        <p className="muted">
          <strong>BOM specifications:</strong> {variant.bomProfile.specifications}
          {variant.bomProfile.compatibilityGroup ? ` (${variant.bomProfile.compatibilityGroup})` : ''}
        </p>
      )}

      {variant.technicalProfile && (
        <div className="muted">
          <strong>Technical profile ({variant.technicalProfile.family}):</strong> {variant.technicalProfile.manufacturer}
          {variant.technicalProfile.costRedacted
            ? ' · Unit cost: Restricted (requires inventory.cost.read)'
            : variant.technicalProfile.unitPrice !== null
              ? ` · Unit price: ${variant.technicalProfile.unitPrice} ${variant.technicalProfile.currency}`
              : ''}
        </div>
      )}

      {error && <Feedback error={error} />}

      {editing && canManage && (
        <form className="location-form" onSubmit={saveVariant}>
          <div className="form-grid">
            <label className="field">
              <span>SKU *</span>
              <input value={sku} onChange={(e) => setSku(e.target.value)} required maxLength={64} />
            </label>
            <label className="field">
              <span>Inventory unit *</span>
              <select value={inventoryUnit} onChange={(e) => setInventoryUnit(e.target.value)} required>
                {units.map((u) => (
                  <option key={u.code} value={u.code}>
                    {u.code} · {u.name}
                  </option>
                ))}
              </select>
            </label>
            <label className="field">
              <span>Finish / colour</span>
              <input value={colour} onChange={(e) => setColour(e.target.value)} maxLength={64} />
            </label>
            <label className="field">
              <span>System code</span>
              <input value={sizeSystem} onChange={(e) => setSizeSystem(e.target.value)} maxLength={12} />
            </label>
            <label className="field">
              <span>Frame / size spec</span>
              <input value={shoeSize} onChange={(e) => setShoeSize(e.target.value)} maxLength={16} />
            </label>
          </div>
          <div className="actions">
            <button type="submit" className="button primary" disabled={saving}>
              Save changes
            </button>
          </div>
        </form>
      )}

      {editingTech && canManage && (
        <form className="location-form" onSubmit={saveTechnicalProfile}>
          <div className="form-grid">
            <label className="field">
              <span>Equipment family *</span>
              <select
                value={family}
                onChange={(e) => setFamily(e.target.value as 'PV_MODULE' | 'INVERTER' | 'DC_CABLE')}
              >
                <option value="PV_MODULE">PV_MODULE</option>
                <option value="INVERTER">INVERTER</option>
                <option value="DC_CABLE">DC_CABLE</option>
              </select>
            </label>
            <label className="field">
              <span>Manufacturer *</span>
              <input value={manufacturer} onChange={(e) => setManufacturer(e.target.value)} required maxLength={120} />
            </label>
            <label className="field full">
              <span>Specifications JSON *</span>
              <textarea value={specsJson} onChange={(e) => setSpecsJson(e.target.value)} rows={4} required />
            </label>
          </div>
          <div className="actions">
            <button type="submit" className="button primary" disabled={saving}>
              Save technical profile
            </button>
          </div>
        </form>
      )}
    </article>
  );
}
