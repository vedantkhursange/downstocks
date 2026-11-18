# DownStocks: feature plan

DownStocks is a paper-trading platform for Indian stocks. Everything is simulated: no real orders, no real money. It starts with ₹1,00,000 of virtual funds, and the user can add more at any time.

It works like a modern Indian broker app, with its own original design, name, logo, colours and icons. No code, images, logos or styling are copied from any real broker.

## Where the feature list comes from

The feature list was taken from a read-only look at a broker web app's pages (home, watchlist, orders, positions, holdings, charts) and from two weeks of daily practice trades on MegaBull. Nothing was clicked, ordered or downloaded.

## Layout (common to broker apps)

- **Top bar:** index tickers (NIFTY 50, BANKNIFTY, SENSEX) with change, total P&L, navigation, search, Funds, profile.
- **Left panel:** watchlists in tabs (several lists, 50+ symbols each), live price and change, hover actions (Buy, Sell, Chart, Remove), keyboard shortcut to add a symbol.
- **Main area:** the selected page.

## Pages and features

### Home / Explore
- Trending stocks: most bought, under ₹500, top gainers, top losers (from the paper users' own activity plus market movers).
- Market movers with sector tags.

### Watchlist
- Several named watchlists, reorderable.
- Search by symbol or name (from the Upstox instruments master).
- Live LTP, change and % change.

### Chart
- Candlestick chart with timeframes (1m, 3m, 5m, 15m, 30m, 1h, 1D) and ranges (1D, 5D, 1M, 6M, 1Y, 5Y).
- Indicators: Volume and its SMA, VWAP (session), EMA/SMA, RSI.
- Drawing tools: horizontal line or ray, rectangle (rest box), trend line, text note, arrow markers, and a long/short position tool with R:R.
- Our own trades are marked on the chart automatically (buy and sell arrows).
- Buy and Sell buttons on the chart open the order panel.

### Order panel
- Buy or Sell; product **Intraday (MIS)** or **Delivery (CNC)**.
- Order types: **Market, Limit, SL (stop-limit), SL-M (stop-market)**, with trigger price.
- Quantity, price, a "no chase" max-price helper, and estimated margin and charges.
- **Bracket / OCO exits:** place the stop and target together. When one fills, the other is cancelled automatically. (MegaBull lacks this, and the user had to cancel by hand.)
- Modify and cancel open orders.
- Validation: tick size, price band, enough funds, market hours.

### Orders
- Tabs: Open, Executed/Closed; filters for Delivery and Intraday.
- Columns: time, side, symbol, status, qty, order type, product, price, trigger, LTP.

### Positions
- Total, day, realised and unrealised P&L; P&L graph through the day.
- Columns: symbol, net qty, average price, product, LTP, day P&L, overall P&L.
- Exit position button (cancels its open exit orders first, then sells at market).
- **Automatic intraday square-off at 15:20**, like a real broker.

### Holdings (delivery)
- Current value, invested, total and day P&L; per-stock qty, average, LTP, P&L and %.

### Funds
- Available, used margin, opening balance; **Add funds** (virtual) and a funds history.
- MIS margin (intraday leverage) as a setting.

### Reports and journal (beyond MegaBull)
- Trade book and P&L report by day.
- **Realistic charges:** brokerage, STT, exchange fees, GST, SEBI fee and stamp duty on every trade.
- **Trade journal:** each trade's plan (entry rule, stop, target, risk), result in rupees and in R, and notes.
- **Progress to real money:** trades taken, win rate, average R, rule-following rate, net P&L after costs, against the 30-trade checklist.

### Scanner (from OrderUnlock's scan)
- Intraday scan: change %, relative volume vs the same time on past days, turnover, % vs VWAP, trend count vs VWAP, opening range, previous-day high/low, position in the day's range.

## Market data

The same sources OrderUnlock already uses:

- **Upstox developer API v2** (`api.upstox.com/v2`):
  - Historical and intraday candles work without login.
  - With the user's own developer app (keys in `.env`, never committed), the OAuth login unlocks live quotes and the market-data WebSocket.
- **Upstox instruments master** (`assets.upstox.com/.../NSE.json.gz`) for symbol search, tick size and lot size.
- **Yahoo chart API** as a fallback for candles.

Without a login, the price shown is the latest 1-minute candle, polled every few seconds.

## Paper-trading engine rules

- Market orders fill at LTP. Limit orders fill when price crosses the limit. SL orders trigger at the trigger price, then work as a limit order; SL-M orders trigger, then fill at market.
- Orders only fill during market hours, 09:15–15:30 IST. After-market orders queue until the next open.
- Fills, cancellations and square-offs are saved, so a restart loses nothing.

## Tech stack

- **Backend:** Java 21, Spring Boot 3, Spring Data JPA, H2 database in a file (switchable to PostgreSQL), WebSocket push for prices and order updates, scheduled jobs for order matching and the 15:20 square-off.
- **Frontend:** React + TypeScript (Vite), charts with TradingView's open-source **Lightweight Charts** library (Apache 2.0).
- **Build:** Maven, one command to run both.

### Futures and options (phase 2)
- Index and stock futures and options from the instruments master (NSE_FO): expiry, strike, lot size.
- **Option chain:** pick the underlying and expiry; calls on the left and puts on the right of each strike. Columns: LTP and % change, OI (lakhs) and OI change, volume, IV, Delta, Gamma, Theta, Vega. Highlight the ATM strike, and show max pain, PCR and India VIX.
- Greeks and IV computed locally (Black–Scholes) from LTP, spot, strike, expiry and a fixed risk-free rate.
- Orders in lots (qty = lots × lot size), product **NRML** (carry forward) or **MIS**, with SPAN-like margin estimates for futures and short options; premium for long options.
- Expiry handling: open contracts settle at the last price on expiry day.

### Long-term investing
- Delivery (CNC) buys become holdings the next day (T+1). Average price is kept across buys.
- Holdings P&L, and a portfolio value graph over time.

## Not in scope

- Real orders or real money.
- Commodities and currency.
- Copying any broker's design, logos, images or code.
