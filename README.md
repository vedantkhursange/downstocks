# DownStocks

A paper-trading platform for Indian markets. Practise intraday, delivery and F&O trades against live NSE prices with virtual money: no broker account and nothing real at stake.

Built with **Java 21 + Spring Boot 3** and **React + TypeScript**.

> Paper trading only. DownStocks never places real orders. It is a learning project, not investment advice, and is not affiliated with any broker or exchange.

## Features

- **Watchlists:** several named lists of up to 100 symbols each, with live prices. Search stocks, indices, futures and options, and press `/` to focus search.
- **Charts:** candlesticks from 1-minute to weekly with volume, session VWAP and EMA 20. Your fills appear as buy/sell markers, and open orders and positions as lines.
- **Drawing tools:** trend line, ray, extended line, horizontal line and ray, vertical line, parallel channel, rectangle, Fibonacci retracement, measure, arrow and text notes.
  - Drawings are anchored to time and price, so they stay put when you pan, zoom or change interval. They are saved per stock in the database with your orders and trades, so they survive restarts and appear in any browser.
  - Select a drawing to drag it or its handles, change its colour or delete it. Undo works with Ctrl/Cmd+Z, and a magnet snaps points to candle open/high/low/close.
  - **Long and short position tools** draw entry, stop and target zones with R:R and the quantity for ₹500 risk. "Buy/Sell with this plan" opens a pre-filled bracket order.
- **Orders:** Market, Limit, SL and SL-M for Intraday (MIS), Delivery (CNC) and Carry forward (NRML). After-market orders queue for the next session. You can modify and cancel.
- **Bracket orders:** attach a stop-loss and a target to an entry. Both are placed when the entry fills, and one cancels the other, so a leftover exit never opens an accidental position.
- **Risk tools:** risk/reward in the order ticket, "size by risk" (₹ risk → quantity), and margin and charges previews.
- **Positions and holdings:** realised and unrealised P&L. Intraday positions square off automatically at 15:20. Delivery buys become holdings (T1 shown on the buy day).
- **Funds:** start with ₹1,00,000 and add or withdraw virtual money at any time.
- **Realistic costs:** brokerage, STT, exchange fees, SEBI fee, stamp duty and GST on every fill, plus a simple margin model (5× intraday equity, futures and option margins).
- **F&O:** futures and options for every NSE underlying, with an option chain showing LTP, OI, volume, IV and Greeks (Black–Scholes, computed locally), ATM strike, PCR and max pain.
- **Scanner:** about 140 liquid NSE stocks. Shows relative volume against the same time on earlier days, turnover, distance from VWAP, trend, key levels, and a **flag detector** (a push on heavy volume followed by a quiet box above VWAP).
- **Auto-trader:** paper-trades the flag breakout by fixed rules:
  1. Wait for a 5-minute candle to **close** above the box on 2× the quiet volume.
  2. Buy only below a no-chase level.
  3. Place the stop below the box and the target at 1.5R.
  4. Risk about ₹500 per trade.
  5. Take one trade a day, with no entries after 14:30.

  Every decision is written to a log.
- **Journal:** every bracket order opens a journal entry, which is settled automatically with P&L after charges and the R multiple. You can add notes and mark whether the rules were followed. It tracks progress toward a 30-trade checklist before real money.
- **Practice mode:** set prices by hand to rehearse fills while the market is closed.
- **Layout and themes:** dark and light themes, with responsive layouts for desktop, tablet and phone.

## Run it

Requirements: Java 21+, Maven, and Node 18+.

```bash
./run.sh            # builds on first run, then serves http://localhost:8090
./run.sh --build    # rebuild after changing code
./stop.sh
```

Log in with `trader` / `downstocks`. To change the login, create `data/local.properties`:

```properties
downstocks.user=yourname
downstocks.password=a-long-password
downstocks.starting-funds=100000
```

You stay logged in on a browser for 30 days. All data (orders, fills, journal, settings) lives in an H2 database under `data/`, which is git-ignored.

To try orders while the market is closed, run in practice mode with a separate database:

```bash
cd backend && DOWNSTOCKS_DATA=../.cache/practice java -jar target/downstocks-0.1.0.jar \
  --server.port=8091 --downstocks.ignore-market-hours=true
```

For frontend development, run `npm run dev` in `frontend/`. Vite serves on port 5173 and proxies `/api` to 8090.

## Market data

| Data | Source |
|---|---|
| Stock and index prices (near real time) | Yahoo Finance chart API |
| Chart candles, F&O prices and OI | Upstox public candle API (no login needed) |
| Instrument list, lot and tick sizes | Upstox instruments master (downloaded daily) |

These are free public endpoints with no guarantees. Prices can lag a little and may be unavailable at times. Respect each provider's terms if you build on this.

## How it is built

```
backend/   Spring Boot app (port 8090)
  market/    instruments, quotes, candles, watchlists, market hours
  trading/   orders, matching engine, positions, charges, margin, funds
  journal/   trade journal and stats
  scanner/   intraday scanner, flag detector, auto-trader
  options/   option chain and Greeks
  web/       REST API and single-page-app routing
frontend/  React + TypeScript (Vite), charts with TradingView Lightweight Charts
```

- **Matching engine:** runs every second during market hours, 09:15–15:30 IST.
  - Market orders fill at the last price.
  - Limit orders fill when the price crosses them.
  - SL and SL-M orders wait for their trigger, then fill as a limit or market order.
- **Positions:** rebuilt from fills with average-cost accounting.
- **Fills:** all state changes go through one lock, so the engine and the API never race.

## Tests

```bash
cd backend && mvn test                              # unit tests: accounting, charges, margin, Greeks, flag detector
cd backend && mvn test -Dtest=ReplayTest -Dreplay=true   # replays the auto-trader rules on the last 5 sessions
```

The replay test is the honest check on the strategy. On 11–18 Nov 2026, the raw rules fired 73 times across the scanner list, with a 40% win rate and an average of −0.14R before charges. That is not an edge, and finding that out without risking money is the point of paper trading.

## Licence

MIT
