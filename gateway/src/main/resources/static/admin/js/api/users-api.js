import { request } from './client.js';
import { config } from '../config.js';
const base = `${config.user}/admins/users`;
export const listUsers = (page, q) => request(`${base}?${new URLSearchParams({ page, size: config.pageSize, q })}`);
export const getUser = id => request(`${base}/${encodeURIComponent(id)}`);
export const editUser = (id, fields) => request(`${base}/${encodeURIComponent(id)}`, { method: 'PATCH', body: fields });
export const changeStatus = (id, status) => request(`${base}/${encodeURIComponent(id)}/change-status?${new URLSearchParams({ new_status: status })}`, { method: 'PATCH' });
