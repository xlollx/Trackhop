// Where a sign-in's answer goes from trackhop.org/oauth-return (docs/oauth-return.html).

/** A host only a home network answers at: a private, shared (Tailscale) or link-local address, a bare name, a local domain. */
export function atHome(host) {
  const v4 = /^(\d+)\.(\d+)\.\d+\.\d+$/.exec(host);
  if (v4) {
    const a = +v4[1], b = +v4[2];
    return a === 10 || (a === 172 && b >= 16 && b <= 31) || (a === 192 && b === 168) || (a === 100 && b >= 64 && b <= 127) || (a === 169 && b === 254);
  }
  if (host.startsWith('[')) return /^\[(f[cd][0-9a-f]|fe[89ab])[0-9a-f]:/.test(host);
  return !host.includes('.') || /\.(local|lan|internal|home\.arpa)$/.test(host);
}

/**
 * The Trackhop callback written in [state] (random "." base64url(address)): { url, home }, or null when there is none to
 * send an answer to. Anyone can write a state, so only an address at [home] may get the answer without being asked about.
 * Plain http only: a server with https is registered with the service at its own address and never comes by here.
 */
export function relayTarget(state) {
  const dot = (state || '').indexOf('.');
  if (dot < 0) return null;
  try {
    const bytes = Uint8Array.from(atob(state.slice(dot + 1).replace(/-/g, '+').replace(/_/g, '/')), (c) => c.charCodeAt(0));
    const u = new URL(new TextDecoder().decode(bytes));
    if (u.protocol !== 'http:' || u.username || u.password || u.search || u.hash || !u.pathname.endsWith('/callback')) return null;
    return { url: u.href, host: u.host, home: atHome(u.hostname) };
  } catch {
    return null;
  }
}
