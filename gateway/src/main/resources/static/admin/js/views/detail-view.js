import { getUser, editUser, changeStatus } from '../api/users-api.js';
import { getAccount, credit, movements } from '../api/accounts-api.js';
import { hasPermission } from '../auth/session.js';
import { creditBody, transitions, statusName } from '../utils/validation.js';
import { el, field, message, show, table, busy } from '../utils/dom.js';
export async function detailView(root, id, back) {
  const loading = message(); root.replaceChildren(loading); show(loading, 'Cargando el usuario seleccionado…');
  let user;
  try { user = await getUser(id); } catch (error) { show(loading, error.message, true); return; }
  if (!loading.isConnected) return;
  const title = el('h1', { text: `${user.names} ${user.surnames}`, tabindex: '-1' });
  const section = el('section', {}, el('button', { type: 'button', class: 'secondary', text: 'Volver a usuarios', onclick: back }), title,
    el('p', { class: 'muted', text: `Titular: ${user.id} · Documento: ${user.document} · Correo: ${user.email}` }));
  root.replaceChildren(section); title.focus();
  const names = field('Nombres', 'names', user.names, { required: true, minlength: 1, maxlength: 50 });
  const surnames = field('Apellidos', 'surnames', user.surnames, { required: true, minlength: 1, maxlength: 50 });
  const phone = field('Teléfono', 'phone', user.phone, { required: true, minlength: 1, maxlength: 20 });
  const editMessage = message(), editable = hasPermission('users.status.manage');
  const editButton = el('button', { type: 'submit', text: 'Guardar datos', disabled: !editable });
  const edit = el('form', { id: 'edit-form', class: 'card' }, el('h2', { text: 'Datos permitidos' }), names.node, surnames.node, phone.node, editButton, editMessage);
  for (const input of [names.input, surnames.input, phone.input]) input.disabled = !editable;
  if (!editable) show(editMessage, 'No tienes permiso para editar.');
  let editing = false;
  edit.addEventListener('submit', async event => {
    event.preventDefault(); if (editing || !edit.reportValidity()) return;
    if (![names, surnames, phone].every(f => f.input.value.trim())) { show(editMessage, 'Los campos no pueden estar vacíos.', true); return; }
    editing = true; busy(edit, true);
    try {
      user = await editUser(id, { names: names.input.value.trim(), surnames: surnames.input.value.trim(), phone: phone.input.value.trim() });
      names.input.value = user.names; surnames.input.value = user.surnames; phone.input.value = user.phone;
      title.textContent = `${user.names} ${user.surnames}`; show(editMessage, 'Datos guardados.');
    } catch (error) { show(editMessage, error.message, true); }
    finally { editing = false; busy(edit, false); }
  });
  const badge = el('strong', { id: 'user-status', text: `${statusName(user.status)} (${user.status})` }), stateSelect = el('select', { id: 'new-status', name: 'new_status', required: true });
  const stateMessage = message(), stateButton = el('button', { type: 'submit', text: 'Cambiar estado', disabled: !editable });
  function stateOptions() {
    stateSelect.replaceChildren(el('option', { value: '', text: 'Selecciona una transición' }), ...(transitions[user.status] || []).map(state => el('option', { value: state, text: statusName(state) })));
    stateSelect.disabled = !editable || !(transitions[user.status] || []).length; stateButton.disabled = stateSelect.disabled;
    if (!(transitions[user.status] || []).length) show(stateMessage, 'Este estado no permite otras transiciones.');
  }
  stateOptions();
  const stateForm = el('form', { id: 'status-form', class: 'card' }, el('h2', { text: 'Estado del usuario' }), el('p', {}, 'Estado actual: ', badge), el('label', { for: 'new-status', text: 'Nuevo estado' }), stateSelect, stateButton, stateMessage);
  let changing = false;
  stateForm.addEventListener('submit', async event => {
    event.preventDefault(); if (changing || !stateForm.reportValidity()) return;
    if (!window.confirm(`¿Cambiar a ${user.names} ${user.surnames} de ${user.status} a ${stateSelect.value}?`)) return;
    changing = true; busy(stateForm, true);
    try { await changeStatus(id, stateSelect.value); user = await getUser(id); badge.textContent = `${statusName(user.status)} (${user.status})`; show(stateMessage, 'Estado confirmado.'); }
    catch (error) { show(stateMessage, error.message, true); }
    finally { changing = false; busy(stateForm, false); stateOptions(); }
  });
  section.append(el('div', { class: 'detail-grid' }, edit, stateForm));
  const accountSection = el('section', { class: 'card' }, el('h2', { text: 'Cuenta y productos' })); section.append(accountSection);
  accountView(accountSection, () => user, id);
}

function accountView(root, owner, id) {
  const feedback = message(), products = el('div'), selected = el('select', { id: 'product', name: 'product', required: true });
  const amount = field('Importe del abono de pruebas', 'amount', '', { required: true, inputmode: 'decimal', autocomplete: 'off', placeholder: 'Ejemplo: 10.0001' });
  const button = el('button', { type: 'submit', text: 'Confirmar abono de pruebas', disabled: true }), creditMessage = message();
  const chosen = el('p', { id: 'selected-product', class: 'muted', text: 'Selecciona explícitamente el producto receptor.' });
  const form = el('form', { id: 'credit-form', class: 'sandbox' }, el('h3', { text: 'Financiación de desarrollo' }),
    el('p', { text: 'Abono de pruebas. No es una transferencia y no debita otra cuenta.' }), el('label', { for: 'product', text: 'Producto que recibirá el abono' }), selected, chosen, amount.node, button, creditMessage);
  const history = el('div'), refresh = el('button', { type: 'button', class: 'secondary', text: 'Consultar saldo y movimientos', onclick: () => load(true) });
  root.append(feedback, products, refresh, form, el('h3', { text: 'Últimos movimientos administrativos (globales)' }), el('p', { class: 'muted', text: 'La API no filtra esta consulta por producto. Estos movimientos no son el historial del titular seleccionado.' }), history);
  let account, pending = false, uncertain = false, unavailable = false, loading = false;
  function updateChoice() {
    const product = account?.products.find(p => p.id === selected.value);
    chosen.textContent = product ? `Titular: ${owner().names} ${owner().surnames} · Producto: ${product.alias} (${product.id}) · ${product.currency} · Saldo: ${product.balance}` : 'Selecciona explícitamente el producto receptor.';
    button.disabled = pending || loading || uncertain || unavailable || !hasPermission('users.status.manage') || !product || product.status !== 'ACTIVE';
    if (!hasPermission('users.status.manage')) show(creditMessage, 'No tienes permiso para abonar.');
  }
  selected.addEventListener('change', updateChoice);
  async function load(reconcile = false) {
    if (loading) return; loading = true; refresh.disabled = true; updateChoice(); show(feedback, 'Consultando cuenta y productos…');
    try {
      const current = selected.value; const result = await getAccount(id); if (!root.isConnected) return;
      account = result;
      products.replaceChildren(el('p', { text: `Cuenta: ${account.id} · Estado: ${account.status}` }), account.products.length ? table(['Producto', 'Alias', 'Estado', 'Moneda', 'Saldo'], account.products.map(p => el('tr', {}, el('td', { text: p.type }), el('td', { text: p.alias }), el('td', { text: p.status }), el('td', { text: p.currency }), el('td', { text: p.balance })))) : el('p', { text: 'Este titular no tiene productos.' }));
      selected.replaceChildren(el('option', { value: '', text: 'Selecciona un producto' }), ...account.products.map(p => el('option', { value: p.id, text: `${p.type} · ${p.alias} · ${p.id}` })));
      selected.value = account.products.some(p => p.id === current) ? current : '';
      show(feedback, 'Cuenta actualizada.');
      try {
        const page = await movements();
        history.replaceChildren(page.content.length ? table(['Operación', 'Tipo', 'Importe', 'Saldo posterior'], page.content.map(m => el('tr', {}, el('td', { text: m.operationId }), el('td', { text: m.operationType }), el('td', { text: m.amount }), el('td', { text: m.balanceAfter })))) : el('p', { text: 'Sin movimientos disponibles.' }));
      } catch (error) { history.replaceChildren(el('p', { class: 'error', text: error.message })); }
      if (reconcile && uncertain) { uncertain = false; show(creditMessage, 'Saldo consultado. Revisa los movimientos antes de decidir si corresponde otro abono.'); }
    } catch (error) { show(feedback, error.message, true); }
    finally { loading = false; refresh.disabled = false; updateChoice(); }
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
