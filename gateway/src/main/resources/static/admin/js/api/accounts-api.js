import { request } from './client.js';
import { config } from '../config.js';
import { creditBody } from '../utils/validation.js';
export const getAccount = userId => request(`${config.account}/admin/users/${encodeURIComponent(userId)}/account`);
export const credit = (productId, amount) => request(`${config.account}/admin/products/${encodeURIComponent(productId)}/credit`, { method: 'POST', body: creditBody(amount) });
export const movements = () => request(`${config.account}/admin/transactions?page=0&size=10`);
export const productHistory = (userId, productId, page = 0) =>
  request(`${config.account}/admin/users/${encodeURIComponent(userId)}/products/${encodeURIComponent(productId)}/history?page=${page}&size=20`);
