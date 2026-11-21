import { useEffect, useRef, useState } from 'react';
import { Link, useLocation, useNavigate } from 'react-router-dom';
import type { ConfirmationResult } from 'firebase/auth';
import { api, type Me } from '../api';
import { confirmSms, facebookToken, googleToken, indianMobile, sendSms, type FirebaseWeb } from '../firebase';
import { Disclaimer } from '../components/Disclaimer';
import { Logo } from '../components/Logo';

interface Config {
  email: boolean;
  phone: boolean;
  google?: boolean;
  facebook?: boolean;
  firebase?: FirebaseWeb | Record<string, never>;
  inviteRequired: boolean;
}

type Via = 'email' | 'phone' | 'google' | 'facebook';

type Step = 'contact' | 'code' | 'profile';

/**
 * Sign up and log in: "Continue with Google" (or Facebook, when set up), no code needed; or a 6-digit
 * code sent to your email. Log in can also use a password. Mobile OTP exists but is off until SMS
 * billing is set up (the server's config says "phone": false).
 */
export function AuthPage({ mode, onDone }: { mode: 'login' | 'signup'; onDone: (me: Me) => void }) {
  const navigate = useNavigate();
  const location = useLocation();
  const goBack = () => navigate((location.state as { from?: string } | null)?.from ?? '/', { replace: true });
  const [via, setVia] = useState<Via>('email');
  const sms = useRef<ConfirmationResult | null>(null);
  const idToken = useRef<string | null>(null);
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
    setVia('email');
    idToken.current = null;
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

  const fb = config?.firebase && 'apiKey' in config.firebase ? (config.firebase as FirebaseWeb) : null;

  /** Sends Firebase's proof to our server. A new account may still need name/terms (step 'profile'). */
  const finishFirebase = async (how: Via) => {
    // Google: clicking "Continue with Google" accepts the terms shown right under the button.
    const social = how === 'google' || how === 'facebook';
    const r = await api.post<{ needsProfile?: boolean; user?: Me }>('/auth/firebase', {
      idToken: idToken.current, name: name || undefined, acceptTerms: social || terms, invite: invite || undefined,
    });
    if (r.needsProfile) {
      setVia(how);
      setStep('profile');
      return;
    }
    onDone(r.user!);
    goBack();
  };

  const google = () =>
    run(async () => {
      if (!fb) throw new Error('Google sign-in is not set up yet.');
      idToken.current = await googleToken(fb);
      setSentTo('your Google account');
      await finishFirebase('google');
    });

  const facebook = () =>
    run(async () => {
      if (!fb) throw new Error('Facebook sign-in is not set up yet.');
      idToken.current = await facebookToken(fb);
      setSentTo('your Facebook account');
      await finishFirebase('facebook');
    });

  const sendCode = () =>
    run(async () => {
      if (signup && !name.trim()) throw new Error('Enter your name');
      if (signup && !terms) throw new Error('Please accept the Terms and the paper-trading notice');
      if (signup && config?.inviteRequired && !invite.trim()) throw new Error('Enter your invite code');
      const mobile = indianMobile(contact);
      if (mobile && config?.phone && fb) {
        sms.current = await sendSms(fb, mobile, 'recaptcha-box');
        idToken.current = null;
        setVia('phone');
        setSentTo(`+91 ${mobile.slice(0, 5)} ${mobile.slice(5)}`);
      } else {
        const r = await api.post<{ sentTo: string }>('/auth/code', { contact });
        setVia('email');
        setSentTo(r.sentTo);
      }
      setStep('code');
      setWait(60);
    });

  const verify = () =>
    run(async () => {
      if (via !== 'email') {
        if (!idToken.current) {
          if (!sms.current) throw new Error('Please ask for a code first');
          idToken.current = await confirmSms(sms.current, code);
        }
        if (step === 'profile' && !terms) throw new Error('Please accept the Terms and the paper-trading notice');
        return finishFirebase(via);
      }
      const body = signup || step === 'profile'
        ? { contact, code, name, acceptTerms: terms, invite, password: password || undefined }
        : { contact, code };
      const r = await api.post<{ needsProfile?: boolean; user?: Me }>('/auth/verify', body);
      if (r.needsProfile) {
        setStep('profile');
        return;
      }
      onDone(r.user!);
      goBack();
    });

  const passwordLogin = () =>
    run(async () => {
      const r = await api.post<{ user: Me }>('/auth/password', { contact, password });
      onDone(r.user);
      goBack();
    });

  const submit = (e: React.FormEvent) => {
    e.preventDefault();
    if (!signup && method === 'password') return passwordLogin();
    if (step === 'contact') return sendCode();
    return verify();
  };

  const profileFields = (
    <>
      {!(step === 'profile' && (via === 'google' || via === 'facebook')) && (
        <div className="field">
          <label htmlFor="name">Your name</label>
          <input id="name" className="input" value={name} onChange={(e) => setName(e.target.value)} autoComplete="name" maxLength={60} />
        </div>
      )}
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

        {step === 'contact' && (config?.google || config?.facebook) && fb && (
          <>
            {config?.google && (
              <button type="button" className="btn google-btn" onClick={google} disabled={busy}>
                <GoogleIcon /> Continue with Google
              </button>
            )}
            {config?.facebook && (
              <button type="button" className="btn facebook-btn" onClick={facebook} disabled={busy}>
                <FacebookIcon /> Continue with Facebook
              </button>
            )}
            <p className="small faint" style={{ margin: '8px 0 0', textAlign: 'center' }}>
              By continuing, you agree to the <Link to="/terms" target="_blank">Terms</Link> and{' '}
              <Link to="/privacy" target="_blank">Privacy policy</Link>, and understand DownStocks is paper trading with virtual money.
            </p>
            <div className="or"><span>or</span></div>
          </>
        )}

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
            <p className="note">We sent a 6-digit code to <b>{sentTo}</b>{via === 'phone' ? ' by SMS' : ''}. It works for 5 minutes.</p>
            <div className="field">
              <label htmlFor="code">Code</label>
              <input id="code" className="input code" value={code} onChange={(e) => setCode(e.target.value.replace(/\D/g, '').slice(0, 6))}
                inputMode="numeric" autoComplete="one-time-code" placeholder="••••••" autoFocus />
            </div>
            {signup && via === 'email' && (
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
            <p className="note">
              {via === 'google' || via === 'facebook'
                ? <>Welcome! Accept the terms below to create your free account with <b>{sentTo}</b>.</>
                : <>There's no account for <b>{sentTo}</b> yet. Add your name to create one. Your code still works.</>}
            </p>
            {profileFields}
          </div>
        )}

        {error && <div className="note err" style={{ marginTop: 10 }}>{error}</div>}
        <div id="recaptcha-box" />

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

function GoogleIcon() {
  return (
    <svg width="18" height="18" viewBox="0 0 48 48" aria-hidden="true">
      <path fill="#FFC107" d="M43.6 20.5H42V20H24v8h11.3C33.7 32.7 29.2 36 24 36c-6.6 0-12-5.4-12-12s5.4-12 12-12c3.1 0 5.8 1.2 7.9 3.1l5.7-5.7C34 6.1 29.3 4 24 4 12.9 4 4 12.9 4 24s8.9 20 20 20 20-8.9 20-20c0-1.3-.1-2.4-.4-3.5z" />
      <path fill="#FF3D00" d="m6.3 14.7 6.6 4.8C14.7 15.1 19 12 24 12c3.1 0 5.8 1.2 7.9 3.1l5.7-5.7C34 6.1 29.3 4 24 4 16.3 4 9.7 8.3 6.3 14.7z" />
      <path fill="#4CAF50" d="M24 44c5.2 0 9.9-2 13.4-5.2l-6.2-5.2C29.2 35.1 26.7 36 24 36c-5.2 0-9.6-3.3-11.3-8l-6.5 5C9.5 39.6 16.2 44 24 44z" />
      <path fill="#1976D2" d="M43.6 20.5H42V20H24v8h11.3c-.8 2.2-2.2 4.2-4.1 5.6l6.2 5.2C37 39.2 44 34 44 24c0-1.3-.1-2.4-.4-3.5z" />
    </svg>
  );
}

function FacebookIcon() {
  return (
    <svg width="18" height="18" viewBox="0 0 24 24" aria-hidden="true">
      <path fill="#fff" d="M24 12a12 12 0 1 0-13.9 11.9v-8.4H7.1V12h3V9.4c0-3 1.8-4.7 4.5-4.7 1.3 0 2.7.2 2.7.2v2.9h-1.5c-1.5 0-2 .9-2 1.9V12h3.4l-.5 3.5h-2.9v8.4A12 12 0 0 0 24 12z" />
    </svg>
  );
}
