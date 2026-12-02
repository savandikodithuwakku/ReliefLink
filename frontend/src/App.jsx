import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { api, jsonBody } from './api.js';
import { eventKey } from './eventKey.js';

const EMPTY_STATE = { incidents: [], teams: [], supplies: [], inventory: [] };
const NAV_ITEMS = [
  { id: 'overview', label: 'Overview', icon: '◫', roles: ['RESIDENT', 'RESCUE_TEAM', 'COORDINATOR', 'RELIEF_CENTER'] },
  { id: 'resident', label: 'Resident services', icon: '⌂', roles: ['RESIDENT'] },
  { id: 'coordinator', label: 'Incident management', icon: '◎', roles: ['COORDINATOR'] },
  { id: 'rescue', label: 'Rescue assignments', icon: '✳', roles: ['RESCUE_TEAM'] },
  { id: 'center', label: 'Inventory & delivery', icon: '▦', roles: ['RELIEF_CENTER'] },
  { id: 'live', label: 'Live operations', icon: '⌁', roles: ['RESIDENT', 'RESCUE_TEAM', 'COORDINATOR', 'RELIEF_CENTER'] },
];
const DEMO_ACCOUNTS = [
  { role: 'Resident', username: 'resident', password: 'resident123', description: 'Report incidents and request supplies' },
  { role: 'Rescue team', username: 'rescue', password: 'team123', description: 'Accept assignments and report progress' },
  { role: 'Coordinator', username: 'coordinator', password: 'relief123', description: 'Triage incidents and approve requests' },
  { role: 'Relief center', username: 'center', password: 'center123', description: 'Manage stock and fulfill deliveries' },
];
const SESSION_STORAGE_KEY = 'relieflink.session';

export default function App() {
  const [page, setPage] = useState('overview');
  const [state, setState] = useState(EMPTY_STATE);
  const [connected, setConnected] = useState(false);
  const [activity, setActivity] = useState([]);
  const [session, setSession] = useState(null);
  const [authLoading, setAuthLoading] = useState(true);
  const [toast, setToast] = useState(null);
  const seenEvents = useRef(new Set());

  const handleRequestError = useCallback((error) => {
    if (error.status === 401) {
      sessionStorage.removeItem(SESSION_STORAGE_KEY);
      setSession(null);
      setPage('overview');
      setToast({ message: 'Your session expired. Please sign in again.', type: 'error' });
      return;
    }
    setToast({ message: error.message, type: 'error' });
  }, []);

  useEffect(() => {
    const saved = sessionStorage.getItem(SESSION_STORAGE_KEY);
    if (!saved) {
      setAuthLoading(false);
      return;
    }

    let restored;
    try {
      restored = JSON.parse(saved);
    } catch (error) {
      sessionStorage.removeItem(SESSION_STORAGE_KEY);
      setToast({ message: 'Saved sign-in data was invalid. Please sign in again.', type: 'error' });
      setAuthLoading(false);
      return;
    }

    if (!restored?.token) {
      sessionStorage.removeItem(SESSION_STORAGE_KEY);
      setAuthLoading(false);
      return;
    }

    api('/auth/me', { token: restored.token })
      .then((profile) => {
        sessionStorage.setItem(SESSION_STORAGE_KEY, JSON.stringify(profile));
        setSession(profile);
      })
      .catch((error) => {
        sessionStorage.removeItem(SESSION_STORAGE_KEY);
        setToast({ message: `Your saved session is no longer valid. ${error.message}`, type: 'error' });
      })
      .finally(() => setAuthLoading(false));
  }, []);

  const refresh = useCallback(async () => {
    if (!session?.token) return;
    try {
      setState(await api('/state', { token: session.token }));
    } catch (error) {
      handleRequestError(error);
    }
  }, [handleRequestError, session?.token]);

  useEffect(() => {
    if (!session?.token) {
      setState(EMPTY_STATE);
      setActivity([]);
      setConnected(false);
      return undefined;
    }

    refresh();
    let stream;
    let retryTimer;
    let disposed = false;
    let apiUnavailable = false;
    const scheduleReconnect = () => {
      if (retryTimer || disposed) return;
      retryTimer = window.setTimeout(() => {
        retryTimer = null;
        connect();
      }, 2000);
    };
    const connect = () => {
      const source = new EventSource(`/api/events?token=${encodeURIComponent(session.token)}`);
      stream = source;
      source.onopen = () => setConnected(true);
      source.onerror = () => {
        setConnected(false);
        source.close();
        if (!apiUnavailable) scheduleReconnect();
      };
      source.addEventListener('relief-event', (message) => {
        const event = JSON.parse(message.data);
        if (event.type === 'SNAPSHOT_START') {
          seenEvents.current.clear();
          setState(EMPTY_STATE);
          setActivity([]);
          return;
        }
        if (event.type === 'SNAPSHOT_END') return;

        const fingerprint = eventKey(event);
        if (seenEvents.current.has(fingerprint)) return;
        seenEvents.current.add(fingerprint);
        if (seenEvents.current.size > 500) seenEvents.current.clear();
        if (!event.snapshot) {
          setActivity((current) => [event, ...current].slice(0, 30));
        }
        const key = {
          incidents: 'incidents',
          teams: 'teams',
          supplies: 'supplies',
          stock: 'inventory',
        }[event.topic];
        if (key && event.id) {
          setState((current) => {
            const items = current[key] || [];
            const index = items.findIndex((item) => item.id === event.id);
            const nextItems = [...items];
            if (index < 0) nextItems.unshift(event);
            else nextItems[index] = { ...nextItems[index], ...event };
            return { ...current, [key]: nextItems };
          });
        }
      });
    };
    const checkApi = async () => {
      try {
        const snapshot = await api('/state', { token: session.token });
        if (disposed) return;
        if (apiUnavailable) {
          apiUnavailable = false;
          seenEvents.current.clear();
          setState(snapshot);
          setActivity([]);
          if (stream) stream.close();
          scheduleReconnect();
        }
      } catch (error) {
        if (disposed) return;
        if (error.status === 401) {
          handleRequestError(error);
          return;
        }
        apiUnavailable = true;
        setConnected(false);
        if (stream) stream.close();
        if (retryTimer) {
          window.clearTimeout(retryTimer);
          retryTimer = null;
        }
      }
    };
    connect();
    const healthTimer = window.setInterval(checkApi, 5000);
    return () => {
      disposed = true;
      window.clearInterval(healthTimer);
      if (retryTimer) window.clearTimeout(retryTimer);
      if (stream) stream.close();
    };
  }, [handleRequestError, refresh, session?.token]);

  useEffect(() => {
    if (!toast) return undefined;
    const timer = window.setTimeout(() => setToast(null), 4200);
    return () => window.clearTimeout(timer);
  }, [toast]);

  const act = useCallback(async (path, { method = 'POST', body, success } = {}) => {
    try {
      const result = await api(path, {
        method,
        body: body === undefined ? undefined : jsonBody(body),
        token: session?.token,
      });
      await refresh();
      setToast({ message: success || result.message || 'Changes saved', type: 'success' });
      return result;
    } catch (error) {
      handleRequestError(error);
      return null;
    }
  }, [handleRequestError, refresh, session?.token]);

  const signIn = useCallback(async (credentials) => {
    try {
      const profile = await api('/auth/login', {
        method: 'POST',
        body: jsonBody(credentials),
      });
      sessionStorage.setItem(SESSION_STORAGE_KEY, JSON.stringify(profile));
      setSession(profile);
      setPage('overview');
      setToast({ message: `Signed in as ${profile.displayName}`, type: 'success' });
      return profile;
    } catch (error) {
      setToast({ message: error.message, type: 'error' });
      return null;
    }
  }, []);

  const signOut = async () => {
    const token = session?.token;
    sessionStorage.removeItem(SESSION_STORAGE_KEY);
    setSession(null);
    setPage('overview');
    try {
      await api('/auth/logout', { method: 'POST', token });
      setToast({ message: 'You have signed out.', type: 'success' });
    } catch (error) {
      setToast({ message: `Signed out on this device, but server sign-out failed: ${error.message}`, type: 'error' });
    }
  };

  const navItems = session ? NAV_ITEMS.filter((item) => item.roles.includes(session.role)) : [];
  useEffect(() => {
    if (session && !navItems.some((item) => item.id === page)) setPage('overview');
  }, [page, session?.role]);

  if (authLoading) {
    return <main className="auth-loading" aria-live="polite">Checking your ReliefLink session…</main>;
  }
  if (!session) {
    return <LoginPage onSignIn={signIn} toast={toast} dismissToast={() => setToast(null)} />;
  }

  const selectedPage = navItems.find((item) => item.id === page) || navItems[0];
  const pageProps = { state, act, activity, connected, session, signOut, setPage };

  return (
    <div className="app-shell">
      <aside className="sidebar">
        <div className="brand">
          <div className="brand-mark">R</div>
          <div>
            <div className="brand-name">ReliefLink</div>
            <div className="brand-caption">RESPONSE NETWORK</div>
          </div>
        </div>
        <div className="workspace-label">WORKSPACE</div>
        <nav className="side-nav" aria-label="Main navigation">
          {navItems.map((item) => (
            <button
              className={`nav-item ${page === item.id ? 'active' : ''}`}
              key={item.id}
              onClick={() => setPage(item.id)}
            >
              <span className="nav-icon">{item.icon}</span>
              <span>{item.label}</span>
              {item.id === 'live' && <span className={`nav-live-dot ${connected ? 'online' : ''}`} />}
            </button>
          ))}
        </nav>
        <div className="sidebar-bottom">
          <div className="simulation-note">
            <span className="note-icon">i</span>
            <div>
              <strong>Simulation only</strong>
              <p>Not for real emergency response.</p>
            </div>
          </div>
          <div className="profile-chip">
            <div className="profile-avatar">RL</div>
            <div className="profile-copy">
              <strong>{session.displayName}</strong>
              <span>{roleLabel(session.role)}</span>
            </div>
            <button className="signout-button" onClick={signOut} title="Sign out" aria-label="Sign out">↗</button>
          </div>
        </div>
      </aside>

      <main className="main-area">
        <header className="topbar">
          <div className="breadcrumb"><span>ReliefLink</span><span className="crumb-slash">/</span><strong>{selectedPage?.label}</strong></div>
          <div className="topbar-right">
            <span className={`connection-pill ${connected ? 'connected' : ''}`}>
              <i /> {connected ? 'Live connection' : 'Reconnecting'}
            </span>
            <span className="environment-pill">DEMO ENVIRONMENT</span>
            <button className="button topbar-signout" onClick={signOut}>Sign out</button>
          </div>
        </header>
        <div className="page-content">
          {page === 'overview' && <Overview {...pageProps} />}
          {page === 'resident' && <ResidentPage {...pageProps} />}
          {page === 'coordinator' && <CoordinatorPage {...pageProps} />}
          {page === 'rescue' && <RescuePage {...pageProps} />}
          {page === 'center' && <CenterPage {...pageProps} />}
          {page === 'live' && <LivePage {...pageProps} />}
        </div>
        <footer className="app-footer">
          <span>ReliefLink <span className="footer-dot">·</span> Disaster response coordination simulation</span>
          <span>Changes update live across connected screens</span>
        </footer>
      </main>
      {toast && (
        <div className={`toast ${toast.type}`} role="status">
          <span>{toast.type === 'success' ? '✓' : '!'}</span>{toast.message}
          <button onClick={() => setToast(null)} aria-label="Dismiss notification">×</button>
        </div>
      )}
    </div>
  );
}

function LoginPage({ onSignIn, toast, dismissToast }) {
  const [credentials, setCredentials] = useState({ username: '', password: '' });
  const submit = async (event) => {
    event.preventDefault();
    await onSignIn(credentials);
  };

  return (
    <main className="auth-page">
      <section className="auth-card">
        <div className="auth-brand"><span className="brand-mark">R</span><div><strong>ReliefLink</strong><span>DISASTER RESPONSE NETWORK</span></div></div>
        <h1>Welcome back</h1>
        <p className="auth-intro">Sign in to coordinate response activities for your role.</p>
        <form className="form-stack auth-form" onSubmit={submit}>
          <label>Username<input autoComplete="username" required value={credentials.username} onChange={(event) => setCredentials({ ...credentials, username: event.target.value })} /></label>
          <label>Password<input autoComplete="current-password" required type="password" value={credentials.password} onChange={(event) => setCredentials({ ...credentials, password: event.target.value })} /></label>
          <Button kind="primary" type="submit">Sign in securely <span>→</span></Button>
        </form>
        <div className="demo-heading"><strong>Demo accounts</strong><span>Choose a role to sign in instantly</span></div>
        <div className="demo-account-list">
          {DEMO_ACCOUNTS.map((account) => (
            <button key={account.username} className="demo-account" type="button" onClick={() => onSignIn({ username: account.username, password: account.password })}>
              <span className="demo-account-icon">{account.role.slice(0, 1)}</span>
              <span className="demo-account-copy"><strong>{account.role}</strong><small>{account.description}</small><small className="demo-credential">{account.username} / {account.password}</small></span>
              <span className="demo-account-arrow">→</span>
            </button>
          ))}
        </div>
      </section>
      <aside className="auth-aside">
        <div className="login-aside-icon">⌖</div>
        <h2>Relief, coordinated.</h2>
        <p>Connect residents, rescue teams, coordinators, and relief centers through one live response workspace.</p>
        <ul><li>Role-based access to response tools</li><li>Live incident and inventory updates</li><li>Secure session-based sign in</li></ul>
        <span className="secure-label">▣ HTTPS-protected connection</span>
        <small>Training simulation only. Not for real emergency response.</small>
      </aside>
      {toast && (
        <div className={`toast ${toast.type}`} role="alert">
          <span>{toast.type === 'success' ? '✓' : '!'}</span>{toast.message}
          <button onClick={dismissToast} aria-label="Dismiss notification">×</button>
        </div>
      )}
    </main>
  );
}

function roleLabel(role) {
  return ({
    RESIDENT: 'Resident',
    RESCUE_TEAM: 'Rescue team',
    COORDINATOR: 'Coordinator',
    RELIEF_CENTER: 'Relief center',
  })[role] || role;
}

function PageHeading({ eyebrow, title, description, actions }) {
  return (
    <div className="page-heading">
      <div>
        <div className="eyebrow">{eyebrow}</div>
        <h1>{title}</h1>
        {description && <p>{description}</p>}
      </div>
      {actions && <div className="heading-actions">{actions}</div>}
    </div>
  );
}

function Card({ children, className = '' }) {
  return <section className={`panel ${className}`}>{children}</section>;
}

function SectionTitle({ title, detail, action }) {
  return (
    <div className="section-title">
      <div><h2>{title}</h2>{detail && <p>{detail}</p>}</div>
      {action}
    </div>
  );
}

function StatCard({ label, value, note, icon, tone }) {
  return (
    <div className="stat-card">
      <div className={`stat-icon ${tone}`}>{icon}</div>
      <div className="stat-copy"><span>{label}</span><strong>{value}</strong><small>{note}</small></div>
      <span className="stat-decoration">{icon}</span>
    </div>
  );
}

function Badge({ value }) {
  const normalized = String(value || 'UNKNOWN').toLowerCase().replaceAll('_', '-');
  return <span className={`badge ${normalized}`}>{String(value || 'Unknown').replaceAll('_', ' ')}</span>;
}

function Button({ children, kind = 'secondary', className = '', ...props }) {
  return <button className={`button ${kind} ${className}`} {...props}>{children}</button>;
}

function EmptyState({ title, detail }) {
  return <div className="empty-state"><span>⌁</span><strong>{title}</strong><p>{detail}</p></div>;
}

function IncidentTable({ incidents, compact = false }) {
  if (!incidents.length) return <EmptyState title="No incidents yet" detail="New resident reports will appear here as they come in." />;
  return (
    <div className="table-scroll">
      <table>
        <thead><tr><th>Incident</th><th>Type & location</th><th>Priority</th><th>Assigned team</th><th>Status</th>{!compact && <th>Reported</th>}</tr></thead>
        <tbody>
          {incidents.map((incident) => (
            <tr key={incident.id}>
              <td><span className="primary-cell">{incident.id}</span><span className="sub-cell">{incident.people} people</span></td>
              <td><span className="primary-cell">{incident.incidentType}</span><span className="sub-cell">{incident.location}</span></td>
              <td><Badge value={incident.priority || incident.severity} /></td>
              <td>{incident.assignedTeam || <span className="muted">Unassigned</span>}</td>
              <td><Badge value={incident.status} /></td>
              {!compact && <td className="muted">{formatTime(incident.createdAt)}</td>}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

function SupplyTable({ supplies, compact = false }) {
  if (!supplies.length) return <EmptyState title="No supply requests" detail="Supply requests submitted by residents will appear here." />;
  return (
    <div className="table-scroll">
      <table>
        <thead><tr><th>Request</th><th>Item</th><th>Quantity</th><th>Location</th><th>Status</th>{!compact && <th>Note</th>}</tr></thead>
        <tbody>
          {supplies.map((supply) => (
            <tr key={supply.id}>
              <td><span className="primary-cell">{supply.id}</span><span className="sub-cell">{supply.residentId}</span></td>
              <td>{supply.item}</td><td>{supply.quantity}</td><td>{supply.location}</td><td><Badge value={supply.status} /></td>
              {!compact && <td className="muted note-cell">{supply.note || '—'}</td>}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

function InventoryCards({ inventory }) {
  if (!inventory.length) return <EmptyState title="Inventory unavailable" detail="Connect to the server to view current stock." />;
  return (
    <div className="inventory-grid">
      {inventory.map((item) => {
        const fraction = item.threshold > 0 ? Math.min(100, (item.available / (item.available + item.reserved + item.threshold)) * 100) : 100;
        return (
          <div className={`inventory-card ${item.low ? 'low' : ''}`} key={item.id}>
            <div className="inventory-top"><span className={`item-icon ${item.item.toLowerCase()}`}>{item.item === 'WATER' ? '≈' : item.item === 'FOOD' ? '✣' : '+'}</span><Badge value={item.low ? 'LOW STOCK' : 'IN STOCK'} /></div>
            <strong>{titleCase(item.item)}</strong>
            <div className="stock-count"><span>{item.available}</span><small>available</small></div>
            <div className="stock-meter"><span style={{ width: `${fraction}%` }} /></div>
            <div className="inventory-meta"><span>{item.reserved} reserved</span><span>Alert below {item.threshold}</span></div>
          </div>
        );
      })}
    </div>
  );
}

function Overview({ state, session, setPage, activity, connected }) {
  const pending = state.incidents.filter((item) => item.status === 'PENDING').length;
  const active = state.incidents.filter((item) => !['RESOLVED', 'CLOSED'].includes(item.status)).length;
  const available = state.teams.filter((team) => team.availability === 'AVAILABLE').length;
  const lowStock = state.inventory.filter((item) => item.low).length;
  const rolePage = {
    RESIDENT: 'resident',
    RESCUE_TEAM: 'rescue',
    COORDINATOR: 'coordinator',
    RELIEF_CENTER: 'center',
  }[session.role];
  const rolePageLabel = NAV_ITEMS.find((item) => item.id === rolePage)?.label;
  return (
    <>
      <PageHeading eyebrow="OPERATIONS CENTER" title={`Good day, ${session.displayName}`} description="A clear view of current incidents, rescue activity, and relief inventory." actions={<span className="date-chip">{new Date().toLocaleDateString(undefined, { weekday: 'short', month: 'short', day: 'numeric' })}</span>} />
      <div className="welcome-strip">
        <div className="welcome-icon">✳</div>
        <div><strong>Relief operations at a glance</strong><p>This workspace is a university simulation. Use your role tools to help coordinate the response.</p></div>
        <Button kind="dark" onClick={() => setPage(rolePage)}>{rolePage === 'resident' ? 'Create a report' : `Open ${rolePageLabel}`} <span>→</span></Button>
      </div>
      <div className="stats-grid">
        <StatCard label="Active incidents" value={active} note={`${pending} awaiting triage`} icon="⌖" tone="blue" />
        <StatCard label="Teams available" value={`${available} / ${state.teams.length}`} note="Ready for assignment" icon="✳" tone="green" />
        <StatCard label="Supply requests" value={state.supplies.filter((item) => !['DELIVERED', 'REJECTED'].includes(item.status)).length} note="Open fulfillment queue" icon="▦" tone="amber" />
        <StatCard label="Low stock alerts" value={lowStock} note={lowStock ? 'Inventory needs attention' : 'All items above threshold'} icon="△" tone={lowStock ? 'red' : 'slate'} />
      </div>
      <div className="overview-grid">
        <Card className="table-panel">
          <SectionTitle title="Recent incidents" detail="Latest reports across the response area" action={session.role === 'COORDINATOR' && <Button onClick={() => setPage('coordinator')}>Manage incidents <span>→</span></Button>} />
          <IncidentTable incidents={[...state.incidents].sort((a, b) => b.createdAt - a.createdAt).slice(0, 5)} compact />
        </Card>
        <Card className="activity-panel">
          <SectionTitle title="Live activity" detail={<span className="live-detail"><i className={connected ? 'online' : ''} />{connected ? 'Streaming updates' : 'Reconnecting to server'}</span>} />
          {activity.length ? <div className="activity-list">{activity.slice(0, 6).map((event, index) => <ActivityItem key={`${event.id || event.kind}-${event.updatedAt || event.time || ''}-${index}`} event={event} />)}</div> : <EmptyState title="All quiet" detail="Live updates and urgent alerts will show here." />}
        </Card>
      </div>
      <Card className="inventory-overview">
        <SectionTitle title="Relief inventory" detail="Current available stock at RC-GALLE" action={session.role === 'RELIEF_CENTER' && <Button onClick={() => setPage('center')}>Manage stock <span>→</span></Button>} />
        <InventoryCards inventory={state.inventory} />
      </Card>
    </>
  );
}

function ActivityItem({ event }) {
  const alert = event.topic === 'alerts';
  const title = alert
    ? event.alertType?.replaceAll('_', ' ') || 'Alert'
    : `${event.kind || 'Record'} updated`;
  const description = alert
    ? event.text
    : event.id ? `${event.id}${event.status ? ` · ${String(event.status).replaceAll('_', ' ')}` : ''}` : event.topic;
  return (
    <div className="activity-item">
      <span className={`activity-marker ${alert ? 'alert' : ''}`}>{alert ? '!' : '↻'}</span>
      <div className="activity-copy"><strong>{title}</strong><span>{description}</span></div>
      <time>{formatTime(event.updatedAt || event.time)}</time>
    </div>
  );
}

function ResidentPage({ state, act, session }) {
  const residentId = session.subjectId;
  const [incident, setIncident] = useState({ incidentType: 'FLOOD', location: '', severity: 'HIGH', people: 1, description: '' });
  const [supply, setSupply] = useState({ item: 'WATER', quantity: 10, location: '' });
  const myIncidents = state.incidents.filter((item) => item.residentId === residentId);
  const mySupplies = state.supplies.filter((item) => item.residentId === residentId);

  const submitIncident = async (event) => {
    event.preventDefault();
    const result = await act('/resident/incidents', { body: incident, success: 'Incident report submitted' });
    if (result) setIncident((current) => ({ ...current, location: '', description: '' }));
  };
  const submitSupply = async (event) => {
    event.preventDefault();
    const result = await act('/resident/supplies', { body: supply });
    if (result) setSupply((current) => ({ ...current, location: '' }));
  };

  return (
    <>
      <PageHeading eyebrow="RESIDENT SERVICES" title="Resident portal" description="Report an incident, request essential supplies, and follow progress from one place." />
      <Card className="resident-id-card">
        <span className="resident-avatar">⌂</span>
        <div><strong>Your resident profile</strong><p>Requests are grouped by resident ID so you can track each update.</p></div>
        <span className="profile-id">Resident ID: <strong>{residentId}</strong></span>
      </Card>
      <div className="form-grid">
        <Card>
          <SectionTitle title="Report an incident" detail="Share the location and urgency so teams can respond." />
          <form className="form-stack" onSubmit={submitIncident}>
            <div className="field-row">
              <label>Incident type<select value={incident.incidentType} onChange={(e) => setIncident({ ...incident, incidentType: e.target.value })}><option>FLOOD</option><option>LANDSLIDE</option><option>STORM</option></select></label>
              <label>Severity<select value={incident.severity} onChange={(e) => setIncident({ ...incident, severity: e.target.value })}><option>LOW</option><option>MEDIUM</option><option>HIGH</option><option>CRITICAL</option></select></label>
            </div>
            <label>Location<input required maxLength="100" placeholder="e.g. Galle, Fort area" value={incident.location} onChange={(e) => setIncident({ ...incident, location: e.target.value })} /></label>
            <div className="field-row">
              <label>People affected<input required type="number" min="0" max="10000" value={incident.people} onChange={(e) => setIncident({ ...incident, people: Number(e.target.value) })} /></label>
              <label>Incident description<input maxLength="500" placeholder="What is happening?" value={incident.description} onChange={(e) => setIncident({ ...incident, description: e.target.value })} /></label>
            </div>
            <div className="form-actions"><span className="form-hint">Urgent reports notify response teams.</span><Button kind="primary" type="submit">Submit incident <span>→</span></Button></div>
          </form>
        </Card>
        <Card>
          <SectionTitle title="Request relief supplies" detail="The coordinator reviews supply requests before fulfillment." />
          <form className="form-stack" onSubmit={submitSupply}>
            <div className="field-row">
              <label>Supply item<select value={supply.item} onChange={(e) => setSupply({ ...supply, item: e.target.value })}><option>WATER</option><option>FOOD</option><option>MEDICINE</option></select></label>
              <label>Quantity<input required type="number" min="1" max="1000" value={supply.quantity} onChange={(e) => setSupply({ ...supply, quantity: Number(e.target.value) })} /></label>
            </div>
            <label>Delivery location<input required maxLength="100" placeholder="e.g. Galle, Fort area" value={supply.location} onChange={(e) => setSupply({ ...supply, location: e.target.value })} /></label>
            <div className="supply-process">
              <span className="process-step current"><i>1</i> Request</span><b>→</b><span className="process-step"><i>2</i> Review</span><b>→</b><span className="process-step"><i>3</i> Delivery</span>
            </div>
            <div className="form-actions"><span className="form-hint">Inventory is reserved after approval.</span><Button kind="primary" type="submit">Send request <span>→</span></Button></div>
          </form>
        </Card>
      </div>
      <Card className="table-panel">
        <SectionTitle title="My incident reports" detail={`${myIncidents.length} report${myIncidents.length === 1 ? '' : 's'} submitted`} />
        <IncidentTable incidents={myIncidents} />
      </Card>
      <Card className="table-panel">
        <SectionTitle title="My supply requests" detail={`${mySupplies.length} request${mySupplies.length === 1 ? '' : 's'} submitted`} />
        <SupplyTable supplies={mySupplies} />
      </Card>
    </>
  );
}

function CoordinatorPage({ state, act, session }) {
  const [priorities, setPriorities] = useState({});
  const [assignments, setAssignments] = useState({});
  const visibleState = state;
  const coordinatorAct = (path, options) => act(path, options);
  return (
    <>
      <PageHeading eyebrow="SECURE OPERATIONS" title="Coordination console" description={`Signed in as ${session.displayName}. Triage incidents and coordinate field response.`} actions={<span className="secure-pill">▣ HTTPS · {roleLabel(session.role)}</span>} />
      <div className="stats-grid coordinator-stats">
        <StatCard label="Awaiting triage" value={visibleState.incidents.filter((item) => item.status === 'PENDING').length} note="Needs priority review" icon="⌖" tone="blue" />
        <StatCard label="Teams ready" value={visibleState.teams.filter((team) => team.availability === 'AVAILABLE').length} note="Available for assignment" icon="✳" tone="green" />
        <StatCard label="Pending supplies" value={visibleState.supplies.filter((item) => item.status === 'PENDING').length} note="Requires your decision" icon="▦" tone="amber" />
      </div>
      <Card className="table-panel">
        <SectionTitle title="Incident triage" detail="Set priority and offer cases to an available response team." />
        {!visibleState.incidents.length ? <EmptyState title="No incidents to review" detail="New reports will appear here as soon as residents submit them." /> : (
          <div className="coord-list">
            {visibleState.incidents.map((incident) => {
              const priority = priorities[incident.id] || incident.priority || incident.severity;
              const team = assignments[incident.id] || '';
              const teams = visibleState.teams.filter((item) => item.availability === 'AVAILABLE' || item.id === incident.assignedTeam);
              return (
                <div className="coord-row" key={incident.id}>
                  <div className="coord-case">
                    <div className="coord-case-title"><strong>{incident.id}</strong><Badge value={incident.status} /></div>
                    <span>{incident.incidentType} · {incident.location} · {incident.people} people</span>
                    <small>{incident.description || 'No additional description'}</small>
                  </div>
                  <label className="compact-field">Priority<select disabled={['RESOLVED', 'CLOSED'].includes(incident.status)} value={priority} onChange={(e) => setPriorities({ ...priorities, [incident.id]: e.target.value })}><option>LOW</option><option>MEDIUM</option><option>HIGH</option><option>CRITICAL</option></select></label>
                  <Button disabled={['RESOLVED', 'CLOSED'].includes(incident.status)} onClick={() => coordinatorAct(`/coordinator/incidents/${incident.id}/priority`, { method: 'PUT', body: { priority }, success: `${incident.id} priority set to ${priority}` })}>Set priority</Button>
                  <label className="compact-field">Response team<select disabled={teams.length === 0} value={team} onChange={(e) => setAssignments({ ...assignments, [incident.id]: e.target.value })}><option value="">Select team</option>{teams.map((item) => <option key={item.id} value={item.id}>{item.id} · {item.name}</option>)}</select></label>
                  <Button kind="primary" disabled={!team || ['RESOLVED', 'CLOSED'].includes(incident.status)} onClick={() => coordinatorAct(`/coordinator/incidents/${incident.id}/assignment`, { method: 'PUT', body: { teamId: team }, success: `${incident.id} offered to ${team}` })}>Assign</Button>
                  {incident.status === 'RESOLVED' && <Button kind="dark" onClick={() => coordinatorAct(`/coordinator/incidents/${incident.id}/close`, { method: 'PUT', success: `${incident.id} closed` })}>Close case</Button>}
                </div>
              );
            })}
          </div>
        )}
      </Card>
      <Card className="table-panel">
        <SectionTitle title="Supply approvals" detail="Authorize or reject requests before stock can be reserved." />
        {!visibleState.supplies.length ? <EmptyState title="No supply requests" detail="Resident requests will appear in this queue." /> : (
          <div className="table-scroll">
            <table><thead><tr><th>Request</th><th>Resident</th><th>Supply</th><th>Quantity</th><th>Location</th><th>Status</th><th>Decision</th></tr></thead>
              <tbody>{visibleState.supplies.map((item) => <tr key={item.id}>
                <td><span className="primary-cell">{item.id}</span></td><td>{item.residentId}</td><td>{item.item}</td><td>{item.quantity}</td><td>{item.location}</td><td><Badge value={item.status} /></td>
                <td>{item.status === 'PENDING' ? <div className="row-actions"><Button kind="approve" onClick={() => coordinatorAct(`/coordinator/supplies/${item.id}/decision`, { method: 'PUT', body: { approved: true }, success: `${item.id} approved` })}>Approve</Button><Button kind="reject" onClick={() => coordinatorAct(`/coordinator/supplies/${item.id}/decision`, { method: 'PUT', body: { approved: false }, success: `${item.id} rejected` })}>Reject</Button></div> : <span className="muted">—</span>}</td>
              </tr>)}</tbody>
            </table>
          </div>
        )}
      </Card>
    </>
  );
}

function RescuePage({ state, act, activity, session }) {
  const teamId = session.subjectId;
  const teamName = session.displayName;
  const team = state.teams.find((item) => item.id === teamId);
  const currentIncident = state.incidents.find((item) => item.id === team?.assignedIncident)
    || state.incidents.find((item) => item.assignedTeam === teamId && item.status === 'RESOLVED');
  const offeredIncident = state.incidents.find((item) => item.id === team?.offeredIncident);
  const teamAlerts = activity.filter((event) => event.topic === 'alerts' && (!event.target || event.target === teamId || event.target === 'TEAMS')).slice(0, 5);

  useEffect(() => {
    act('/teams', { success: `${teamId} connected` });
  }, [act, teamId, teamName]);

  const updateAvailability = (availability) => act(`/teams/${teamId}/availability`, { method: 'PUT', body: { availability }, success: `Team set to ${availability}` });
  const updateProgress = (status) => act(`/teams/${teamId}/incidents/${currentIncident.id}/status`, { method: 'PUT', body: { status }, success: `${currentIncident.id} updated to ${status}` });
  const progress = ['ACCEPTED', 'EN_ROUTE', 'IN_PROGRESS', 'RESOLVED'];
  const next = currentIncident ? progress[progress.indexOf(currentIncident.status) + 1] : null;

  return (
    <>
      <PageHeading eyebrow="FIELD RESPONSE" title="Rescue team operations" description="Manage team availability, review assignment offers, and report rescue progress." />
      <Card className="team-selector">
        <span className="team-selector-icon">✳</span><div className="team-selector-copy"><strong>{teamName}</strong><span>Assigned unit · {teamId}</span></div>
        <Badge value={team?.availability || 'OFFLINE'} />
      </Card>
      <div className="rescue-layout">
        <Card className="team-status-card">
          <SectionTitle title="Team status" detail={team?.name || 'Register this response unit'} />
          <div className="team-profile">
            <div className="team-emblem">✳</div><div><strong>{team?.name || teamId}</strong><span>{teamId}</span></div>
            <Badge value={team?.availability || 'OFFLINE'} />
          </div>
          <div className="availability-actions">
            <Button kind="available" disabled={team?.availability === 'AVAILABLE' || Boolean(team?.assignedIncident)} onClick={() => updateAvailability('AVAILABLE')}>Set available</Button>
            <Button disabled={team?.availability === 'BUSY'} onClick={() => updateAvailability('BUSY')}>Set busy</Button>
          </div>
          <div className="team-detail-row"><span>Assignment</span><strong>{team?.assignedIncident || team?.offeredIncident || 'No active assignment'}</strong></div>
        </Card>
        <Card>
          <SectionTitle title="Assignment offer" detail="Urgent calls and team assignments arrive here live." />
          {offeredIncident ? (
            <div className="offer-card">
              <div className="offer-heading"><span className="urgent-tag">NEW OFFER</span><span>{offeredIncident.id}</span></div>
              <h3>{titleCase(offeredIncident.incidentType)} response</h3>
              <p>{offeredIncident.location} · {offeredIncident.people} people affected</p>
              <p className="offer-description">{offeredIncident.description || 'No additional details provided.'}</p>
              <div className="row-actions"><Button kind="primary" onClick={() => act(`/teams/${teamId}/assignments/${offeredIncident.id}/accept`, { success: `${teamId} accepted ${offeredIncident.id}` })}>Accept assignment</Button><Button kind="reject" onClick={() => act(`/teams/${teamId}/assignments/${offeredIncident.id}/reject`, { success: 'Offer declined; coordinator notified' })}>Decline</Button></div>
            </div>
          ) : <EmptyState title="No pending offer" detail="New assignment offers will appear here. Keep the team available to receive calls." />}
        </Card>
      </div>
      <Card className="progress-card">
        <SectionTitle title="Rescue progress" detail="Update the incident as your team moves through the response." />
        {currentIncident ? (
          <>
            <div className="current-incident">
              <div><span className="eyebrow">ACTIVE CASE</span><h3>{currentIncident.id} <span>·</span> {titleCase(currentIncident.incidentType)}</h3><p>{currentIncident.location} · {currentIncident.people} people affected</p></div>
              <Badge value={currentIncident.status} />
            </div>
            <div className="lifecycle">
              {['ACCEPTED', 'EN_ROUTE', 'IN_PROGRESS', 'RESOLVED'].map((status, index) => <div key={status} className={`lifecycle-step ${progress.indexOf(currentIncident.status) >= index ? 'done' : ''}`}><span>{progress.indexOf(currentIncident.status) > index ? '✓' : index + 1}</span><small>{titleCase(status)}</small>{index < 3 && <i />}</div>)}
            </div>
            {next && <Button kind="primary" onClick={() => updateProgress(next)}>Update to {titleCase(next)} <span>→</span></Button>}
            {currentIncident.status === 'RESOLVED' && <div className="success-note">Case resolved. Your team is available for another assignment.</div>}
          </>
        ) : <EmptyState title="No active rescue" detail="Accept an assignment offer to begin a rescue workflow." />}
      </Card>
      <Card className="table-panel">
        <SectionTitle title="Urgent alerts" detail="Live alerts for this team" />
        {teamAlerts.length ? <div className="activity-list">{teamAlerts.map((event, index) => <ActivityItem key={`${event.id}-${index}`} event={event} />)}</div> : <EmptyState title="No recent alerts" detail="Urgent incidents and assignment changes will appear here." />}
      </Card>
    </>
  );
}

function CenterPage({ state, act }) {
  const [restock, setRestock] = useState({ item: 'WATER', quantity: 10 });
  const approvedIds = useMemo(() => state.supplies.filter((item) => item.status === 'APPROVED').map((item) => item.id), [state.supplies]);

  const reserveAll = () => act('/inventory/reservations/batch', { body: { requestIds: approvedIds }, success: `Processed ${approvedIds.length} approved requests` });
  const submitRestock = async (event) => {
    event.preventDefault();
    const result = await act('/inventory/restock', { body: restock, success: `${restock.item} stock replenished` });
    if (result) setRestock((current) => ({ ...current, quantity: 10 }));
  };

  return (
    <>
      <PageHeading eyebrow="SUPPLY & LOGISTICS" title="Relief center" description="Monitor stock, fulfill approved requests, and keep deliveries moving." actions={<span className="location-chip">⌖ RC-GALLE</span>} />
      <Card className="inventory-panel">
        <SectionTitle title="Current inventory" detail="Atomic reservations keep available stock from dropping below zero." />
        <InventoryCards inventory={state.inventory} />
      </Card>
      <div className="center-toolbar">
        <div><h2>Fulfillment queue</h2><p>Requests must be approved before stock can be reserved.</p></div>
        <Button kind="primary" disabled={!approvedIds.length} onClick={reserveAll}>Reserve all approved ({approvedIds.length}) <span>→</span></Button>
      </div>
      <Card className="table-panel">
        {!state.supplies.length ? <EmptyState title="The fulfillment queue is empty" detail="Approved resident supply requests will appear here." /> : (
          <div className="table-scroll">
            <table><thead><tr><th>Request</th><th>Requested by</th><th>Item</th><th>Quantity</th><th>Status</th><th>Fulfillment</th></tr></thead>
              <tbody>{state.supplies.map((item) => <tr key={item.id}>
                <td><span className="primary-cell">{item.id}</span><span className="sub-cell">{item.location}</span></td><td>{item.residentId}</td><td>{item.item}</td><td>{item.quantity}</td><td><Badge value={item.status} /></td>
                <td>{item.status === 'APPROVED' ? <Button kind="primary" onClick={() => act('/inventory/reservations', { body: { requestId: item.id }, success: `${item.id} reserved` })}>Reserve</Button>
                  : item.status === 'RESERVED' ? <Button kind="secondary" onClick={() => act(`/supplies/${item.id}/status`, { method: 'PUT', body: { status: 'DISPATCHED' }, success: `${item.id} dispatched` })}>Mark dispatched</Button>
                    : item.status === 'DISPATCHED' ? <Button kind="approve" onClick={() => act(`/supplies/${item.id}/status`, { method: 'PUT', body: { status: 'DELIVERED' }, success: `${item.id} delivered` })}>Mark delivered</Button>
                      : item.status === 'REJECTED' ? <span className="muted">Request rejected</span> : <span className="muted">{item.note || 'Awaiting approval'}</span>}</td>
              </tr>)}</tbody>
            </table>
          </div>
        )}
      </Card>
      <Card className="restock-panel">
        <div className="restock-copy"><span className="restock-icon">＋</span><div><h2>Restock supplies</h2><p>Add new units to the RC-GALLE inventory.</p></div></div>
        <form className="restock-form" onSubmit={submitRestock}>
          <label>Item<select value={restock.item} onChange={(e) => setRestock({ ...restock, item: e.target.value })}><option>WATER</option><option>FOOD</option><option>MEDICINE</option></select></label>
          <label>Quantity<input type="number" required min="1" max="10000" value={restock.quantity} onChange={(e) => setRestock({ ...restock, quantity: Number(e.target.value) })} /></label>
          <Button kind="secondary" type="submit">Add stock</Button>
        </form>
      </Card>
    </>
  );
}

function LivePage({ state, activity, connected }) {
  const urgent = state.incidents.filter((item) => ['HIGH', 'CRITICAL'].includes(item.priority || item.severity) && !['RESOLVED', 'CLOSED'].includes(item.status));
  return (
    <>
      <PageHeading eyebrow="REAL-TIME OPERATIONS" title="Live operations board" description="A continuously updated view of field activity, open cases, and essential supplies." actions={<span className={`connection-pill ${connected ? 'connected' : ''}`}><i />{connected ? 'Streaming live' : 'Reconnecting'}</span>} />
      <div className="live-banner"><span className="live-pulse" /><div><strong>{connected ? 'Live event stream connected' : 'Connection interrupted'}</strong><p>{connected ? 'Updates arrive automatically. No refresh needed.' : 'The board will reconnect automatically when the server is available.'}</p></div><span className="stream-label">SERVER-SENT EVENTS</span></div>
      <div className="stats-grid">
        <StatCard label="Open incidents" value={state.incidents.filter((item) => !['RESOLVED', 'CLOSED'].includes(item.status)).length} note="Across all response areas" icon="⌖" tone="blue" />
        <StatCard label="Urgent cases" value={urgent.length} note="High and critical priority" icon="!" tone="red" />
        <StatCard label="Teams in field" value={state.teams.filter((team) => team.availability === 'BUSY').length} note="Responding to assignments" icon="✳" tone="green" />
        <StatCard label="Stock alerts" value={state.inventory.filter((item) => item.low).length} note="Below replenishment threshold" icon="△" tone="amber" />
      </div>
      <div className="overview-grid">
        <Card className="table-panel">
          <SectionTitle title="Incident board" detail="Live status from the coordination network" />
          <IncidentTable incidents={state.incidents} />
        </Card>
        <Card className="activity-panel">
          <SectionTitle title="Event stream" detail={`${activity.length} recent updates`} />
          {activity.length ? <div className="activity-list">{activity.map((event, index) => <ActivityItem key={`${event.id || event.kind}-${event.updatedAt || event.time || ''}-${index}`} event={event} />)}</div> : <EmptyState title="Waiting for activity" detail="All changes across ReliefLink appear here in real time." />}
        </Card>
      </div>
      <Card className="inventory-panel"><SectionTitle title="Live inventory" detail="Stock events are broadcast as soon as reservations or deliveries change." /><InventoryCards inventory={state.inventory} /></Card>
    </>
  );
}

function formatTime(value) {
  if (!value) return '—';
  return new Intl.DateTimeFormat(undefined, { hour: 'numeric', minute: '2-digit' }).format(new Date(Number(value)));
}

function titleCase(value = '') {
  return String(value).toLowerCase().replaceAll('_', ' ').replace(/\b\w/g, (letter) => letter.toUpperCase());
}
