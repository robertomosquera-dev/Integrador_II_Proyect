import { statusName } from '../utils/validation.js';
import { listUsers } from '../api/users-api.js';
import { el, field, message, show, table } from '../utils/dom.js';
export function usersView(root, open, state) {
  const search = field('Buscar por nombre, documento o correo', 'search', state.q, { type: 'search', maxlength: 100, placeholder: 'Buscar en todos los usuarios' });
  const status = message(), body = el('div'), page = el('span', { id: 'page-status' });
  const previous = el('button', { type: 'button', class: 'secondary', text: 'Anterior' }), next = el('button', { type: 'button', class: 'secondary', text: 'Siguiente' });
  const form = el('form', { class: 'search-form' }, search.node, el('button', { type: 'submit', text: 'Buscar' }));
  const section = el('section', { class: 'card' }, el('h1', { text: 'Usuarios', tabindex: '-1' }),
    el('p', { class: 'muted', text: 'Consulta y administra los datos permitidos de cada titular.' }), form, status, body, el('nav', { class: 'pagination', 'aria-label': 'Paginación de usuarios' }, previous, page, next));
  root.replaceChildren(section); let generation = 0;
  async function load() {
    const mine = ++generation; show(status, 'Cargando usuarios…'); previous.disabled = true; next.disabled = true; section.setAttribute('aria-busy', 'true');
    try {
      const result = await listUsers(state.page, state.q);
      if (mine !== generation || !section.isConnected) return;
      body.replaceChildren(result.content.length ? table(['Nombre', 'Documento', 'Correo', 'Estado', 'Acciones'], result.content.map(user =>
        el('tr', {}, el('td', { text: `${user.names} ${user.surnames}` }), el('td', { text: user.document }), el('td', { text: user.email }), el('td', { text: `${statusName(user.status)} (${user.status})` }),
          el('td', {}, el('button', { type: 'button', class: 'secondary', text: 'Ver detalle', 'data-user-id': user.id, onclick: () => open(user.id) }))))) : el('p', { text: 'No se encontraron usuarios.' }));
      show(status, `${result.totalElements} usuarios encontrados.`); page.textContent = `Página ${result.page + 1} de ${Math.max(1, result.totalPages)}`;
      previous.disabled = state.page === 0; next.disabled = state.page + 1 >= result.totalPages;
    } catch (error) { if (mine === generation) { show(status, error.message, true); body.replaceChildren(); } }
    finally { if (mine === generation) section.setAttribute('aria-busy', 'false'); }
  }
  form.addEventListener('submit', event => { event.preventDefault(); state.q = search.input.value.trim(); state.page = 0; load(); });
  previous.addEventListener('click', () => { state.page--; load(); }); next.addEventListener('click', () => { state.page++; load(); });
  load();
}
