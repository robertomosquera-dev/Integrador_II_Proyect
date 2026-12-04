import { request } from './client.js';
import { config } from '../config.js';
export const login = (email, password) => request(`${config.user}/auth/login/credentials/admin`, { method: 'POST', body: { email, password }, auth: false });
