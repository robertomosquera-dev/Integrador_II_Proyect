import { login } from '../api/auth-api.js';
import { acceptToken } from '../auth/session.js';
import { el, field, message, show, busy } from '../utils/dom.js';
export function loginView(root, notice = '') {
  const email = field('Correo del administrador', 'email', '', { type: 'email', required: true, maxlength: 100, autocomplete: 'username', 'aria-describedby': 'login-feedback' });
  const password = field('Contraseña', 'password', '', { type: 'password', required: true, maxlength: 50, autocomplete: 'current-password', 'aria-describedby': 'login-feedback' });
  const feedback = message('login-feedback'); show(feedback, notice);
  const button = el('button', { type: 'submit', text: 'Iniciar sesión' });
  const form = el('form', { id: 'login-form', class: 'card login-card' }, el('p', { class: 'eyebrow', text: 'LlamaBank · Administración' }),
    el('h1', { text: 'Iniciar sesión' }), el('p', { class: 'muted', text: 'Acceso exclusivo para cuentas administrativas.' }), email.node, password.node, button, feedback);
  let pending = false;
  form.addEventListener('submit', async event => {
    event.preventDefault(); if (pending || !form.reportValidity()) return;
    pending = true; busy(form, true); show(feedback, 'Validando credenciales…');
    try { const result = await login(email.input.value.trim(), password.input.value); acceptToken(result.access_token); }
    catch (error) { show(feedback, error.message, true); }
    finally { pending = false; password.input.value = ''; busy(form, false); }
  });
  root.replaceChildren(el('main', { class: 'login' }, form)); email.input.focus();
}
