import { getUser, editUser, changeStatus } from '../api/users-api.js';
import { accountsView } from './accounts-view.js';
import { hasPermission } from '../auth/session.js';
import { transitions, statusName } from '../utils/validation.js';
import { el, field, message, show, busy } from '../utils/dom.js';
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
  const editMessage = message('edit-feedback'), editable = hasPermission('users.status.manage');
  const editButton = el('button', { type: 'submit', text: 'Guardar datos', disabled: !editable });
  const edit = el('form', { id: 'edit-form', class: 'card' }, el('h2', { text: 'Datos permitidos' }), names.node, surnames.node, phone.node, editButton, editMessage);
  for (const input of [names.input, surnames.input, phone.input]) { input.disabled = !editable; input.setAttribute('aria-describedby', 'edit-feedback'); }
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
  const badge = el('strong', { id: 'user-status', text: `${statusName(user.status)} (${user.status})` }), stateSelect = el('select', { id: 'new-status', name: 'new_status', 'aria-describedby': 'state-feedback', required: true });
  const stateMessage = message('state-feedback'), stateButton = el('button', { type: 'submit', text: 'Cambiar estado', disabled: !editable });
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
  accountsView(accountSection, () => user, id);
}
