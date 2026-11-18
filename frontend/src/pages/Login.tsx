import { useState } from 'react';
import { api, setToken } from '../api';
import { Logo } from '../components/Logo';

export function Login({ onDone }: { onDone: () => void }) {
  const [username, setUsername] = useState('trader');
  const [password, setPassword] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const submit = async (e: React.FormEvent) => {
    e.preventDefault();
    setBusy(true);
    setError(null);
    try {
      const r = await api.post<{ token: string }>('/auth/login', { username, password });
      setToken(r.token);
      onDone();
    } catch (err) {
      setError((err as Error).message);
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="login">
      <form className="card" onSubmit={submit}>
        <Logo size={40} />
        <h1>DownStocks</h1>
        <p className="muted" style={{ marginTop: 0 }}>Paper trading for Indian markets. Virtual money only.</p>
        <div className="field" style={{ marginTop: 16 }}>
          <label htmlFor="u">Username</label>
          <input id="u" className="input" value={username} onChange={(e) => setUsername(e.target.value)} autoComplete="username" />
        </div>
        <div className="field" style={{ marginTop: 10 }}>
          <label htmlFor="p">Password</label>
          <input id="p" className="input" type="password" value={password} onChange={(e) => setPassword(e.target.value)} autoComplete="current-password" autoFocus />
        </div>
        {error && <div className="note err" style={{ marginTop: 10 }}>{error}</div>}
        <button className="btn primary" style={{ width: '100%', marginTop: 16 }} disabled={busy}>
          {busy ? 'Logging in…' : 'Log in'}
        </button>
        <p className="small faint" style={{ marginBottom: 0 }}>You stay logged in on this browser for 30 days.</p>
      </form>
    </div>
  );
}
