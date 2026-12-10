import { useContext, useState, type FormEvent } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { AccessContext, ApiError, type Page, quantity, queryPath, request, timestamp, useResource } from '../warehouse/api';
import { BackLink, Empty, Feedback, Loading, PageHeading, Pagination, SearchField, Table } from '../warehouse/ui';

const base = '/api/projects';
const statuses = {
  PLANNING: 'Planning', MATERIAL_PROCUREMENT: 'Material procurement', MATERIAL_READY: 'Material ready',
  IN_PROGRESS: 'In progress', ON_HOLD: 'On hold', COMPLETED: 'Completed', CANCELLED: 'Cancelled',
};
type Status = keyof typeof statuses;
type Project = {
  id: number; version: number; code: string; name: string; site: string; managerSubject: string; managerName: string;
  customerRef: string | null; customerName: string | null; capacity: number; capacityUnit: 'KW' | 'MW';
  startDate: string; deadline: string; status: Status;
};
type Overview = { total: number; active: number; completed: number; pendingAllocations: number; readiness: { ready: number; shortages: number; percent: number | null }; canManage: boolean; canCreate: boolean;
  upcoming: { id: number; name: string; deadline: string }[] };
type Activity = { id: number; actor: string; detail: string; occurredAt: string };
const capacityLabel = (unit: Project['capacityUnit']) => unit === 'KW' ? 'kW' : 'MW';

export function ProjectDirectory() {
  const [search, setSearch] = useState('');
  const [status, setStatus] = useState('');
  const [page, setPage] = useState(0);
  const overview = useResource<Overview>(base + '/overview');
  const rows = useResource<Page<Project>>(queryPath(base, { search, status, page }));
  return <>
    <PageHeading title="Projects" action={overview.value?.canCreate && <Link className="button primary" to="/projects/new">New project</Link>} />
    {overview.loading && <Loading />}
    {overview.error && <Feedback error={overview.error} retry={overview.reload} />}
    {overview.value && <>
      <section className="metrics" aria-label="Project summary">
        {[['Total projects', overview.value.total], ['Active projects', overview.value.active], ['Completed projects', overview.value.completed], ['Pending allocations', overview.value.pendingAllocations],
          ['Material-ready projects', overview.value.readiness.ready],
          ['Projects with shortages', overview.value.readiness.shortages],
          ['Average material readiness', overview.value.readiness.percent === null ? '—' : quantity(overview.value.readiness.percent) + '%']]
          .map(([label, value]) => <div className="metric" key={label}><h2 className="metric-label">{label}</h2><div className="metric-value">{value}</div></div>)}
      </section>
      <section className="panel"><div className="panel-header"><h2>Upcoming deadlines · 30 days</h2></div>
        {overview.value.upcoming.length ? <Table headers={['Project', 'Deadline']} label="Upcoming deadlines">
          {overview.value.upcoming.map((p) => <tr key={p.id}><td><Link className="cell-link" to={'/projects/' + p.id}>{p.name}</Link></td><td>{p.deadline}</td></tr>)}
        </Table> : <Empty>No project deadlines in the next 30 days.</Empty>}
      </section>
    </>}
    <section className="panel"><div className="panel-header"><h2>Project directory</h2><div className="filters">
      <SearchField label="Search projects" value={search} onChange={(v) => { setSearch(v); setPage(0); }} />
      <select aria-label="Filter project status" value={status} onChange={(e) => { setStatus(e.target.value); setPage(0); }}>
        <option value="">All statuses</option>{Object.entries(statuses).map(([key, value]) => <option key={key} value={key}>{value}</option>)}
      </select></div></div>
      {rows.loading && <Loading />}
      {rows.error && <Feedback error={rows.error} retry={rows.reload} />}
      {rows.value && <>{rows.value.items.length ? <Table headers={['Project', 'Site', 'Manager', 'Capacity', 'Deadline', 'Status']} label="Project directory">
        {rows.value.items.map((p) => <tr key={p.id}><td><Link className="cell-link" to={'/projects/' + p.id}>{p.name}</Link><small>{p.code}</small></td>
          <td>{p.site}</td><td>{p.managerName}</td><td>{quantity(p.capacity)} {capacityLabel(p.capacityUnit)}</td><td>{p.deadline}</td><td>{statuses[p.status]}</td></tr>)}
      </Table> : <Empty>No projects match this view.</Empty>}<Pagination data={rows.value} onPage={setPage} /></>}
    </section>
  </>;
}

export function ProjectRoute({ mode }: { mode: 'detail' | 'create' | 'edit' }) {
  const { id } = useParams();
  const access = useResource<Overview>(base + '/overview');
  const project = useResource<Project>(mode === 'create' ? null : base + '/' + id);
  if (access.error) return <Feedback error={access.error} retry={access.reload} />;
  if (project.error) return <Feedback error={project.error} retry={project.reload} />;
  if (!access.value || (mode !== 'create' && !project.value)) return <Loading />;
  if (mode === 'detail' && project.value) return <ProjectDetail key={id} project={project.value} canManage={access.value.canManage} />;
  if (!(mode === 'create' ? access.value.canCreate : access.value.canManage)) return <Feedback error={new Error('Your account cannot perform this project action.')} />;
  return <ProjectForm key={mode + id} project={mode === 'edit' ? project.value : undefined} />;
}

function ProjectDetail({ project: p, canManage }: { project: Project; canManage: boolean }) {
  const [page, setPage] = useState(0);
  const history = useResource<Page<Activity>>(queryPath(base + '/' + p.id + '/activity', { page }));
  const fields = [
    ['Project status', statuses[p.status]], ['Site', p.site], ['Manager', p.managerName], ['Manager user ID', p.managerSubject],
    ['Customer', p.customerName ?? 'Unassigned'], ['Installation capacity', quantity(p.capacity) + ' ' + capacityLabel(p.capacityUnit)],
    ['Start date', p.startDate], ['Deadline', p.deadline],
  ];
  return <><BackLink to="/projects">Projects</BackLink>
    <PageHeading title={p.name} description={p.code} action={<div className="actions">
      <Link className="button" to={'/projects/' + p.id + '/readiness'}>Material readiness</Link>
      <Link className="button" to={'/projects/' + p.id + '/bom'}>Bill of materials</Link>
      <Link className="button" to={'/projects/' + p.id + '/reservations'}>Stock reservations</Link>
      <Link className="button" to={'/projects/' + p.id + '/allocations'}>Material allocations</Link>
      <Link className="button" to={'/projects/' + p.id + '/dispatches'}>Dispatches</Link>
      {canManage && <Link className="button" to={'/projects/' + p.id + '/edit'}>Edit project</Link>}
    </div>} />
    <section className="panel info-panel"><h2>Project overview</h2><dl className="site-fields">
      {fields.map(([label,value]) => <div key={label}><dt>{label}</dt><dd>{value}</dd></div>)}
    </dl></section>
    <section className="panel"><div className="panel-header"><h2>Project activity</h2></div>
      {history.error && <Feedback error={history.error} retry={history.reload} />}
      {history.loading && <Loading />}
      {history.value && <><Table headers={['Date', 'Change', 'Actor']} label="Project activity">{history.value.items.map((a) =>
        <tr key={a.id}><td>{timestamp(a.occurredAt)}</td><td>{a.detail}</td><td>{a.actor}</td></tr>)}</Table>
        <Pagination data={history.value} onPage={setPage} /></>}
    </section></>;
}

const textFields = [
  ['code','Project code',24], ['name','Project name',160], ['site','Installation site',240],
  ['managerName','Manager display name',120], ['managerSubject','Manager user ID',160],
] as const;

function ProjectForm({ project }: { project?: Project }) {
  const customers = useResource<{id:string; name:string}[]>(base + '/customers');
  const readiness = useResource<{summary: {status: string}}>(project ? base + '/' + project.id + '/readiness?size=1' : null);
  const token = useContext(AccessContext);
  const navigate = useNavigate();
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<Error>();
  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = new FormData(event.currentTarget);
    setSaving(true);
    setError(undefined);
    try {
      const payload: Record<string, unknown> = {
        ...Object.fromEntries(form),
        capacity: Number(form.get('capacity')),
        version: project?.version,
      };
      if (!project) {
        for (const key of ['managerName', 'managerSubject'] as const) {
          if (typeof payload[key] === 'string' && !payload[key].trim()) {
            delete payload[key];
          }
        }
      }
      const result = await request<Project>(project ? base + '/' + project.id : base, token, {
        method: project ? 'PUT' : 'POST',
        body: JSON.stringify(payload),
      });
      navigate('/projects/' + result.id);
    } catch (failure) { setError(failure as Error); }
    finally { setSaving(false); }
  }
  const back = project ? '/projects/' + project.id : '/projects';
  const options = new Map((customers.value ?? []).map((c) => [c.id,c.name]));
  if (project?.customerRef) options.set(project.customerRef, project.customerName ?? project.customerRef);
  return <><BackLink to={back}>{project ? 'Project details' : 'Projects'}</BackLink>
    <PageHeading title={project ? 'Edit project' : 'New project'} />
    <form className="form-layout" onSubmit={save}>
      {error && <Feedback error={error} />}
      {error instanceof ApiError && Object.entries(error.fields).map(([field,message]) => <p className="field-error" key={field}>{field} {message}</p>)}
      {customers.error && <Feedback error={customers.error} retry={customers.reload} />}
      <fieldset className="panel form-panel"><legend>Project details</legend><div className="form-grid">
        {textFields.map(([key,label,max]) => <label className="field" key={key}><span>{label}</span>
          <input name={key} required={!!project || (key !== 'managerName' && key !== 'managerSubject')}
            maxLength={max} defaultValue={project?.[key]} /></label>)}
        <label className="field"><span>Customer</span><select name="customerRef" defaultValue={project?.customerRef ?? ''}>
          <option value="">Unassigned</option>{Array.from(options, ([id,name]) => <option value={id} key={id}>{name}</option>)}
        </select></label>
        <label className="field"><span>Installation capacity</span><input type="number" name="capacity" min="0.001" step="0.001" max="99999999999.999" required defaultValue={project?.capacity} /></label>
        <label className="field"><span>Capacity unit</span><select name="capacityUnit" defaultValue={project?.capacityUnit ?? 'KW'}>
          <option value="KW">kW</option><option value="MW">MW</option></select></label>
        <label className="field"><span>Start date</span><input required type="date" name="startDate" defaultValue={project?.startDate} /></label>
        <label className="field"><span>Deadline</span><input required type="date" name="deadline" defaultValue={project?.deadline} /></label>
        <label className="field"><span>Project status</span><select name="status" defaultValue={project?.status ?? 'PLANNING'}>
          {Object.entries(statuses).filter(([key]) => key !== 'MATERIAL_READY' || project?.status === key || readiness.value?.summary.status === 'READY')
            .map(([key,label]) => <option key={key} value={key}>{label}</option>)}
        </select></label>
      </div></fieldset>
      <div className="actions end"><Link className="button" to={back}>Cancel</Link><button className="button primary" disabled={saving}>{saving ? 'Saving…' : 'Save project'}</button></div>
    </form></>;
}
