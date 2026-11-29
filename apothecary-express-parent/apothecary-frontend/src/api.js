import axios from 'axios';
import { resolveApiUrl } from './config.js';

export const TOKEN_KEY = 'apothecary_token';
export const USER_KEY = 'apothecary_user';

const runtimeConfig = typeof window === 'undefined' ? undefined : window.__APOTHECARY_CONFIG__;

export const API_BASE_URL = resolveApiUrl(runtimeConfig, import.meta.env.VITE_API_URL);

export const api = axios.create({
  baseURL: API_BASE_URL,
  timeout: 15000,
  headers: { 'Content-Type': 'application/json' },
});

api.interceptors.request.use((config) => {
  const token = localStorage.getItem(TOKEN_KEY);
  if (token) {
    config.headers.Authorization = `Bearer ${token}`;
  }
  return config;
});

export const authHeader = () => {
  const token = localStorage.getItem(TOKEN_KEY);
  return token ? { Authorization: `Bearer ${token}` } : {};
};
