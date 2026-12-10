import { useContext, useState, type FormEvent } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { useAuth } from '../auth/api';
import { AccessContext, ApiError, type Warehouse, request, useResource, warehouseApi } from './api';
import { BackLink, Feedback, Loading, PageHeading } from './ui';

const fields = [
  { name: 'code', label: 'Warehouse code', required: true, max: 24, pattern: '[A-Za-z0-9][A-Za-z0-9_\\-]{0,23}' },
  { name: 'name', label: 'Warehouse name', required: true, max: 120 },
  { name: 'address', label: 'Street address', required: true, max: 240, wide: true },
  { name: 'city', label: 'City', required: true, max: 80 },
  { name: 'region', label: 'State or region', required: true, max: 80 },
  { name: 'postalCode', label: 'Postal code', required: true, max: 20 },
  { name: 'country', label: 'Country', required: true, max: 80 },
  { name: 'contactName', label: 'Contact name', max: 120 },
  { name: 'contactEmail', label: 'Contact email', max: 160, type: 'email' },
  { name: 'contactPhone', label: 'Contact phone', max: 32, type: 'tel' },
  { name: 'managerName', label: 'Manager display name', max: 120 },
  { name: 'managerSubject', label: 'Manager user ID', max: 160 },
] as const;

type Field = typeof fields[number];

export function EditWarehouse({ canManage }: { canManage: boolean }) {
  const { id } = useParams();
  const warehouse = useResource<Warehouse>(canManage ? warehouseApi + '/' + id : null);
  if (!canManage) return <Feedback error={new Error('You do not have permission to edit warehouses.')} />;
  if (warehouse.error) return <Feedback error={warehouse.error} retry={warehouse.reload} />;
  if (!warehouse.value) return <Loading>Loading warehouse…</Loading>;
  return <WarehouseForm key={warehouse.value.id} warehouse={warehouse.value} />;
}

export default function WarehouseForm({ warehouse }: { warehouse?: Warehouse }) {
  const [unit, setUnit] = useState(warehouse?.capacityUnit ?? '');
  const [error, setError] = useState<Error>();
  const [saving, setSaving] = useState(false);
  const auth = useAuth();
  const token = useContext(AccessContext);
  const navigate = useNavigate();
  const back = warehouse ? '/warehouses/' + warehouse.id : '/warehouses';
  const fieldErrors = error instanceof ApiError ? error.fields : {};

  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const data = new FormData(event.currentTarget);
    const text = (name: string) => String(data.get(name) ?? '').trim();
    const decimal = (name: string) => text(name) ? Number(text(name)) : null;
    const input = Object.fromEntries(fields.map((field) => [field.name, text(field.name)]));
    setError(undefined);
    setSaving(true);
    try {
      const saved = await request<Warehouse>(warehouseApi + (warehouse ? '/' + warehouse.id : ''), token, {
        method: warehouse ? 'PUT' : 'POST',
        body: JSON.stringify({ ...input, version: warehouse?.version, capacityUnit: unit || null,
          capacity: decimal('capacity'), usedCapacity: decimal('usedCapacity') }),
      });
      if (!warehouse && auth.profile?.source === 'local' && auth.refreshSession) {
        await auth.refreshSession();
      }
      navigate('/warehouses/' + saved.id, { state: { notice: warehouse ? 'Warehouse details saved.' : 'Warehouse created.' } });
    } catch (failure) {
      setError(failure as Error);
    } finally {
      setSaving(false);
    }
  }

  function fieldInput(field: Field) {
    const message = fieldErrors[field.name];
    return <label key={field.name} className={'wide' in field ? 'field full' : 'field'}>
      <span>{field.label}{'required' in field && <span aria-hidden="true"> *</span>}</span>
      <input name={field.name} defaultValue={warehouse?.[field.name] ?? ''}
        type={'type' in field ? field.type : 'text'} required={'required' in field}
        maxLength={field.max} pattern={'pattern' in field ? field.pattern : undefined}
        aria-invalid={!!message} aria-describedby={message ? field.name + '-error' : undefined} />
      {message && <small id={field.name + '-error'} className="field-error">{message}</small>}
    </label>;
  }

  return <>
    <BackLink to={back}>{warehouse ? 'Warehouse details' : 'Warehouse overview'}</BackLink>
    <PageHeading title={warehouse ? 'Edit warehouse' : 'Add warehouse'} />
    <form className="form-layout" onSubmit={save}>
      {error && <Feedback error={error} />}
      <fieldset className="panel form-panel">
        <legend>Site information</legend><div className="form-grid">{fields.slice(0, 7).map(fieldInput)}</div>
      </fieldset>
      <fieldset className="panel form-panel">
        <legend>Contact and manager</legend>
        <div className="form-grid">{fields.slice(7).map(fieldInput)}</div>
      </fieldset>
      <fieldset className="panel form-panel">
        <legend>Storage capacity</legend>
        <div className="form-grid">
          <label className="field"><span>Measurement unit</span>
            <select name="capacityUnit" value={unit} onChange={(event) => setUnit(event.target.value as typeof unit)}>
              <option value="">Unconfigured</option>
              <option value="PALLET_POSITIONS">Pallet positions</option>
              <option value="SQUARE_METRES">Square metres (m²)</option>
              <option value="CUBIC_METRES">Cubic metres (m³)</option>
            </select>
          </label>
          <label className="field"><span>Total capacity</span>
            <input type="number" name="capacity" disabled={!unit} required={!!unit}
              defaultValue={warehouse?.capacity ?? ''} min={unit === 'PALLET_POSITIONS' ? 1 : 0.001}
              step={unit === 'PALLET_POSITIONS' ? 1 : 0.001} max={99999999999.999} />
            {fieldErrors.capacity && <small className="field-error">{fieldErrors.capacity}</small>}
          </label>
          <label className="field"><span>Capacity in use</span>
            <input type="number" name="usedCapacity" disabled={!unit} required={!!unit}
              defaultValue={warehouse?.usedCapacity ?? ''} min={0} step={unit === 'PALLET_POSITIONS' ? 1 : 0.001}
              max={99999999999.999} />
            {fieldErrors.usedCapacity && <small className="field-error">{fieldErrors.usedCapacity}</small>}
          </label>
        </div>
      </fieldset>
      <div className="actions end">
        <Link className="button" to={back}>Cancel</Link>
        <button className="button primary" disabled={saving}>{saving ? 'Saving…' : warehouse ? 'Save changes' : 'Create warehouse'}</button>
      </div>
    </form>
  </>;
}
