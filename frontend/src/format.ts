// Indian number formatting helpers.

const inr = new Intl.NumberFormat('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
const inr0 = new Intl.NumberFormat('en-IN', { maximumFractionDigits: 0 });

export function money(v: number | null | undefined, digits = 2): string {
  if (v == null || Number.isNaN(v)) return '–';
  return digits === 0 ? inr0.format(v) : inr.format(v);
}

export function rupees(v: number | null | undefined, digits = 2): string {
  if (v == null || Number.isNaN(v)) return '–';
  return `${v < 0 ? '-' : ''}₹${money(Math.abs(v), digits)}`;
}

export function signed(v: number | null | undefined, digits = 2): string {
  if (v == null || Number.isNaN(v)) return '–';
  return `${v > 0 ? '+' : v < 0 ? '-' : ''}${money(Math.abs(v), digits)}`;
}

export function pct(v: number | null | undefined): string {
  if (v == null || Number.isNaN(v)) return '–';
  return `${v > 0 ? '+' : ''}${v.toFixed(2)}%`;
}

export function tone(v: number | null | undefined): string {
  if (v == null || v === 0) return '';
  return v > 0 ? 'up' : 'down';
}

export function compact(v: number | null | undefined): string {
  if (v == null) return '–';
  const a = Math.abs(v);
  if (a >= 1e7) return `${(v / 1e7).toFixed(2)} Cr`;
  if (a >= 1e5) return `${(v / 1e5).toFixed(2)} L`;
  if (a >= 1e3) return `${(v / 1e3).toFixed(1)}k`;
  return String(v);
}

export function time(iso: string | number): string {
  const d = new Date(iso);
  return d.toLocaleTimeString('en-IN', { hour: '2-digit', minute: '2-digit', second: '2-digit', hour12: false, timeZone: 'Asia/Kolkata' });
}

export function date(iso: string | number): string {
  return new Date(iso).toLocaleDateString('en-IN', { day: '2-digit', month: 'short', year: 'numeric', timeZone: 'Asia/Kolkata' });
}

export function expiryLabel(ms: number | null | undefined): string {
  if (!ms) return '';
  return new Date(ms).toLocaleDateString('en-IN', { day: '2-digit', month: 'short', year: '2-digit', timeZone: 'Asia/Kolkata' });
}

export const PRODUCT_LABEL: Record<string, string> = { MIS: 'Intraday', CNC: 'Delivery', NRML: 'Carry forward' };
export const TYPE_LABEL: Record<string, string> = { MARKET: 'Market', LIMIT: 'Limit', SL: 'SL', SLM: 'SL-M' };
export const STATUS_LABEL: Record<string, string> = {
  OPEN: 'Open',
  TRIGGER_PENDING: 'Trigger pending',
  COMPLETE: 'Executed',
  CANCELLED: 'Cancelled',
  REJECTED: 'Rejected',
};
