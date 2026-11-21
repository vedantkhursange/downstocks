// Typed client for the DownStocks API. The login session is an HttpOnly cookie the browser sends by
// itself; scripts on the page can't read it. Every request carries X-DownStocks, which the server
// requires on writes so other websites can't submit forms on your behalf.

export interface Me {
  id: number;
  name: string;
  role: 'USER' | 'ADMIN';
  hasPassword: boolean;
  createdAt: string;
  email?: string;
  phone?: string;
}

let currentUserId: number | null = null;
/** Remembered so per-browser caches (like chart drawings) are kept apart for each person. */
export function setCurrentUser(id: number | null) {
  currentUserId = id;
}
export function userScope(): string {
  return currentUserId == null ? 'anon' : `u${currentUserId}`;
}

export class ApiError extends Error {
  constructor(message: string, public status: number) {
    super(message);
  }
}

let onUnauthorized: () => void = () => {};
export function setUnauthorizedHandler(fn: () => void) {
  onUnauthorized = fn;
}

async function call<T>(method: string, path: string, body?: unknown): Promise<T> {
  const headers: Record<string, string> = { 'X-DownStocks': '1' };
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  const res = await fetch(`/api${path}`, {
    method,
    headers,
    cache: 'no-store',
    credentials: 'same-origin',
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  const text = await res.text();
  let data: { error?: string } | null = null;
  try {
    data = text ? JSON.parse(text) : null;
  } catch {
    data = null;
  }
  if (res.status === 401 && !path.startsWith('/auth/')) onUnauthorized();
  if (!res.ok) throw new ApiError(data?.error ?? `Request failed (${res.status})`, res.status);
  return data as T;
}

export const api = {
  get: <T>(p: string) => call<T>('GET', p),
  post: <T>(p: string, b?: unknown) => call<T>('POST', p, b ?? {}),
  patch: <T>(p: string, b: unknown) => call<T>('PATCH', p, b),
  put: <T>(p: string, b: unknown) => call<T>('PUT', p, b),
  del: <T>(p: string) => call<T>('DELETE', p),
};

export const enc = encodeURIComponent;

// ---------------------------------------------------------------- types

export type InstrumentType = 'EQ' | 'INDEX' | 'FUT' | 'CE' | 'PE';
export type Side = 'BUY' | 'SELL';
export type Product = 'MIS' | 'CNC' | 'NRML';
export type OrderType = 'MARKET' | 'LIMIT' | 'SL' | 'SLM';
export type OrderStatus = 'OPEN' | 'TRIGGER_PENDING' | 'COMPLETE' | 'CANCELLED' | 'REJECTED';

export interface Instrument {
  instrumentKey: string;
  symbol: string;
  name: string;
  segment: string;
  type: InstrumentType;
  lotSize: number;
  tick: number;
  expiry: number | null;
  strike: number | null;
  underlying: string | null;
  exchange: string;
}

export interface QuoteView extends Instrument {
  ltp?: number;
  prevClose?: number;
  change?: number;
  changePct?: number;
  open?: number;
  high?: number;
  low?: number;
  volume?: number;
  oi?: number;
  updated?: number;
}

export interface Status {
  session: 'OPEN' | 'CLOSED' | 'PRE_OPEN' | 'PRACTICE';
  open: boolean;
  time: string;
  today: string;
  indices: QuoteView[];
  lastEventId: number;
  practiceMode: boolean;
  autoTrader: boolean;
}

export interface Watchlist {
  id: number;
  name: string;
  position: number;
  keys: string[];
}

export interface Order {
  id: number;
  createdAt: string;
  updatedAt: string;
  tradeDate: string;
  instrumentKey: string;
  symbol: string;
  instrumentType: InstrumentType;
  lotSize: number;
  side: Side;
  product: Product;
  orderType: OrderType;
  status: OrderStatus;
  qty: number;
  price: number;
  triggerPrice: number;
  filledQty: number;
  avgPrice: number;
  message: string | null;
  amo: boolean;
  stopLoss: number;
  target: number;
  groupId: string | null;
  tag: string;
}

export interface Trade {
  id: number;
  orderId: number;
  time: string;
  tradeDate: string;
  instrumentKey: string;
  symbol: string;
  instrumentType: InstrumentType;
  side: Side;
  product: Product;
  qty: number;
  price: number;
  charges: number;
  realisedPnl: number;
  groupId: string | null;
  tag: string;
}

export interface Position {
  instrumentKey: string;
  symbol: string;
  instrumentType: InstrumentType;
  product: Product;
  netQty: number;
  avgPrice: number;
  buyQty: number;
  buyAvg: number;
  sellQty: number;
  sellAvg: number;
  ltp: number;
  changePct: number;
  realised: number;
  unrealised: number;
  pnl: number;
  charges: number;
  lotSize: number;
  groupId: string | null;
}

export interface Holding {
  instrumentKey: string;
  symbol: string;
  qty: number;
  t1Qty: number;
  avgPrice: number;
  ltp: number;
  prevClose: number;
  invested: number;
  current: number;
  pnl: number;
  pnlPct: number;
  dayPnl: number;
  dayPct: number;
}

export interface Funds {
  cash: number;
  usedMargin: number;
  blockedForOrders: number;
  available: number;
  totalAdded: number;
  realisedToday: number;
  chargesToday: number;
  unrealised: number;
  holdingsValue: number;
}

export interface FundTxn {
  id: number;
  time: string;
  kind: string;
  amount: number;
  balanceAfter: number;
  note: string;
}

export interface Candle {
  t: number;
  o: number;
  h: number;
  l: number;
  c: number;
  v: number;
  oi: number;
}

export interface EventItem {
  id: number;
  time: number;
  level: 'info' | 'success' | 'warn' | 'error';
  text: string;
  orderId: number | null;
}

export interface JournalEntry {
  id: number;
  createdAt: string;
  tradeDate: string;
  groupId: string | null;
  instrumentKey: string;
  symbol: string;
  side: Side;
  setup: string;
  plan: string | null;
  entry: number;
  stop: number;
  target: number;
  qty: number;
  plannedRisk: number;
  status: 'PLANNED' | 'OPEN' | 'CLOSED' | 'SKIPPED';
  pnl: number;
  charges: number;
  rMultiple: number;
  rulesFollowed: boolean | null;
  notes: string | null;
}

export interface JournalStats {
  planned: number;
  taken: number;
  closed: number;
  wins: number;
  losses: number;
  skipped: number;
  winRate: number;
  avgR: number;
  netPnl: number;
  totalCharges: number;
  rulesFollowedPct: number;
  target: number;
  ready: boolean;
}

export interface Flag {
  boxStart: string;
  boxBars: number;
  boxHigh: number;
  boxLow: number;
  breakout: number;
  stop: number;
  entry: number;
  target: number;
  pushPct: number;
  volumeRatio: number;
  quietVolume: number;
  triggerVolume: number;
  qtyFor500: number;
}

export interface ScanRow {
  symbol: string;
  instrumentKey: string | null;
  last: number;
  changePct: number;
  relVolume: number;
  turnoverCr: number;
  vsVwapPct: number;
  trendBars: number;
  vwap: number;
  orHigh: number;
  orLow: number;
  prevHigh: number;
  prevLow: number;
  dayHigh: number;
  dayLow: number;
  rangePos: number;
  time: string;
  flag: Flag | null;
}

export interface ScanResult {
  scannedAt: number;
  session: string;
  count: number;
  rows: ScanRow[];
  errors: string[];
}

export interface OptionSide {
  instrumentKey: string;
  symbol: string;
  ltp: number;
  changePct: number;
  oi: number;
  volume: number;
  iv: number;
  delta: number;
  gamma: number;
  theta: number;
  vega: number;
}

export interface OptionChain {
  underlying: string;
  underlyingKey: string;
  spot: number;
  expiry: number;
  expiryDate: string;
  lotSize: number;
  atm: number;
  pcr: number;
  maxPain: number;
  strikes: { strike: number; call: OptionSide | null; put: OptionSide | null }[];
  futures: { instrumentKey: string; symbol: string; expiry: number; lotSize: number; ltp: number | null }[];
}

export interface OrderPreview {
  price: number;
  value: number;
  margin: number;
  leverage: string;
  chargesTotal: number;
  available: number;
}

/** Indices and popular stocks with live prices; readable without logging in. */
export interface MarketOverview {
  indices: QuoteView[];
  stocks: QuoteView[];
  session: Status['session'];
}

// ---------------------------------------------------------------- trade coach

export interface CoachFlag {
  code: string;
  severity: 'high' | 'medium' | 'low' | 'good';
  title: string;
  detail: string;
}

export interface CoachTrip {
  symbol: string;
  instrumentKey: string;
  product: string;
  direction: 'LONG' | 'SHORT';
  entryTime: string;
  exitTime: string;
  date: string;
  maxQty: number;
  avgEntry: number;
  avgExit: number;
  net: number;
  charges: number;
  holdMinutes: number;
  capitalPct: number;
  stopUsed: boolean;
  rMultiple: number | null;
  score: number;
  flags: CoachFlag[];
}

export interface CoachBucket {
  label: string;
  trades: number;
  wins: number;
  net: number;
}

export interface CoachReport {
  trades: number;
  wins: number;
  losses: number;
  winRate: number;
  net: number;
  charges: number;
  avgWin: number;
  avgLoss: number;
  profitFactor: number;
  expectancy: number;
  maxDrawdown: number;
  bestTrade: number;
  worstTrade: number;
  avgHoldWinMin: number;
  avgHoldLossMin: number;
  stopUsedPct: number;
  score: number;
  grade: string;
  categoryScores: Record<string, number>;
  equity: { time: number; value: number }[];
  daily: { date: string; net: number; trades: number }[];
  byHour: CoachBucket[];
  byWeekday: CoachBucket[];
  bySymbol: CoachBucket[];
  byProduct: CoachBucket[];
  lessons: { code: string; count: number; title: string; why: string; doNext: string }[];
  recent: CoachTrip[];
  openPositions: number;
}
