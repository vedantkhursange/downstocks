import { useCallback, useEffect, useState } from 'react';
import { Link, NavLink, Navigate, Route, Routes, useLocation, useNavigate } from 'react-router-dom';
import { api, enc, setCurrentUser, setUnauthorizedHandler, type Me } from './api';
import { Disclaimer } from './components/Disclaimer';
import { Logo } from './components/Logo';
import { OrderTicket } from './components/OrderTicket';
import { Toasts } from './components/Toasts';
import { Watchlist } from './components/Watchlist';
import { money, pct, rupees, tone } from './format';
import { AdminPage } from './pages/Admin';
import { AuthPage } from './pages/Auth';
import { AutoTraderPage } from './pages/AutoTrader';
import { ChartPage } from './pages/ChartPage';
import { Dashboard } from './pages/Dashboard';
import { FundsPage } from './pages/Funds';
import { HoldingsPage } from './pages/Holdings';
import { JournalPage } from './pages/Journal';
import { Landing } from './pages/Landing';
import { Privacy, Terms } from './pages/Legal';
import { OptionsPage } from './pages/Options';
import { OrdersPage } from './pages/Orders';
import { PositionsPage } from './pages/Positions';
import { ProfilePage } from './pages/Profile';
import { ScannerPage } from './pages/Scanner';
import { AppProvider, useApp } from './store';

const NAV = [
  ['/', 'Home'],
  ['/orders', 'Orders'],
  ['/positions', 'Positions'],
  ['/holdings', 'Holdings'],
  ['/options', 'Option chain'],
  ['/scanner', 'Scanner'],
  ['/journal', 'Journal'],
  ['/funds', 'Funds'],
] as const;

/**
 * Logged out: only the landing page, sign-up, log-in and legal pages exist. Every trading screen is
 * behind a login, and the server refuses every trading call without a session too.
 */
export default function App() {
  const [me, setMe] = useState<Me | null | undefined>(undefined);
  const location = useLocation();

  const signedIn = useCallback((m: Me | null) => {
    setCurrentUser(m?.id ?? null);
    setMe(m);
  }, []);

  useEffect(() => {
    setUnauthorizedHandler(() => signedIn(null));
    api.get<Me>('/me').then(signedIn).catch(() => signedIn(null));
  }, [signedIn]);

  if (me === undefined) return <div className="boot"><Logo size={40} /></div>;

  if (me === null) {
    return (
      <Routes>
        <Route path="/" element={<Landing />} />
        <Route path="/login" element={<AuthPage mode="login" onDone={signedIn} />} />
        <Route path="/signup" element={<AuthPage mode="signup" onDone={signedIn} />} />
        <Route path="/terms" element={<Terms />} />
        <Route path="/privacy" element={<Privacy />} />
        <Route path="*" element={<Navigate to="/login" replace state={{ from: location.pathname }} />} />
      </Routes>
    );
  }

  return (
    <Routes>
      <Route path="/terms" element={<Terms />} />
      <Route path="/privacy" element={<Privacy />} />
      <Route path="/login" element={<Navigate to="/" replace />} />
      <Route path="/signup" element={<Navigate to="/" replace />} />
      <Route path="*" element={
        <AppProvider>
          <Shell me={me} onMe={signedIn} onLogout={() => signedIn(null)} />
        </AppProvider>
      } />
    </Routes>
  );
}

function Shell({ me, onMe, onLogout }: { me: Me; onMe: (m: Me) => void; onLogout: () => void }) {
  const { status, funds, theme, setTheme } = useApp();
  const [drawer, setDrawer] = useState(false);
  const location = useLocation();
  const navigate = useNavigate();
  useEffect(() => setDrawer(false), [location.pathname]);

  const logout = async () => {
    try {
      await api.post('/auth/logout');
    } catch {
      /* already gone */
    }
    onLogout();
    navigate('/', { replace: true });
  };

  const nav: (readonly [string, string])[] = [...NAV];
  if (status?.autoTrader) nav.splice(7, 0, ['/auto', 'Auto-trader']);
  if (me.role === 'ADMIN') nav.push(['/admin', 'Admin']);
  const session = status?.session ?? 'CLOSED';
  const sessionLabel = session === 'OPEN' ? 'Market open' : session === 'PRE_OPEN' ? 'Pre-open' : session === 'PRACTICE' ? 'Practice mode' : 'Market closed';

  return (
    <div className="app">
      <header className="topbar">
        <button className="icon-btn menu-btn" onClick={() => setDrawer((d) => !d)} aria-label="Watchlist">☰</button>
        <NavLink to="/" className="brand">
          <Logo />
          <span className="word">DownStocks</span>
          <small className="hide-sm">PAPER</small>
        </NavLink>
        <div className="tickers">
          {status?.indices.map((i) => (
            <div key={i.instrumentKey} className="ticker" onClick={() => navigate(`/chart/${enc(i.instrumentKey)}`)}>
              <b>{i.symbol.replace('Nifty ', 'NIFTY ').replace('NIFTY Bank', 'BANKNIFTY')}</b>
              <span className="num">
                {money(i.ltp)} <span className={tone(i.change)}>{pct(i.changePct)}</span>
              </span>
            </div>
          ))}
        </div>
        <nav className="nav">
          {nav.map(([to, label]) => (
            <NavLink key={to} to={to} end={to === '/'}>
              {label}
            </NavLink>
          ))}
        </nav>
        <div className="top-actions">
          <span className={`pill ${session === 'OPEN' ? 'open' : session === 'PRACTICE' ? 'practice' : ''}`} title={status?.time}>
            <span className="dot" />
            <span className="hide-sm">{sessionLabel}</span>
          </span>
          <NavLink to="/funds" className="pill hide-sm" title="Available funds">
            {rupees(funds?.available, 0)}
          </NavLink>
          <button className="icon-btn" onClick={() => setTheme(theme === 'dark' ? 'light' : 'dark')} aria-label="Toggle theme">
            {theme === 'dark' ? '☀' : '☾'}
          </button>
          <Link to="/profile" className="avatar" title={`${me.name}: profile and settings`} aria-label="Profile">
            {me.name.trim().charAt(0).toUpperCase() || '?'}
          </Link>
          <button className="icon-btn" onClick={logout} aria-label="Log out" title="Log out">⎋</button>
        </div>
      </header>

      <div className="body">
        <aside className={`side ${drawer ? 'open' : ''}`}>
          <Watchlist onNavigate={() => setDrawer(false)} />
        </aside>
        <div className={`scrim ${drawer ? 'show' : ''}`} onClick={() => setDrawer(false)} />
        <main className="main">
          <Routes>
            <Route path="/" element={<Dashboard />} />
            <Route path="/chart/:key" element={<ChartPage />} />
            <Route path="/orders" element={<OrdersPage />} />
            <Route path="/positions" element={<PositionsPage />} />
            <Route path="/holdings" element={<HoldingsPage />} />
            <Route path="/options" element={<OptionsPage />} />
            <Route path="/scanner" element={<ScannerPage />} />
            <Route path="/journal" element={<JournalPage />} />
            <Route path="/funds" element={<FundsPage />} />
            {status?.autoTrader && <Route path="/auto" element={<AutoTraderPage />} />}
            <Route path="/profile" element={<ProfilePage me={me} onChange={onMe} onLoggedOut={() => { onLogout(); navigate('/', { replace: true }); }} />} />
            {me.role === 'ADMIN' && <Route path="/admin" element={<AdminPage />} />}
            <Route path="*" element={<div className="page empty"><b>Page not found</b><NavLink to="/">Go home</NavLink></div>} />
          </Routes>
          <Disclaimer compact />
        </main>
      </div>

      <nav className="bottom-nav">
        {nav.map(([to, label]) => (
          <NavLink key={to} to={to} end={to === '/'}>
            {label}
          </NavLink>
        ))}
      </nav>
      <OrderTicket />
      <Toasts />
    </div>
  );
}
