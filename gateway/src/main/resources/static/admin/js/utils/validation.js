export function creditBody(value) {
  const amount = value.trim();
  if (!/^\d{1,15}(\.\d{1,4})?$/.test(amount) || /^0+(\.0+)?$/.test(amount))
    throw new Error('Introduce un importe positivo, hasta 15 enteros y 4 decimales, con punto decimal.');
  // A validated JSON numeric literal preserves precision; never convert money to Number.
  return `{"amount":${amount.replace(/^0+(?=\d)/, '')}}`;
}
export const transitions = Object.freeze({ active: ['inactive', 'suspended', 'blocked'], inactive: ['active', 'blocked'], suspended: ['active', 'blocked'], blocked: [] });

export const statusName = value => ({ active: "Activo", inactive: "Inactivo", suspended: "Suspendido", blocked: "Bloqueado" }[value] || value);
