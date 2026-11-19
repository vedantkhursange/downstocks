import { api } from '../api';
import { date, time } from '../format';
import { usePoll } from '../hooks';
import { useApp } from '../store';
import { Stat } from './Positions';

interface Stats {
  users: number;
  signupsToday: number;
  signups7d: number;
  active24h: number;
  active7d: number;
  orders24h: number;
  quotesCached: number;
}

interface UserRow {
  id: number;
  name: string;
  role: string;
  status: 'ACTIVE' | 'DISABLED';
  createdAt: string;
  lastLoginAt: string | null;
  contacts: string[];
}

/** Admin only: how many people use the site, and simple account actions. */
export function AdminPage() {
  const { toast } = useApp();
  const stats = usePoll(() => api.get<Stats>('/admin/stats'), 30000, []);
  const users = usePoll(() => api.get<UserRow[]>('/admin/users'), 60000, []);
  const s = stats.data;

  const act = async (fn: () => Promise<unknown>, ok: string) => {
    try {
      await fn();
      toast('success', ok);
      users.refresh();
    } catch (e) {
      toast('error', (e as Error).message);
    }
  };

  return (
    <div className="page">
      <h1>Admin</h1>
      <div className="grid stats">
        <Stat label="Users" value={String(s?.users ?? '–')} />
        <Stat label="Sign-ups today / 7 days" value={s ? `${s.signupsToday} / ${s.signups7d}` : '–'} />
        <Stat label="Active 24 h / 7 days" value={s ? `${s.active24h} / ${s.active7d}` : '–'} />
        <Stat label="Orders in 24 h" value={String(s?.orders24h ?? '–')} />
        <Stat label="Instruments with live prices" value={String(s?.quotesCached ?? '–')} />
      </div>
      <section className="card" style={{ marginTop: 12 }}>
        <div className="card-h"><h2>Newest users</h2></div>
        <div className="table-wrap">
          <table className="t">
            <thead>
              <tr><th>ID</th><th>Name</th><th>Contact</th><th>Joined</th><th>Last login</th><th>Status</th><th /></tr>
            </thead>
            <tbody>
              {users.data?.map((u) => (
                <tr key={u.id}>
                  <td>{u.id}</td>
                  <td>{u.name} {u.role === 'ADMIN' && <span className="pill">admin</span>}</td>
                  <td className="muted">{u.contacts.join(', ')}</td>
                  <td>{date(u.createdAt)}</td>
                  <td>{u.lastLoginAt ? `${date(u.lastLoginAt)} ${time(u.lastLoginAt)}` : '–'}</td>
                  <td>{u.status === 'ACTIVE' ? 'Active' : <span className="down">Disabled</span>}</td>
                  <td className="r">
                    <button className="btn sm" onClick={() => act(() => api.post(`/admin/users/${u.id}/reset-funds`), 'Funds reset')}>Reset funds</button>{' '}
                    <button className="btn sm danger" onClick={() => act(() => api.post(`/admin/users/${u.id}/status`, { disabled: u.status === 'ACTIVE' }),
                      u.status === 'ACTIVE' ? 'Disabled' : 'Enabled')}>{u.status === 'ACTIVE' ? 'Disable' : 'Enable'}</button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </section>
    </div>
  );
}
