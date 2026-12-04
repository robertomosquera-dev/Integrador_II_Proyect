import { getToken, getAdmin, getNotice, clearSession, sessionEvents } from './auth/session.js';
import { loginView } from './views/login-view.js';
import { usersView } from './views/users-view.js';
import { detailView } from './views/detail-view.js';
import { el } from './utils/dom.js';
const root = document.querySelector('#app');
const listState = { page: 0, q: '' };
function render() {
  if (!getToken()) { loginView(root, getNotice()); return; }
  const content = el('main', { id: 'workspace', class: 'workspace' });
  const list = () => usersView(content, id => detailView(content, id, list), listState);
  root.replaceChildren(el('header', { class: 'topbar' }, el('a', { href: '/admin/', class: 'brand', text: 'LlamaBank · Administración' }),
    el('nav', { 'aria-label': 'Navegación principal' }, el('span', { id: 'admin-name', text: getAdmin().names || 'Administrador' }),
      el('button', { type: 'button', class: 'light', text: 'Usuarios', onclick: list }),
      el('button', { type: 'button', class: 'light', text: 'Cerrar sesión', onclick: () => { listState.page = 0; listState.q = ''; clearSession('Sesión cerrada.'); } }))), content);
  list();
}
sessionEvents.addEventListener('change', render);
render();
