export function el(tag, attributes = {}, ...children) {
  const node = document.createElement(tag);
  for (const [key, value] of Object.entries(attributes)) {
    if (key === 'class') node.className = value;
    else if (key === 'text') node.textContent = value;
    else if (key.startsWith('on')) node.addEventListener(key.slice(2), value);
    else if (value !== false && value != null) node.setAttribute(key, value === true ? '' : String(value));
  }
  for (const child of children.flat()) if (child != null) node.append(child instanceof Node ? child : document.createTextNode(String(child)));
  return node;
}
export const message = id => el('p', { id, class: 'message', role: 'status', 'aria-live': 'polite' });
export function show(node, text, error = false) { node.textContent = text; node.classList.toggle('error', error); }
export function field(label, name, value = '', attributes = {}) {
  const input = el('input', { id: name, name, value, ...attributes });
  return { input, node: el('div', { class: 'field' }, el('label', { for: name, text: label }), input) };
}
export function table(headers, rows) {
  return el('div', { class: 'table-wrap' }, el('table', {}, el('thead', {}, el('tr', {}, headers.map(text => el('th', { scope: 'col', text })))), el('tbody', {}, rows)));
}
export function busy(form, pending) {
  form.setAttribute('aria-busy', String(pending));
  for (const button of form.querySelectorAll('button')) button.disabled = pending;
}
