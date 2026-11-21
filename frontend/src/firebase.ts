// Mobile OTP and "Sign in with Google" go through Firebase. The SDK is loaded only when someone uses
// one of them, so the rest of the site stays small and fast.
import type { ConfirmationResult } from 'firebase/auth';

export interface FirebaseWeb {
  apiKey: string;
  authDomain: string;
  projectId: string;
  appId: string;
}

async function auth(cfg: FirebaseWeb) {
  const [{ initializeApp, getApps }, fa] = await Promise.all([import('firebase/app'), import('firebase/auth')]);
  const app = getApps()[0] ?? initializeApp(cfg);
  const a = fa.getAuth(app);
  a.languageCode = 'en';
  return { a, fa };
}

/** Opens Google's account picker and returns Firebase's signed proof of the chosen account. */
export async function googleToken(cfg: FirebaseWeb): Promise<string> {
  const { a, fa } = await auth(cfg);
  const provider = new fa.GoogleAuthProvider();
  provider.setCustomParameters({ prompt: 'select_account' });
  try {
    const r = await fa.signInWithPopup(a, provider);
    return await r.user.getIdToken();
  } catch (e) {
    throw new Error(friendly(e));
  }
}

/** Facebook's login window; Firebase returns its signed proof of the account. */
export async function facebookToken(cfg: FirebaseWeb): Promise<string> {
  const { a, fa } = await auth(cfg);
  const provider = new fa.FacebookAuthProvider();
  provider.addScope('email');
  try {
    const r = await fa.signInWithPopup(a, provider);
    return await r.user.getIdToken();
  } catch (e) {
    const code = (e as { code?: string })?.code ?? '';
    if (code.includes('account-exists-with-different-credential')) {
      throw new Error('This email already signs in with Google. Please use Continue with Google.');
    }
    throw new Error(friendly(e));
  }
}

let verifier: { clear: () => void } | null = null;

/** Sends an SMS code to an Indian mobile number (10 digits). An invisible check stops robots. */
export async function sendSms(cfg: FirebaseWeb, tenDigits: string, buttonId: string): Promise<ConfirmationResult> {
  const { a, fa } = await auth(cfg);
  verifier?.clear();
  const v = new fa.RecaptchaVerifier(a, buttonId, { size: 'invisible' });
  verifier = v;
  try {
    return await fa.signInWithPhoneNumber(a, `+91${tenDigits}`, v);
  } catch (e) {
    v.clear();
    verifier = null;
    throw new Error(friendly(e));
  }
}

export async function confirmSms(c: ConfirmationResult, code: string): Promise<string> {
  try {
    const r = await c.confirm(code);
    return await r.user.getIdToken();
  } catch (e) {
    throw new Error(friendly(e));
  }
}

/** A 10-digit Indian mobile number from what was typed, or null if it isn't one. */
export function indianMobile(raw: string): string | null {
  let d = raw.replace(/[\s\-()]/g, '');
  if (d.startsWith('+91')) d = d.slice(3);
  else if (d.startsWith('91') && d.length === 12) d = d.slice(2);
  else if (d.startsWith('0') && d.length === 11) d = d.slice(1);
  return /^[6-9]\d{9}$/.test(d) ? d : null;
}

function friendly(e: unknown): string {
  const code = (e as { code?: string })?.code ?? '';
  if (code.includes('popup-closed') || code.includes('cancelled-popup')) return 'The sign-in window was closed before it finished.';
  if (code.includes('popup-blocked')) return 'Your browser blocked the sign-in window. Allow pop-ups for this site and try again.';
  if (code.includes('invalid-verification-code')) return 'That code is wrong. Check the SMS and try again.';
  if (code.includes('code-expired')) return 'That code has expired. Ask for a new one.';
  if (code.includes('too-many-requests')) return 'Too many attempts. Please wait a while and try again.';
  if (code.includes('invalid-phone-number')) return 'That mobile number looks wrong.';
  if (code.includes('quota-exceeded') || code.includes('billing')) return "Mobile codes aren't available right now. Please use email or Google.";
  if (code.includes('unauthorized-domain')) return "This site isn't allowed to use sign-in yet.";
  return 'Something went wrong. Please try again.';
}
