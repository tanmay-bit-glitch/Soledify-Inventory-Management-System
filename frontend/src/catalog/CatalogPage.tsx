import { useContext, useState, type FormEvent } from 'react';
import { Boxes, FolderTree, Layers, Plus, Tags, Trash2 } from 'lucide-react';
import { Link } from 'react-router-dom';
import { useAuth } from '../auth/api';
import { AccessContext, ApiError, type Page, queryPath, request, useResource } from '../warehouse/api';
import { Empty, Feedback, Loading, PageHeading, Pagination, SearchField, Status, Table } from '../warehouse/ui';
import { catalogApi, type CategorySummary, type ProductDetail, type ProductSummary, type UnitDefinition, type VariantSummary } from './api';

type CatalogTab = 'products' | 'variants' | 'categories';

export default function CatalogPage() {
  const { hasPermission, hasAnyPermission } = useAuth();
  const canRead = hasAnyPermission('catalog.read', 'catalog.manage');
  const canManage = hasPermission('catalog.manage');

  const [tab, setTab] = useState<CatalogTab>('products');
  const [banner, setBanner] = useState<string>();

  const categories = useResource<Page<CategorySummary>>(canRead ? catalogApi + '/categories?size=100' : null);
  const units = useResource<UnitDefinition[]>(canRead ? catalogApi + '/units' : null);

  if (!canRead) {
    return <Feedback error={new Error('You do not have permission to view the product catalogue.')} />;
  }

  return (
    <>
      <PageHeading
        title="Product & material catalogue"
        description="Manage categories, solar materials, SKUs, and units of measure anchored to product_variants.id."
      />

      {banner && (
        <div className="feedback success" role="status">
          <span>{banner}</span>
        </div>
      )}

      <div className="tabs" role="tablist" aria-label="Catalogue sections">
        <button
          type="button"
          role="tab"
          aria-selected={tab === 'products'}
          className={tab === 'products' ? 'selected' : ''}
          onClick={() => setTab('products')}
        >
          Products
        </button>
        <button
          type="button"
          role="tab"
          aria-selected={tab === 'variants'}
          className={tab === 'variants' ? 'selected' : ''}
          onClick={() => setTab('variants')}
        >
          Variants &amp; SKUs
        </button>
        <button
          type="button"
          role="tab"
          aria-selected={tab === 'categories'}
          className={tab === 'categories' ? 'selected' : ''}
          onClick={() => setTab('categories')}
        >
          Categories
        </button>
      </div>

      {tab === 'products' && (
        <ProductsTab
          canManage={canManage}
          categories={categories.value?.items ?? []}
          onBanner={setBanner}
        />
      )}

      {tab === 'variants' && (
        <VariantsTab
          categories={categories.value?.items ?? []}
          units={units.value ?? []}
        />
      )}

      {tab === 'categories' && (
        <CategoriesTab
          canManage={canManage}
          onChanged={() => categories.reload()}
          onBanner={setBanner}
        />
      )}
    </>
  );
}

function ProductsTab({
  canManage,
  categories,
  onBanner,
}: {
  canManage: boolean;
  categories: CategorySummary[];
  onBanner: (msg: string) => void;
}) {
  const token = useContext(AccessContext);
  const [search, setSearch] = useState('');
  const [categoryId, setCategoryId] = useState('');
  const [activeFilter, setActiveFilter] = useState('');
  const [sort, setSort] = useState('name');
  const [page, setPage] = useState(0);
  const [creating, setCreating] = useState(false);
  const [actionError, setActionError] = useState<Error>();

  const products = useResource<Page<ProductSummary>>(
    queryPath(catalogApi + '/products', {
      search,
      categoryId: categoryId || undefined,
      active: activeFilter || undefined,
      sort,
      page,
      size: 10,
    }),
  );

  async function toggleProductActive(p: ProductSummary) {
    setActionError(undefined);
    try {
      const action = p.active ? 'deactivate' : 'activate';
      await request<ProductDetail>(`${catalogApi}/products/${p.id}/${action}`, token, {
        method: 'POST',
      });
      onBanner(`${p.active ? 'Deactivated' : 'Activated'} product ${p.name}.`);
      products.reload();
    } catch (failure) {
      setActionError(failure as Error);
    }
  }

  return (
    <>
      {creating && canManage && (
        <CreateProductPanel
          categories={categories}
          onCreated={(created) => {
            setCreating(false);
            onBanner(`Created product ${created.name}.`);
            products.reload();
          }}
          onCancel={() => setCreating(false)}
        />
      )}

      <section className="panel" aria-labelledby="products-heading">
        <div className="panel-header">
          <div className="panel-title">
            <Boxes size={19} aria-hidden="true" />
            <h2 id="products-heading">Products &amp; materials</h2>
          </div>
          <div className="filters">
            <SearchField
              label="Search products or SKUs"
              value={search}
              onChange={(value) => {
                setSearch(value);
                setPage(0);
              }}
            />
            <select
              aria-label="Filter by category"
              value={categoryId}
              onChange={(e) => {
                setCategoryId(e.target.value);
                setPage(0);
              }}
            >
              <option value="">All categories</option>
              {categories.map((c) => (
                <option key={c.id} value={String(c.id)}>
                  {c.name}
                </option>
              ))}
            </select>
            <select
              aria-label="Filter product status"
              value={activeFilter}
              onChange={(e) => {
                setActiveFilter(e.target.value);
                setPage(0);
              }}
            >
              <option value="">All statuses</option>
              <option value="true">Active only</option>
              <option value="false">Inactive only</option>
            </select>
            <select
              aria-label="Sort products"
              value={sort}
              onChange={(e) => {
                setSort(e.target.value);
                setPage(0);
              }}
            >
              <option value="name">Name (A–Z)</option>
              <option value="name_desc">Name (Z–A)</option>
              <option value="category">Category</option>
              <option value="newest">Newest</option>
            </select>
            {canManage && (
              <button type="button" className="button primary" onClick={() => setCreating((v) => !v)}>
                <Plus size={17} aria-hidden="true" />
                {creating ? 'Close' : 'Add product'}
              </button>
            )}
          </div>
        </div>

        {actionError && <Feedback error={actionError} />}
        {products.loading && <Loading>Loading catalogue products…</Loading>}
        {products.error && <Feedback error={products.error} retry={products.reload} />}
        {products.value && (
          <>
            {products.value.items.length ? (
              <Table label="Products" headers={['Product', 'Category', 'SKUs / Variants', 'Status', 'Action']}>
                {products.value.items.map((p) => (
                  <tr key={p.id}>
                    <td>
                      <Link className="cell-link" to={'/catalog/products/' + p.id}>
                        {p.name}
                      </Link>
                      {p.brand && <small>Brand: {p.brand}</small>}
                      {p.description && <small>{p.description}</small>}
                    </td>
                    <td>{p.categoryName}</td>
                    <td>
                      <strong>{p.variantCount} variant(s)</strong>
                      <small className="mono">{p.skus.length ? p.skus.join(', ') : 'No SKUs yet'}</small>
                    </td>
                    <td>
                      <Status active={p.active} />
                    </td>
                    <td>
                      <div className="actions">
                        <Link className="button" to={'/catalog/products/' + p.id}>
                          Details
                        </Link>
                        {canManage && p.lifecycleToggleSupported && (
                          <button
                            type="button"
                            className="button"
                            onClick={() => void toggleProductActive(p)}
                          >
                            {p.active ? 'Deactivate' : 'Activate'}
                          </button>
                        )}
                        {canManage && p.variantCount === 0 && (
                          <button
                            type="button"
                            className="button danger"
                            onClick={() => void deleteUnreferenced(catalogApi + '/products/' + p.id, token, () => {
                              onBanner(`Deleted product ${p.name}.`);
                              products.reload();
                            }, setActionError)}
                          >
                            <Trash2 size={15} aria-hidden="true" />
                            Delete
                          </button>
                        )}
                      </div>
                    </td>
                  </tr>
                ))}
              </Table>
            ) : (
              <Empty>
                {search || categoryId || activeFilter
                  ? 'No products match these filters.'
                  : 'No products in the catalogue yet.'}
              </Empty>
            )}
            <Pagination data={products.value} onPage={setPage} />
          </>
        )}
      </section>
    </>
  );
}

async function deleteUnreferenced(
  path: string,
  token: string,
  onDone: () => void,
  onError: (err: Error) => void,
) {
  onError(undefined as unknown as Error);
  try {
    const response = await fetch(path, {
      method: 'DELETE',
      headers: { Authorization: 'Bearer ' + token },
    });
    if (!response.ok) {
      const problem = await response.json().catch(() => ({}));
      throw new ApiError(response.status, problem.detail ?? 'Could not delete record.');
    }
    onDone();
  } catch (failure) {
    onError(failure as Error);
  }
}

function CreateProductPanel({
  categories,
  onCreated,
  onCancel,
}: {
  categories: CategorySummary[];
  onCreated: (product: ProductDetail) => void;
  onCancel: () => void;
}) {
  const token = useContext(AccessContext);
  const [categoryId, setCategoryId] = useState(categories[0] ? String(categories[0].id) : '');
  const [name, setName] = useState('');
  const [brand, setBrand] = useState('');
  const [description, setDescription] = useState('');
  const [error, setError] = useState<Error>();
  const [saving, setSaving] = useState(false);

  const fieldErrors = error instanceof ApiError ? error.fields : {};

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setError(undefined);
    setSaving(true);
    try {
      const created = await request<ProductDetail>(catalogApi + '/products', token, {
        method: 'POST',
        body: JSON.stringify({
          categoryId: Number(categoryId),
          name: name.trim(),
          brand: brand.trim() || null,
          description: description.trim() || null,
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
    <section className="panel form-panel" aria-labelledby="create-product-heading">
      <div className="panel-header">
        <div className="panel-title">
          <Plus size={18} aria-hidden="true" />
          <h2 id="create-product-heading">Create product</h2>
        </div>
      </div>
      {error && <Feedback error={error} />}
      {!categories.length ? (
        <p className="muted">Create at least one category in the Categories tab before adding a product.</p>
      ) : (
        <form className="form-layout" onSubmit={submit}>
          <div className="form-grid">
            <label className="field">
              <span>Category *</span>
              <select value={categoryId} onChange={(e) => setCategoryId(e.target.value)} required>
                <option value="">Select category</option>
                {categories.map((c) => (
                  <option key={c.id} value={String(c.id)}>
                    {c.name}
                  </option>
                ))}
              </select>
              {fieldErrors.categoryId && <small className="field-error">{fieldErrors.categoryId}</small>}
            </label>
            <label className="field">
              <span>Product name *</span>
              <input value={name} onChange={(e) => setName(e.target.value)} required maxLength={160} />
              {fieldErrors.name && <small className="field-error">{fieldErrors.name}</small>}
            </label>
            <label className="field">
              <span>Brand</span>
              <input value={brand} onChange={(e) => setBrand(e.target.value)} maxLength={120} />
              {fieldErrors.brand && <small className="field-error">{fieldErrors.brand}</small>}
            </label>
            <label className="field full">
              <span>Description</span>
              <textarea value={description} onChange={(e) => setDescription(e.target.value)} maxLength={4000} rows={3} />
              {fieldErrors.description && <small className="field-error">{fieldErrors.description}</small>}
            </label>
          </div>
          <div className="actions end">
            <button type="button" className="button" onClick={onCancel}>
              Cancel
            </button>
            <button type="submit" className="button primary" disabled={saving}>
              {saving ? 'Creating…' : 'Create product'}
            </button>
          </div>
        </form>
      )}
    </section>
  );
}

function VariantsTab({
  categories,
  units,
}: {
  categories: CategorySummary[];
  units: UnitDefinition[];
}) {
  const [search, setSearch] = useState('');
  const [categoryId, setCategoryId] = useState('');
  const [unit, setUnit] = useState('');
  const [family, setFamily] = useState('');
  const [activeFilter, setActiveFilter] = useState('');
  const [page, setPage] = useState(0);

  const variants = useResource<Page<VariantSummary>>(
    queryPath(catalogApi + '/variants', {
      search,
      categoryId: categoryId || undefined,
      unit: unit || undefined,
      family: family || undefined,
      active: activeFilter || undefined,
      page,
      size: 12,
    }),
  );

  return (
    <section className="panel" aria-labelledby="variants-explorer-heading">
      <div className="panel-header">
        <div className="panel-title">
          <Layers size={19} aria-hidden="true" />
          <h2 id="variants-explorer-heading">SKU &amp; variant directory</h2>
        </div>
        <div className="filters">
          <SearchField
            label="Search SKU, product, manufacturer"
            value={search}
            onChange={(value) => {
              setSearch(value);
              setPage(0);
            }}
          />
          <select
            aria-label="Variant category filter"
            value={categoryId}
            onChange={(e) => {
              setCategoryId(e.target.value);
              setPage(0);
            }}
          >
            <option value="">All categories</option>
            {categories.map((c) => (
              <option key={c.id} value={String(c.id)}>
                {c.name}
              </option>
            ))}
          </select>
          <select
            aria-label="Filter by unit"
            value={unit}
            onChange={(e) => {
              setUnit(e.target.value);
              setPage(0);
            }}
          >
            <option value="">All units</option>
            {units.map((u) => (
              <option key={u.code} value={u.code}>
                {u.code} ({u.name})
              </option>
            ))}
          </select>
          <select
            aria-label="Filter by technical family"
            value={family}
            onChange={(e) => {
              setFamily(e.target.value);
              setPage(0);
            }}
          >
            <option value="">All families</option>
            <option value="PV_MODULE">PV Module</option>
            <option value="INVERTER">Inverter</option>
            <option value="DC_CABLE">DC Cable</option>
          </select>
          <select
            aria-label="Filter variant status"
            value={activeFilter}
            onChange={(e) => {
              setActiveFilter(e.target.value);
              setPage(0);
            }}
          >
            <option value="">All statuses</option>
            <option value="true">Active only</option>
            <option value="false">Inactive only</option>
          </select>
        </div>
      </div>

      {variants.loading && <Loading>Loading variants…</Loading>}
      {variants.error && <Feedback error={variants.error} retry={variants.reload} />}
      {variants.value && (
        <>
          {variants.value.items.length ? (
            <Table label="Variants" headers={['SKU & ID', 'Product & Category', 'Unit', 'Profiles', 'References', 'Status']}>
              {variants.value.items.map((v) => (
                <tr key={v.id}>
                  <td>
                    <Link className="cell-link mono" to={'/catalog/products/' + v.productId}>
                      {v.sku}
                    </Link>
                    <small>Variant #{v.id}</small>
                  </td>
                  <td>
                    <Link className="cell-link" to={'/catalog/products/' + v.productId}>
                      {v.productName}
                    </Link>
                    <small>{v.categoryName}</small>
                  </td>
                  <td>{v.inventoryUnit}</td>
                  <td>
                    <small>
                      {v.hasTechnicalProfile ? 'Technical ' : ''}
                      {v.hasBomProfile ? 'BOM ' : ''}
                      {!v.hasTechnicalProfile && !v.hasBomProfile ? 'Basic' : ''}
                    </small>
                  </td>
                  <td>{v.referencedByOperations ? 'In M3 / inventory use' : 'Unreferenced'}</td>
                  <td>
                    <Status active={v.active} />
                  </td>
                </tr>
              ))}
            </Table>
          ) : (
            <Empty>No variants match these filters.</Empty>
          )}
          <Pagination data={variants.value} onPage={setPage} />
        </>
      )}
    </section>
  );
}

function CategoriesTab({
  canManage,
  onChanged,
  onBanner,
}: {
  canManage: boolean;
  onChanged: () => void;
  onBanner: (msg: string) => void;
}) {
  const token = useContext(AccessContext);
  const [search, setSearch] = useState('');
  const [activeFilter, setActiveFilter] = useState('');
  const [page, setPage] = useState(0);
  const [newName, setNewName] = useState('');
  const [editingId, setEditingId] = useState<number | null>(null);
  const [editingName, setEditingName] = useState('');
  const [error, setError] = useState<Error>();
  const [saving, setSaving] = useState(false);

  const list = useResource<Page<CategorySummary>>(
    queryPath(catalogApi + '/categories', { search, active: activeFilter || undefined, page, size: 15 }),
  );

  async function toggleCategoryActive(c: CategorySummary) {
    setError(undefined);
    setSaving(true);
    try {
      const action = c.active ? 'deactivate' : 'activate';
      await request<CategorySummary>(`${catalogApi}/categories/${c.id}/${action}`, token, {
        method: 'POST',
      });
      onBanner(`${c.active ? 'Deactivated' : 'Activated'} category ${c.name}.`);
      list.reload();
      onChanged();
    } catch (failure) {
      setError(failure as Error);
    } finally {
      setSaving(false);
    }
  }

  async function createCategory(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setError(undefined);
    setSaving(true);
    try {
      const created = await request<CategorySummary>(catalogApi + '/categories', token, {
        method: 'POST',
        body: JSON.stringify({ name: newName.trim() }),
      });
      setNewName('');
      onBanner(`Created category ${created.name}.`);
      list.reload();
      onChanged();
    } catch (failure) {
      setError(failure as Error);
    } finally {
      setSaving(false);
    }
  }

  async function saveCategory(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (editingId === null) return;
    setError(undefined);
    setSaving(true);
    try {
      const updated = await request<CategorySummary>(catalogApi + '/categories/' + editingId, token, {
        method: 'PUT',
        body: JSON.stringify({ name: editingName.trim() }),
      });
      setEditingId(null);
      onBanner(`Updated category ${updated.name}.`);
      list.reload();
      onChanged();
    } catch (failure) {
      setError(failure as Error);
    } finally {
      setSaving(false);
    }
  }

  return (
    <section className="panel" aria-labelledby="categories-heading">
      <div className="panel-header">
        <div className="panel-title">
          <FolderTree size={19} aria-hidden="true" />
          <h2 id="categories-heading">Categories</h2>
        </div>
        <div className="filters">
          <SearchField
            label="Search categories"
            value={search}
            onChange={(value) => {
              setSearch(value);
              setPage(0);
            }}
          />
          <select
            aria-label="Filter category status"
            value={activeFilter}
            onChange={(e) => {
              setActiveFilter(e.target.value);
              setPage(0);
            }}
          >
            <option value="">All statuses</option>
            <option value="true">Active only</option>
            <option value="false">Inactive only</option>
          </select>
        </div>
      </div>

      <p className="muted section-note">
        Categories referenced by products cannot be deleted. Soft deactivation cascades to the category&apos;s products and SKU variants while preserving historical records.
      </p>

      {error && <Feedback error={error} />}

      {canManage && (
        <form className="inline-create" onSubmit={createCategory}>
          <label className="field">
            <span>New category name</span>
            <input
              value={newName}
              onChange={(e) => setNewName(e.target.value)}
              placeholder="e.g. Mounting structures"
              required
              maxLength={120}
            />
          </label>
          <button type="submit" className="button primary" disabled={saving}>
            <Tags size={16} aria-hidden="true" />
            Add category
          </button>
        </form>
      )}

      {editingId !== null && canManage && (
        <form className="inline-create" onSubmit={saveCategory}>
          <label className="field">
            <span>Rename category #{editingId}</span>
            <input value={editingName} onChange={(e) => setEditingName(e.target.value)} required maxLength={120} />
          </label>
          <div className="actions">
            <button type="submit" className="button primary" disabled={saving}>
              Save name
            </button>
            <button type="button" className="button" onClick={() => setEditingId(null)}>
              Cancel
            </button>
          </div>
        </form>
      )}

      {list.loading && <Loading>Loading categories…</Loading>}
      {list.error && <Feedback error={list.error} retry={list.reload} />}
      {list.value && (
        <>
          {list.value.items.length ? (
            <Table label="Categories" headers={['Category', 'Products', 'Status', 'Action']}>
              {list.value.items.map((c) => (
                <tr key={c.id}>
                  <td>
                    <strong>{c.name}</strong>
                    <small>Category #{c.id}</small>
                  </td>
                  <td>{c.productCount}</td>
                  <td>
                    <Status active={c.active} />
                  </td>
                  <td>
                    {canManage && (
                      <div className="actions">
                        <button
                          type="button"
                          className="button"
                          onClick={() => {
                            setEditingId(c.id);
                            setEditingName(c.name);
                          }}
                        >
                          Rename
                        </button>
                        {c.lifecycleToggleSupported && (
                          <button
                            type="button"
                            className="button"
                            disabled={saving}
                            onClick={() => void toggleCategoryActive(c)}
                          >
                            {c.active ? 'Deactivate' : 'Activate'}
                          </button>
                        )}
                        {c.productCount === 0 && (
                          <button
                            type="button"
                            className="button danger"
                            onClick={() =>
                              void deleteUnreferenced(
                                catalogApi + '/categories/' + c.id,
                                token,
                                () => {
                                  onBanner(`Deleted category ${c.name}.`);
                                  list.reload();
                                  onChanged();
                                },
                                setError,
                              )
                            }
                          >
                            Delete
                          </button>
                        )}
                      </div>
                    )}
                  </td>
                </tr>
              ))}
            </Table>
          ) : (
            <Empty>No categories found.</Empty>
          )}
          <Pagination data={list.value} onPage={setPage} />
        </>
      )}
    </section>
  );
}
