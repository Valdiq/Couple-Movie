// IMP-11: the backend location comes only from VITE_API_URL at build time (the backend origin, for example
// https://api.example.com, no path). Empty in `npm run dev`: requests stay same-origin and Vite proxies /api.
export const BACKEND_ORIGIN = (import.meta.env.VITE_API_URL || '').replace(/\/+$/, '');
export const API_BASE_URL = `${BACKEND_ORIGIN}/api/v1`;
export const GOOGLE_LOGIN_URL = `${BACKEND_ORIGIN}/oauth2/authorization/google`;
