import { useEffect, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { api, type Me } from '../api';
import { Disclaimer } from '../components/Disclaimer';
import { Logo } from '../components/Logo';

interface Config {
  email: boolean;
  phone: boolean;
  inviteRequired: boolean;
}

type Step = 'contact' | 'code' | 'profile';

/** Sign up and log in. Both use a 6-digit code sent to your email (or mobile, once SMS is set up); log in can also use a password. */
export function AuthPage({ mode, onDone }: { mode: 'login' | 'signup'; onDone: (me: Me) => void }) {
  const navigate = useNavigate();
  const [config, setConfig] = useState<Config | null>(null);
  const [method, setMethod] = useState<'code' | 'password'>('code');
  const [step, setStep] = useState<Step>('contact');
  const [contact, setContact] = useState('');
  const [sentTo, setSentTo] = useState('');
  const [code, setCode] = useState('');
  const [name, setName] = useState('');
  const [password, setPassword] = useState('');
  const [invite, setInvite] = useState('');
  const [terms, setTerms] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [wait, setWait] = useState(0);

  useEffect(() => {
    api.get<Config>('/auth/config').then(setConfig).catch(() => setConfig({ email: true, phone: false, inviteRequired: false }));
  }, []);
  useEffect(() => {
    setStep('contact');
    setError(null);
    setCode('');
  }, [mode]);
  useEffect(() => {
    if (wait <= 0) return;
    const t = window.setTimeout(() => setWait((w) => w - 1), 1000);
    return () => window.clearTimeout(t);
  }, [wait]);

  const signup = mode === 'signup';
  const contactLabel = config?.phone ? 'Email or mobile number' : 'Email';
  const contactHint = config?.phone ? 'name@example.com or 98765 43210' : 'name@example.com';

  const run = async (fn: () => Promise<void>) => {
    setBusy(true);
    setError(null);
    try {
      await fn();
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setBusy(false);
    }
  };

  const sendCode = () =>
    run(async () => {
      if (signup && !name.trim()) throw new Error('Enter your name');
      if (signup && !terms) throw new Error('Please accept the Terms and the paper-trading notice');
      if (signup && config?.inviteRequired && !invite.trim()) throw new Error('Enter your invite code');
      const r = await api.post<{ sentTo: string }>('/auth/code', { contact });
      setSentTo(r.sentTo);
      setStep('code');
      setWait(60);
    });

  const verify = () =>
    run(async () => {
      const body = signup || step === 'profile'
        ? { contact, code, name, acceptTerms: terms, invite, password: password || undefined }
        : { contact, code };
      const r = await api.post<{ needsProfile?: boolean; user?: Me }>('/auth/verify', body);
      if (r.needsProfile) {
        setStep('profile');
        return;
      }
      onDone(r.user!);
      navigate('/', { replace: true });
    });

  const passwordLogin = () =>
    run(async () => {
      const r = await api.post<{ user: Me }>('/auth/password', { contact, password });
      onDone(r.user);
      navigate('/', { replace: true });
    });

  const submit = (e: React.FormEvent) => {
    e.preventDefault();
    if (!signup && method === 'password') return passwordLogin();
    if (step === 'contact') return sendCode();
    return verify();
  };

  const profileFields = (
    <>
      <div className="field">
        <label htmlFor="name">Your name</label>
        <input id="name" className="input" value={name} onChange={(e) => setName(e.target.value)} autoComplete="name" maxLength={60} />
      </div>
      {config?.inviteRequired && (
        <div className="field">
          <label htmlFor="invite">Invite code</label>
          <input id="invite" className="input" value={invite} onChange={(e) => setInvite(e.target.value)} autoComplete="off" />
        </div>
      )}
      <label className="check">
        <input type="checkbox" checked={terms} onChange={(e) => setTerms(e.target.checked)} />
        <span>
          I understand DownStocks is <b>paper trading with virtual money</b>, not investment advice, and I accept the{' '}
          <Link to="/terms" target="_blank">Terms</Link> and <Link to="/privacy" target="_blank">Privacy policy</Link>.
        </span>
      </label>
    </>
  );

  return (
    <div className="login">
      <form className="card auth" onSubmit={submit} noValidate>
        <Link to="/" className="row" style={{ gap: 10 }}>
          <Logo size={34} />
          <b style={{ fontSize: 18 }}>DownStocks</b>
        </Link>
        <h1>{signup ? 'Create your free practice account' : 'Log in'}</h1>
        <p className="muted" style={{ marginTop: 0 }}>
          {signup ? 'You get ₹1,00,000 of virtual money. No bank details needed.' : 'Welcome back.'}
        </p>

        {!signup && step === 'contact' && (
          <div className="seg" style={{ marginBottom: 12 }}>
            <button type="button" className={method === 'code' ? 'active' : ''} onClick={() => setMethod('code')}>One-time code</button>
            <button type="button" className={method === 'password' ? 'active' : ''} onClick={() => setMethod('password')}>Password</button>
          </div>
        )}

        {step === 'contact' && (
          <div className="stack">
            <div className="field">
              <label htmlFor="contact">{contactLabel}</label>
              <input id="contact" className="input" value={contact} onChange={(e) => setContact(e.target.value)}
                placeholder={contactHint} autoComplete={config?.phone ? 'username' : 'email'} inputMode={config?.phone ? 'text' : 'email'} autoFocus />
            </div>
            {!signup && method === 'password' && (
              <div className="field">
                <label htmlFor="pw">Password</label>
                <input id="pw" className="input" type="password" value={password} onChange={(e) => setPassword(e.target.value)} autoComplete="current-password" />
              </div>
            )}
            {signup && profileFields}
          </div>
        )}

        {step === 'code' && (
          <div className="stack">
            <p className="note">We sent a 6-digit code to <b>{sentTo}</b>. It works for 5 minutes.</p>
            <div className="field">
              <label htmlFor="code">Code</label>
              <input id="code" className="input code" value={code} onChange={(e) => setCode(e.target.value.replace(/\D/g, '').slice(0, 6))}
                inputMode="numeric" autoComplete="one-time-code" placeholder="••••••" autoFocus />
            </div>
            {signup && (
              <div className="field">
                <label htmlFor="newpw">Password (optional, so you can also log in without a code)</label>
                <input id="newpw" className="input" type="password" value={password} onChange={(e) => setPassword(e.target.value)} autoComplete="new-password" minLength={8} />
              </div>
            )}
            <div className="row small">
              <button type="button" className="link" disabled={wait > 0 || busy} onClick={sendCode}>
                {wait > 0 ? `Send again in ${wait}s` : 'Send a new code'}
              </button>
              <span className="faint">·</span>
              <button type="button" className="link" onClick={() => setStep('contact')}>Use a different {config?.phone ? 'email or number' : 'email'}</button>
            </div>
          </div>
        )}

        {step === 'profile' && (
          <div className="stack">
            <p className="note">There's no account for <b>{sentTo}</b> yet. Add your name to create one. Your code still works.</p>
            {profileFields}
          </div>
        )}

        {error && <div className="note err" style={{ marginTop: 10 }}>{error}</div>}

        <button className="btn primary" style={{ width: '100%', marginTop: 16 }} disabled={busy}>
          {busy ? 'Please wait…'
            : !signup && method === 'password' ? 'Log in'
            : step === 'contact' ? 'Send code'
            : step === 'profile' ? 'Create account'
            : signup ? 'Create account' : 'Log in'}
        </button>

        <p className="small muted" style={{ marginBottom: 0, textAlign: 'center' }}>
          {signup ? <>Already have an account? <Link to="/login">Log in</Link></> : <>New here? <Link to="/signup">Create a free account</Link></>}
        </p>
        {!signup && method === 'password' && (
          <p className="small faint" style={{ marginBottom: 0, textAlign: 'center' }}>
            Forgot your password? Log in with a one-time code, then set a new one in your profile.
          </p>
        )}
      </form>
      <Disclaimer compact />
    </div>
  );
}
