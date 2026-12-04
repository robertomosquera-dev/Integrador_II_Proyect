let current = null, notice = '', timer;
export const sessionEvents = new EventTarget();
export function clearSession(message = '') {
  current = null; notice = message; clearTimeout(timer);
  sessionEvents.dispatchEvent(new Event('change'));
}
export function acceptToken(token) {
  let claims;
  try {
    const encoded = token.split('.')[1].replace(/-/g, '+').replace(/_/g, '/');
    claims = JSON.parse(new TextDecoder().decode(Uint8Array.from(atob(encoded), c => c.charCodeAt(0))));
  } catch { throw new Error('La respuesta de autenticación no es válida.'); }
  if (claims.principal_type !== 'admin') throw new Error('Esta cuenta no es administrativa.');
  if (!claims.sub || !Array.isArray(claims.permissions) || !(claims.exp * 1000 > Date.now()))
    throw new Error('La sesión no es válida o ha vencido.');
  current = { ...claims, token }; notice = ''; clearTimeout(timer);
  timer = setTimeout(() => clearSession('La sesión venció. Inicia sesión de nuevo.'), Math.min(claims.exp * 1000 - Date.now(), 2147483647));
  timer.unref?.();
  sessionEvents.dispatchEvent(new Event('change'));
}
export function getToken() {
  if (current && current.exp * 1000 <= Date.now()) clearSession('La sesión venció. Inicia sesión de nuevo.');
  return current?.token || null;
}
export function getAdmin() { return current; }
export function getNotice() { return notice; }
export function hasPermission(name) { return Boolean(current?.permissions.includes(name)); }
