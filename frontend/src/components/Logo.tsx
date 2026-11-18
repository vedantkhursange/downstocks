export function Logo({ size = 26 }: { size?: number }) {
  return (
    <svg width={size} height={size} viewBox="0 0 64 64" aria-hidden="true">
      <rect width="64" height="64" rx="16" fill="#0f766e" />
      <path d="M18 22h28M18 32h18M18 42h10" stroke="#ccfbf1" strokeWidth="5" strokeLinecap="round" />
      <path d="M44 30v16m0 0-6-6m6 6 6-6" stroke="#fbbf24" strokeWidth="5" strokeLinecap="round" strokeLinejoin="round" fill="none" />
    </svg>
  );
}
