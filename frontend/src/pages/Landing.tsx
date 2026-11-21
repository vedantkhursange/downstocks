import { useMemo } from 'react';
import { Link } from 'react-router-dom';
import { enc, type QuoteView } from '../api';
import { Disclaimer } from '../components/Disclaimer';
import { Change, MiniChart, Price, TickerTape, useOverview } from '../components/Live';
import { Logo } from '../components/Logo';
import { money, signed, tone } from '../format';

const STEPS = [
  ['Sign up in 30 seconds', 'Just your email and a one-time code. No bank details, no KYC, no payment.'],
  ['Get ₹1,00,000 virtual money', 'Trade real NSE stocks, indices, futures and options at live market prices.'],
  ['Learn from every trade', 'See your profit and loss live, with real charges. Your journal shows what worked.'],
] as const;

const FEATURES = [
  ['📈', 'Live Indian market prices', 'NSE stocks, indices, futures and options, with the charges and margins a real broker would apply.'],
  ['🎯', 'Every order type', 'Market, limit, stop-loss and bracket orders with a target and stop that cancel each other.'],
  ['⏱', 'Intraday, delivery and F&O', 'MIS square-off at 15:20, delivery holdings, carry-forward futures and an option chain with Greeks.'],
  ['✏️', 'Charts and drawing tools', 'Candles from 1 minute to 1 week, trend lines, boxes, Fibonacci and position planners.'],
  ['📓', 'A trading journal', 'Write the plan before the trade, see how it went, and check whether you followed your rules.'],
  ['🔁', 'Mistakes are free', 'Reset your virtual money any time. Nothing you do here touches real money.'],
] as const;

const FAQ = [
  ['What is paper trading?', 'Paper trading means practising buying and selling stocks with virtual money instead of real money. You see real, live prices and real charges, but nothing you do can lose real money, so it is a safe way to learn.'],
  ['Is DownStocks free?', 'Yes. DownStocks is free to use. You get ₹1,00,000 of virtual money when you sign up, and you can reset it any time.'],
  ['Do I need a demat account, KYC or bank details?', 'No. You only need an email address or a Google account. DownStocks never asks for PAN, Aadhaar, bank or card details.'],
  ['Can I paper trade intraday, futures and options?', 'Yes. You can practise intraday (MIS), delivery (CNC), futures and options with market, limit, stop-loss and bracket orders, using live NSE prices.'],
  ['Are the prices real?', 'DownStocks uses live market prices for NSE stocks, indices and F&O, so practice feels like the real market. Prices can occasionally be delayed.'],
  ["Will paper trading profits mean I'll make money with real trading?", 'Not necessarily. Paper trading teaches how orders, margins, charges and risk work, but real trading also involves emotions, slippage and the risk of losing money. DownStocks is for learning, not investment advice.'],
] as const;

const GUIDES = [
  ['/learn/what-is-paper-trading', 'What is paper trading?'],
  ['/learn/how-to-start-paper-trading-india', 'How to start paper trading in India'],
  ['/learn/stop-loss-order-explained', 'Stop-loss orders explained (SL vs SL-M)'],
  ['/learn/intraday-vs-delivery', 'Intraday vs delivery trading'],
  ['/learn/position-sizing-1-percent-rule', 'Position sizing: the 1% rule'],
  ['/learn/options-trading-for-beginners', 'Options trading for beginners'],
  ['/learn/common-beginner-trading-mistakes', '10 common beginner trading mistakes'],
] as const;

const QTY = 10;

/** "If you had bought 10 shares at today's open": a live, honest example of how P&L moves. */
function ExampleTrade({ q }: { q: QuoteView | undefined }) {
  const pnl = q?.ltp != null && q.open ? (q.ltp - q.open) * QTY : undefined;
  return (
    <div className="example-trade">
      <div className="row" style={{ justifyContent: 'space-between' }}>
        <span className="tag buy-tag">BUY</span>
        <span className="small muted">Example · not advice</span>
      </div>
      <div style={{ marginTop: 6 }}>
        <b>{QTY} × {q?.symbol ?? 'RELIANCE'}</b> <span className="muted small">at today's open {money(q?.open)}</span>
      </div>
      <div className="row" style={{ justifyContent: 'space-between', marginTop: 8 }}>
        <span className="small muted">Live P&amp;L</span>
        <b className={`num ${tone(pnl)}`} style={{ fontSize: 18 }}>{pnl == null ? '…' : signed(pnl)}</b>
      </div>
      <div className="small muted">Now {money(q?.ltp)} · updates every few seconds</div>
    </div>
  );
}

export function Landing() {
  const { data } = useOverview(4000);
  const indices = data?.indices ?? [];
  const stocks = data?.stocks ?? [];
  const nifty = indices.find((i) => i.symbol === 'Nifty 50');
  const example = stocks.find((s) => s.symbol === 'RELIANCE') ?? stocks[0];
  const movers = useMemo(() => {
    const priced = stocks.filter((s) => s.changePct != null);
    const up = [...priced].sort((a, b) => b.changePct! - a.changePct!).slice(0, 4);
    const down = [...priced].sort((a, b) => a.changePct! - b.changePct!).slice(0, 4);
    return { up, down };
  }, [stocks]);
  const theme = document.documentElement.dataset.theme;

  return (
    <div className="public landing">
      <header className="public-top">
        <Link to="/" className="brand">
          <Logo />
          <span className="word">DownStocks</span>
          <small>PAPER</small>
        </Link>
        <nav className="row public-nav">
          <Link to="/markets" className="hide-sm">Markets</Link>
          <Link to="/options" className="hide-sm">Option chain</Link>
          <a href="/learn" className="hide-sm">Learn</a>
          <Link to="/login" className="btn ghost">Log in</Link>
          <Link to="/signup" className="btn primary">Sign up free</Link>
        </nav>
      </header>

      <TickerTape quotes={[...indices, ...stocks]} />

      <main className="hero2">
        <div className="hero-copy">
          <span className="pill open"><span className="dot live-dot" /> Free paper trading · Live NSE prices</span>
          <h1>Learn to trade Indian markets <span className="accent-text">without risking a rupee.</span></h1>
          <p className="lead muted">
            DownStocks is a free <b>paper trading</b> app for the Indian stock market. Practise with ₹1,00,000 of virtual money
            on real, live NSE prices: stocks, intraday, futures and options. Learn how margins, charges and stop-losses actually
            work, and let the free Trade Coach review every trade.
          </p>
          <div className="row" style={{ marginTop: 20, flexWrap: 'wrap', gap: 10 }}>
            <Link to="/signup" className="btn primary lg">Start practising free</Link>
            <Link to="/markets" className="btn lg">Explore live markets →</Link>
          </div>
          <p className="small faint" style={{ marginTop: 10 }}>Free for learners. Email sign-up, no bank details.</p>
        </div>

        <div className="terminal card">
          <div className="terminal-h">
            <span className="dots"><i /><i /><i /></span>
            <span className="small muted">Practice terminal · live</span>
          </div>
          <Link to={nifty ? `/chart/${enc(nifty.instrumentKey)}` : '/markets'} className="terminal-quote">
            <div>
              <div className="small muted">NIFTY 50 · 5 min</div>
              <div style={{ fontSize: 22, fontWeight: 800 }}><Price value={nifty?.ltp} /></div>
            </div>
            <div className="small" style={{ textAlign: 'right' }}>
              <Change q={nifty} />
              <div className={`num ${tone(nifty?.change)}`}>{nifty?.change != null ? signed(nifty.change) : ''}</div>
            </div>
          </Link>
          <MiniChart instrumentKey="NSE_INDEX|Nifty 50" height={230} theme={theme} />
          <ExampleTrade q={example} />
        </div>
      </main>

      <section className="landing-section">
        <div className="section-h">
          <h2>Today's market, live</h2>
          <Link to="/markets">See all markets →</Link>
        </div>
        <div className="movers">
          {[...movers.up, ...movers.down].map((q) => (
            <Link key={q.instrumentKey} to={`/chart/${enc(q.instrumentKey)}`} className={`card mover ${tone(q.change)}-edge`}>
              <div className="row" style={{ justifyContent: 'space-between' }}>
                <b>{q.symbol}</b>
                <Change q={q} />
              </div>
              <div style={{ fontSize: 17, fontWeight: 700, marginTop: 4 }}><Price value={q.ltp} /></div>
              <div className="small muted ellipsis">{q.name}</div>
            </Link>
          ))}
          {!stocks.length && <div className="muted">Loading live prices…</div>}
        </div>
        <p className="small muted" style={{ marginTop: 8 }}>Click any stock to open its live chart. No login needed to look around.</p>
      </section>

      <section className="landing-section">
        <div className="section-h"><h2>How it works</h2></div>
        <div className="steps">
          {STEPS.map(([title, text], i) => (
            <div key={title} className="card step">
              <span className="step-n">{i + 1}</span>
              <b>{title}</b>
              <p className="muted">{text}</p>
            </div>
          ))}
        </div>
      </section>

      <section className="landing-section">
        <div className="section-h"><h2>Everything a real trading app has</h2></div>
        <div className="features">
          {FEATURES.map(([icon, title, text]) => (
            <div key={title} className="card feature">
              <span className="feature-i" aria-hidden="true">{icon}</span>
              <b>{title}</b>
              <p className="muted">{text}</p>
            </div>
          ))}
        </div>
      </section>

      <section className="landing-section">
        <div className="section-h"><h2>Paper trading FAQ</h2></div>
        <div className="faq">
          {FAQ.map(([q, a]) => (
            <details key={q} className="card">
              <summary>{q}</summary>
              <p className="muted">{a}</p>
            </details>
          ))}
        </div>
      </section>

      <section className="landing-section">
        <div className="section-h"><h2>Free guides for beginners</h2><a href="/learn">All guides →</a></div>
        <div className="guides">
          {GUIDES.map(([href, title]) => <a key={href} href={href} className="card guide">{title} <span>→</span></a>)}
        </div>
      </section>

      <section className="card cta-band">
        <div>
          <h2 style={{ margin: 0 }}>Make your first practice trade in two minutes.</h2>
          <p className="muted" style={{ margin: '6px 0 0' }}>Free. Virtual money. Real market prices.</p>
        </div>
        <Link to="/signup" className="btn primary lg">Sign up free</Link>
      </section>

      <section className="card honest">
        <h2>What DownStocks is not</h2>
        <ul className="muted">
          <li>It is not a broker. Orders are simulated and never reach an exchange.</li>
          <li>It does not give tips or tell you what to buy. Every decision here is yours to practise.</li>
          <li>Paper profits don't guarantee real ones. Real trading also involves emotions, slippage and risk of loss.</li>
        </ul>
      </section>

      <Disclaimer />
    </div>
  );
}
