import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { api, enc, type EventItem, type Funds, type Instrument, type OrderType, type Product, type QuoteView, type Side, type Status, type Watchlist } from './api';

// ---------------------------------------------------------------- live quotes

type Listener = () => void;

/** One poller for every quote on screen: components register the keys they show. */
class QuoteHub {
  private quotes = new Map<string, QuoteView>();
  private wanted = new Map<string, number>();
  private listeners = new Set<Listener>();
  private timer: number | undefined;

  start() {
    if (this.timer) return;
    const tick = async () => {
      const keys = [...this.wanted.keys()];
      if (keys.length) {
        for (let i = 0; i < keys.length; i += 150) {
          try {
            const list = await api.get<QuoteView[]>(`/quotes?keys=${enc(keys.slice(i, i + 150).join(','))}`);
            for (const q of list) this.quotes.set(q.instrumentKey, q);
          } catch {
            /* keep the last prices */
          }
        }
        this.listeners.forEach((l) => l());
      }
      this.timer = window.setTimeout(tick, 2000);
    };
    this.timer = window.setTimeout(tick, 50);
  }

  stop() {
    window.clearTimeout(this.timer);
    this.timer = undefined;
  }

  want(keys: string[]) {
    keys.forEach((k) => this.wanted.set(k, (this.wanted.get(k) ?? 0) + 1));
    return () =>
      keys.forEach((k) => {
        const n = (this.wanted.get(k) ?? 1) - 1;
        if (n <= 0) this.wanted.delete(k);
        else this.wanted.set(k, n);
      });
  }

  get(key: string) {
    return this.quotes.get(key);
  }

  put(q: QuoteView) {
    this.quotes.set(q.instrumentKey, q);
  }

  subscribe(l: Listener) {
    this.listeners.add(l);
    return () => this.listeners.delete(l);
  }
}

export const quoteHub = new QuoteHub();

export function useQuotes(keys: string[]): Map<string, QuoteView> {
  const [, force] = useState(0);
  const sig = keys.join('|');
  useEffect(() => {
    if (!keys.length) return;
    const release = quoteHub.want(keys);
    const unsub = quoteHub.subscribe(() => force((n) => n + 1));
    return () => {
      release();
      unsub();
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [sig]);
  const out = new Map<string, QuoteView>();
  keys.forEach((k) => {
    const q = quoteHub.get(k);
    if (q) out.set(k, q);
  });
  return out;
}

export function useQuote(key: string | undefined): QuoteView | undefined {
  return useQuotes(key ? [key] : []).get(key ?? '');
}

// ---------------------------------------------------------------- app state

export interface TicketInit {
  instrument: Instrument | QuoteView;
  side: Side;
  product?: Product;
  orderType?: OrderType;
  qty?: number;
  price?: number;
  triggerPrice?: number;
  stopLoss?: number;
  target?: number;
  setup?: string;
  plan?: string;
}

interface Toast extends EventItem {
  local?: boolean;
}

interface AppState {
  status: Status | null;
  funds: Funds | null;
  watchlists: Watchlist[];
  reloadWatchlists: () => Promise<void>;
  refreshFunds: () => void;
  toasts: Toast[];
  toast: (level: Toast['level'], text: string) => void;
  dismiss: (id: number) => void;
  ticket: TicketInit | null;
  openTicket: (t: TicketInit) => void;
  closeTicket: () => void;
  /** Bumps whenever an order event arrives, so tables refetch. */
  version: number;
  theme: 'dark' | 'light';
  setTheme: (t: 'dark' | 'light') => void;
  /** A visitor who is not logged in: market data only, and "Buy"/"Sell" asks them to sign up. */
  guest: boolean;
}

const Ctx = createContext<AppState | null>(null);

export function useApp(): AppState {
  const v = useContext(Ctx);
  if (!v) throw new Error('useApp outside provider');
  return v;
}

function savedTheme(): 'dark' | 'light' {
  try {
    const t = localStorage.getItem('downstocks.theme');
    if (t === 'light' || t === 'dark') return t;
  } catch {
    /* ignore */
  }
  return window.matchMedia?.('(prefers-color-scheme: light)').matches ? 'light' : 'dark';
}

function applyTheme(t: 'dark' | 'light') {
  document.documentElement.dataset.theme = t;
  try {
    localStorage.setItem('downstocks.theme', t);
  } catch {
    /* ignore */
  }
  return t;
}

export function AppProvider({ children, guest = false }: { children: ReactNode; guest?: boolean }) {
  const [status, setStatus] = useState<Status | null>(null);
  const [funds, setFunds] = useState<Funds | null>(null);
  const [watchlists, setWatchlists] = useState<Watchlist[]>([]);
  const [toasts, setToasts] = useState<Toast[]>([]);
  const [ticket, setTicket] = useState<TicketInit | null>(null);
  const [version, setVersion] = useState(0);
  const [theme, setThemeState] = useState<'dark' | 'light'>(() => applyTheme(savedTheme()));
  // Switch the page colours first, then re-render, so the chart reads the new colours when it redraws.
  const setTheme = useCallback((t: 'dark' | 'light') => setThemeState(applyTheme(t)), []);
  const lastEvent = useRef<number | null>(null);
  const localId = useRef(-1);



  const toast = useCallback((level: Toast['level'], text: string) => {
    const id = localId.current--;
    setToasts((t) => [...t.slice(-4), { id, time: Date.now(), level, text, orderId: null, local: true }]);
    window.setTimeout(() => setToasts((t) => t.filter((x) => x.id !== id)), level === 'error' ? 7000 : 4500);
  }, []);

  const dismiss = useCallback((id: number) => setToasts((t) => t.filter((x) => x.id !== id)), []);

  const refreshFunds = useCallback(() => {
    if (guest) return;
    api.get<{ summary: Funds }>('/funds').then((f) => setFunds(f.summary)).catch(() => {});
  }, [guest]);

  const reloadWatchlists = useCallback(async () => {
    if (guest) return;
    setWatchlists(await api.get<Watchlist[]>('/watchlists'));
  }, [guest]);

  useEffect(() => {
    quoteHub.start();
    reloadWatchlists().catch(() => {});
    refreshFunds();
    let alive = true;
    const pollStatus = async () => {
      try {
        const s = await api.get<Status>('/status');
        if (!alive) return;
        setStatus(s);
        s.indices.forEach((q) => quoteHub.put(q));
        if (lastEvent.current === null) lastEvent.current = s.lastEventId;
      } catch {
        /* offline */
      }
    };
    const pollEvents = async () => {
      if (guest || lastEvent.current === null) return;
      try {
        const ev = await api.get<EventItem[]>(`/events?after=${lastEvent.current}`);
        if (!alive || !ev.length) return;
        lastEvent.current = ev[ev.length - 1].id;
        setToasts((t) => [...t, ...ev].slice(-5));
        ev.forEach((e) => window.setTimeout(() => setToasts((t) => t.filter((x) => x.id !== e.id)), 5000));
        setVersion((v) => v + 1);
        refreshFunds();
      } catch {
        /* offline */
      }
    };
    pollStatus();
    const a = window.setInterval(pollStatus, 3000);
    const b = window.setInterval(pollEvents, 1500);
    const c = window.setInterval(refreshFunds, 5000);
    return () => {
      alive = false;
      window.clearInterval(a);
      window.clearInterval(b);
      window.clearInterval(c);
      quoteHub.stop();
    };
  }, [refreshFunds, reloadWatchlists, guest]);

  const value = useMemo<AppState>(
    () => ({
      status,
      funds,
      watchlists,
      reloadWatchlists,
      refreshFunds,
      toasts,
      toast,
      dismiss,
      ticket,
      openTicket: setTicket,
      closeTicket: () => setTicket(null),
      version,
      theme,
      setTheme,
      guest,
    }),
    [status, funds, watchlists, reloadWatchlists, refreshFunds, toasts, toast, dismiss, ticket, version, theme, guest],
  );
  return <Ctx.Provider value={value}>{children}</Ctx.Provider>;
}
