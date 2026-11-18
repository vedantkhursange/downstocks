import { useEffect, useState } from 'react';
import { NavLink, Route, Routes, useLocation, useNavigate } from 'react-router-dom';
import { api, enc, getToken, setToken, setUnauthorizedHandler } from './api';
import { Logo } from './components/Logo';
import { OrderTicket } from './components/OrderTicket';
import { Toasts } from './components/Toasts';
import { Watchlist } from './components/Watchlist';
import { money, pct, rupees, tone } from './format';
import { AutoTraderPage } from './pages/AutoTrader';
import { ChartPage } from './pages/ChartPage';
import { Dashboard } from './pages/Dashboard';
import { FundsPage } from './pages/Funds';
import { HoldingsPage } from './pages/Holdings';
import { JournalPage } from './pages/Journal';
import { Login } from './pages/Login';
import { OptionsPage } from './pages/Options';
import { OrdersPage } from './pages/Orders';
import { PositionsPage } from './pages/Positions';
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
  ['/auto', 'Auto-trader'],
  ['/funds', 'Funds'],
] as const;

export default function App() {
  const [authed, setAuthed] = useState(!!getToken());
  useEffect(() => {
    setUnauthorizedHandler(() => {
      setToken(null);
      setAuthed(false);
    });
  }, []);
  if (!authed) return <Login onDone={() => setAuthed(true)} />;
  return (
    <AppProvider>
      <Shell onLogout={() => setAuthed(false)} />
    </AppProvider>
  );
}

function Shell({ onLogout }: { onLogout: () => void }) {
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
    setToken(null);
    onLogout();
  };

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
          {NAV.map(([to, label]) => (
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
            <Route path="/auto" element={<AutoTraderPage />} />
            <Route path="*" element={<div className="page empty"><b>Page not found</b><NavLink to="/">Go home</NavLink></div>} />
          </Routes>
        </main>
      </div>

      <nav className="bottom-nav">
        {NAV.map(([to, label]) => (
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
