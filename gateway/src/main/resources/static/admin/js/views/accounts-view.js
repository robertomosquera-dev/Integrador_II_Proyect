import { getAccount, credit, movements, productHistory } from '../api/accounts-api.js';
import { openRealtime, snapshotStream } from '../api/realtime.js';
import { getToken, hasPermission, sessionEvents } from '../auth/session.js';
import { creditBody } from '../utils/validation.js';
import { el, field, message, show, table } from '../utils/dom.js';
export function accountsView(root, owner, id) {
  const feedback = message(), products = el('div'), selected = el('select', { id: 'product', name: 'product', 'aria-describedby': 'credit-feedback', required: true });
  const amount = field('Importe del abono de pruebas', 'amount', '', { required: true, inputmode: 'decimal', 'aria-describedby': 'credit-feedback', autocomplete: 'off', placeholder: 'Ejemplo: 10.0001' });
  const button = el('button', { type: 'submit', text: 'Confirmar abono de pruebas', disabled: true }), creditMessage = message('credit-feedback');
  const chosen = el('p', { id: 'selected-product', class: 'muted', text: 'Selecciona explícitamente el producto receptor.' });
  const form = el('form', { id: 'credit-form', class: 'sandbox' }, el('h3', { text: 'Financiación de desarrollo' }),
    el('p', { text: 'Abono de pruebas. No es una transferencia y no debita otra cuenta.' }), el('label', { for: 'product', text: 'Producto que recibirá el abono' }), selected, chosen, amount.node, button, creditMessage);
  const history = el('div'), refresh = el('button', { type: 'button', class: 'secondary', text: 'Consultar saldo y movimientos', onclick: () => load(true) });
  const historyTitle = el('h3', { text: 'Últimos movimientos administrativos (globales)' });
  const streamStatus = message();
  root.append(feedback, products, refresh, form, historyTitle, streamStatus, history);
  let account, pending = false, uncertain = false, unavailable = false, loading = false;
  let watch, refreshTimer, refreshPending = false;

  const movementKey = movement => movement.movementId ?? movement.id;

  function renderHistory(rows) {
    const ordered = [...rows].sort((a, b) => String(b.createdAt).localeCompare(String(a.createdAt))
      || String(movementKey(b)).localeCompare(String(movementKey(a))));
    history.replaceChildren(ordered.length ? table(['Operación', 'Tipo', 'Importe', 'Saldo posterior'],
      ordered.slice(0, 20).map(m => el('tr', {}, el('td', { text: m.operationId }), el('td', { text: m.operationType }),
        el('td', { text: m.amount }), el('td', { text: m.balanceAfter })))) : el('p', { text: 'Sin movimientos disponibles.' }));
  }

  async function recover(current) {
    const generation = current.stream.begin();
    try {
      const page = await productHistory(id, current.product);
      if (watch === current && root.isConnected) current.stream.snapshot(generation, page.content);
    } catch (error) {
      if (watch === current) show(streamStatus, error.message, true);
    }
  }

  function stopWatching() {
    watch?.stop();
    watch = undefined;
    clearTimeout(refreshTimer);
  }

  function dispose() {
    stopWatching();
    observer.disconnect();
    sessionEvents.removeEventListener('change', dispose);
  }

  const observer = new MutationObserver(() => { if (!root.isConnected) dispose(); });
  observer.observe(document.body, { childList: true, subtree: true });
  sessionEvents.addEventListener('change', dispose);

  function selectProduct() {
    const product = selected.value;
    if (watch?.product === product) return;
    stopWatching();
    if (!product || !hasPermission('admins.read')) {
      historyTitle.textContent = 'Últimos movimientos administrativos (globales)';
      show(streamStatus, '');
      if (!loading) void load();
      return;
    }
    historyTitle.textContent = 'Movimientos del producto seleccionado';
    history.replaceChildren();
    show(streamStatus, 'Conectando con los movimientos…');
    const current = { product, stream: snapshotStream(movementKey, renderHistory), stop: () => {} };
    watch = current;
    void recover(current);
    current.stop = openRealtime({
      path: '/ws/account', token: getToken,
      destinations: ['/user/queue/admin-movements'],
      async ready(send) {
        if (watch !== current) return;
        await send('/app/admin/products/observe', { productId: product });
        if (watch !== current) return;
        show(streamStatus, '');
        await recover(current);
      },
      message(destination, event) {
        if (watch !== current || event.eventType !== 'PRODUCT_MOVEMENT_CREATED' || event.data.productId !== product) return;
        current.stream.message({ ...event.data, createdAt: event.occurredAt });
        clearTimeout(refreshTimer);
        refreshTimer = setTimeout(() => {
          if (watch !== current || !root.isConnected) return;
          if (loading) refreshPending = true;
          else void load(false, false);
        }, 250);
      },
      state(status) {
        if (watch !== current) return;
        current.stream.begin();
        show(streamStatus, status === 'denied' ? 'Sin autorización para el canal en vivo. Puedes consultar por HTTP.'
          : 'Conexión en tiempo real interrumpida. Puedes consultar por HTTP.');
      },
    });
  }
  function updateChoice() {
    const product = account?.products.find(p => p.id === selected.value);
    chosen.textContent = product ? `Titular: ${owner().names} ${owner().surnames} · Producto: ${product.alias} (${product.id}) · ${product.currency} · Saldo: ${product.balance}` : 'Selecciona explícitamente el producto receptor.';
    button.disabled = pending || loading || uncertain || unavailable || !hasPermission('users.status.manage') || !product || product.status !== 'ACTIVE';
    if (!hasPermission('users.status.manage')) show(creditMessage, 'No tienes permiso para abonar.');
  }
  selected.addEventListener('change', () => { updateChoice(); selectProduct(); });
  async function load(reconcile = false, reloadHistory = true) {
    if (loading) return; loading = true; refresh.disabled = true; updateChoice(); show(feedback, 'Consultando cuenta y productos…');
    try {
      const result = await getAccount(id); if (!root.isConnected) return;
      const chosenProduct = selected.value;
      account = result;
      products.replaceChildren(el('p', { text: `Cuenta: ${account.id} · Estado: ${account.status}` }), account.products.length ? table(['Producto', 'Alias', 'Estado', 'Moneda', 'Saldo'], account.products.map(p => el('tr', {}, el('td', { text: p.type }), el('td', { text: p.alias }), el('td', { text: p.status }), el('td', { text: p.currency }), el('td', { text: p.balance })))) : el('p', { text: 'Este titular no tiene productos.' }));
      selected.replaceChildren(el('option', { value: '', text: 'Selecciona un producto' }), ...account.products.map(p => el('option', { value: p.id, text: `${p.type} · ${p.alias} · ${p.id}` })));
      selected.value = account.products.some(p => p.id === chosenProduct) ? chosenProduct : '';
      selectProduct();
      show(feedback, 'Cuenta actualizada.');
      if (reloadHistory) {
        if (watch) await recover(watch);
        else {
          try {
            const page = await movements();
            if (!watch && root.isConnected) renderHistory(page.content);
          } catch (error) {
            if (!watch) history.replaceChildren(el('p', { class: 'error', text: error.message }));
          }
        }
      }
      if (reconcile && uncertain) { uncertain = false; show(creditMessage, 'Saldo consultado. Revisa los movimientos antes de decidir si corresponde otro abono.'); }
    } catch (error) { show(feedback, error.message, true); }
    finally {
      loading = false; refresh.disabled = false; updateChoice();
      if (refreshPending && root.isConnected) {
        refreshPending = false;
        void load(false, false);
      }
    }
  }
  form.addEventListener('submit', async event => {
    event.preventDefault(); if (pending || loading || uncertain || unavailable || !form.reportValidity()) return;
    let body;
    try { body = creditBody(amount.input.value); } catch (error) { show(creditMessage, error.message, true); return; }
    const product = account?.products.find(p => p.id === selected.value); if (!product) return;
    if (!window.confirm(`¿Abonar ${amount.input.value.trim()} ${product.currency} a ${owner().names} ${owner().surnames}, producto ${product.alias} (${product.id})?`)) return;
    pending = true; selected.disabled = true; amount.input.disabled = true; updateChoice(); show(creditMessage, 'Abono pendiente de respuesta…');
    try { const updated = await credit(product.id, amount.input.value); show(creditMessage, `Abono confirmado. Saldo informado por Account: ${updated.balance} ${updated.currency}.`); amount.input.value = ''; await load(); }
    catch (error) {
      uncertain = error.uncertain;
      if (error.status === 404) { unavailable = true; show(creditMessage, 'El abono de desarrollo no está disponible. Puede estar deshabilitado en este entorno.', true); }
      else show(creditMessage, error.message, true);
    } finally { pending = false; selected.disabled = false; amount.input.disabled = false; updateChoice(); }
  });
  load();
}
