import { getToken, clearSession } from '../auth/session.js';
export class ApiError extends Error {
  constructor(message, status = 0, uncertain = false) { super(message); this.status = status; this.uncertain = uncertain; }
}
export async function request(path, { method = 'GET', body, auth = true } = {}) {
  if (!/^\/api\/(user|account)\//.test(path)) throw new Error('Ruta API no permitida.');
  const headers = { Accept: 'application/json' }, token = auth ? getToken() : null;
  if (token) headers.Authorization = `Bearer ${token}`;
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  const writing = !['GET', 'HEAD'].includes(method);
  let response;
  try {
    response = await fetch(path, { method, headers, credentials: 'omit', signal: AbortSignal.timeout(30000),
      body: body === undefined ? undefined : typeof body === 'string' ? body : JSON.stringify(body) });
  } catch {
    throw new ApiError(writing ? 'Se perdió la comunicación. La operación puede haberse ejecutado. Consulta el estado antes de volver a enviarla.' : 'No se pudo conectar. Puedes volver a consultar.', 0, writing);
  }
  let data = null, invalid = false;
  let text;
  try { text = await response.text(); }
  catch { throw new ApiError('Se perdió la respuesta. Consulta el estado antes de reenviar.', 0, writing); }
  if (text) { try { data = JSON.parse(text.replace(/("(?:balance|balanceAfter|amount)"\s*:\s*)(-?\d+(?:\.\d+)?(?:[eE][+-]?\d+)?)/g, '$1"$2"')); } catch { invalid = true; } }
  if (response.status === 401 && auth && getToken() === token) clearSession('La sesión venció o ya no es válida. Inicia sesión de nuevo.');
  if (!response.ok) {
    let message = data?.message || data?.detail;
    if (Array.isArray(message)) message = message.map(item => `${item.loc?.slice(1).join('.') || 'Campo'}: ${item.msg}`).join('\n');
    if (response.status === 403) message = 'No tienes permiso para realizar esta acción.';
    if (response.status === 401) message = auth ? 'Debes iniciar sesión de nuevo.' : 'Credenciales incorrectas o cuenta no disponible.';
    const uncertain = writing && response.status >= 500;
    if (uncertain) message = 'No se pudo confirmar el resultado. La operación puede haberse ejecutado. Consulta antes de reenviarla.';
    throw new ApiError(typeof message === 'string' ? message : `La operación no está disponible (HTTP ${response.status}).`, response.status, uncertain);
  }
  if (invalid) throw new ApiError('No se pudo interpretar la respuesta. Consulta el estado antes de repetir.', response.status, writing);
  return data;
}
