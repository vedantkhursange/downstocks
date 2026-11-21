import { useEffect, useRef, useState } from 'react';
import type { ConfirmationResult } from 'firebase/auth';
import { api, type Me } from '../api';
import { confirmSms, indianMobile, sendSms, type FirebaseWeb } from '../firebase';
import { useApp } from '../store';

/** Your details, change your login email, password, log out everywhere, delete account. Mobile numbers return when SMS is set up. */
export function ProfilePage({ me, onChange, onLoggedOut }: { me: Me; onChange: (m: Me) => void; onLoggedOut: () => void }) {
  const { toast } = useApp();
  const [name, setName] = useState(me.name);
  const [current, setCurrent] = useState('');
  const [next, setNext] = useState('');
  const [contact, setContact] = useState('');
  const [code, setCode] = useState('');
  const [codeSent, setCodeSent] = useState(false);
  const [confirm, setConfirm] = useState('');
  const [busy, setBusy] = useState(false);
  const [fb, setFb] = useState<FirebaseWeb | null>(null);
  const sms = useRef<ConfirmationResult | null>(null);
  useEffect(() => {
    api.get<{ phone: boolean; firebase?: FirebaseWeb }>('/auth/config')
      .then((c) => setFb(c.phone && c.firebase && 'apiKey' in c.firebase ? c.firebase : null)).catch(() => {});
  }, []);

  const run = async (fn: () => Promise<void>) => {
    setBusy(true);
    try {
      await fn();
    } catch (e) {
      toast('error', (e as Error).message);
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="page narrow">
      <h1>Profile</h1>

      <section className="card">
        <div className="card-h"><h2>Your details</h2></div>
        <div className="card-b stack">
          <div className="field">
            <label htmlFor="pname">Name</label>
            <div className="row">
              <input id="pname" className="input" value={name} onChange={(e) => setName(e.target.value)} maxLength={60} />
              <button className="btn" disabled={busy || name === me.name} onClick={() => run(async () => {
                onChange(await api.patch<Me>('/me', { name }));
                toast('success', 'Name saved');
              })}>Save</button>
            </div>
          </div>
          <div className="small muted">Email: <b>{me.email ?? 'not added'}</b>{me.phone ? <> · Mobile: <b>{me.phone}</b></> : null}</div>
        </div>
      </section>

      <section className="card">
        <div className="card-h"><h2>{fb ? 'Add or change your email / mobile' : me.email ? 'Change your email' : 'Add your email'}</h2></div>
        <div className="card-b stack">
          <p className="small muted" style={{ margin: 0 }}>We'll send a code to check it's yours.</p>
          <div className="row">
            <input className="input" placeholder={fb ? 'name@example.com or 98765 43210' : 'name@example.com'} value={contact} onChange={(e) => setContact(e.target.value)} />
            <button className="btn" disabled={busy || !contact} onClick={() => run(async () => {
              const mobile = indianMobile(contact);
              if (mobile && fb) {
                sms.current = await sendSms(fb, mobile, 'recaptcha-profile');
                setCodeSent(true);
                toast('info', `Code sent by SMS to +91 ${mobile}`);
                return;
              }
              sms.current = null;
              const r = await api.post<{ sentTo: string }>('/me/contact/code', { contact });
              setCodeSent(true);
              toast('info', `Code sent to ${r.sentTo}`);
            })}>Send code</button>
          </div>
          {codeSent && (
            <div className="row">
              <input className="input code" placeholder="6-digit code" inputMode="numeric" value={code}
                onChange={(e) => setCode(e.target.value.replace(/\D/g, '').slice(0, 6))} />
              <button className="btn primary" disabled={busy || code.length !== 6} onClick={() => run(async () => {
                onChange(sms.current
                  ? await api.post<Me>('/me/contact/phone', { idToken: await confirmSms(sms.current, code) })
                  : await api.post<Me>('/me/contact/verify', { contact, code }));
                setCodeSent(false);
                setCode('');
                setContact('');
                toast('success', 'Saved');
              })}>Verify</button>
            </div>
          )}
          <div id="recaptcha-profile" />
        </div>
      </section>

      <section className="card">
        <div className="card-h"><h2>{me.hasPassword ? 'Change password' : 'Set a password'}</h2></div>
        <div className="card-b stack">
          <p className="small muted" style={{ margin: 0 }}>Optional. Without one you log in with a one-time code each time.</p>
          {me.hasPassword && (
            <input className="input" type="password" placeholder="Current password" value={current} onChange={(e) => setCurrent(e.target.value)} autoComplete="current-password" />
          )}
          <div className="row">
            <input className="input" type="password" placeholder="New password (8+ characters)" value={next} onChange={(e) => setNext(e.target.value)} autoComplete="new-password" />
            <button className="btn" disabled={busy || next.length < 8} onClick={() => run(async () => {
              await api.post('/me/password', { current, next });
              onChange({ ...me, hasPassword: true });
              setCurrent('');
              setNext('');
              toast('success', 'Password saved');
            })}>Save</button>
          </div>
        </div>
      </section>

      <section className="card">
        <div className="card-h"><h2>Security</h2></div>
        <div className="card-b row" style={{ flexWrap: 'wrap' }}>
          <button className="btn" disabled={busy} onClick={() => run(async () => {
            await api.post('/auth/logout-all');
            onLoggedOut();
          })}>Log out on all devices</button>
        </div>
      </section>

      <section className="card danger-zone">
        <div className="card-h"><h2>Delete account</h2></div>
        <div className="card-b stack">
          <p className="small muted" style={{ margin: 0 }}>
            This permanently deletes your account and all your practice orders, trades, journal and watchlists. It can't be undone.
            Type <b>DELETE</b> to confirm.
          </p>
          <div className="row">
            <input className="input" value={confirm} onChange={(e) => setConfirm(e.target.value)} placeholder="DELETE" />
            <button className="btn danger" disabled={busy || confirm !== 'DELETE'} onClick={() => run(async () => {
              await api.del('/me');
              onLoggedOut();
            })}>Delete my account</button>
          </div>
        </div>
      </section>
    </div>
  );
}
