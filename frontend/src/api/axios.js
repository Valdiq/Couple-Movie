import axios from 'axios';
import {isPublicPath, signedOutRedirect} from '@/lib/publicRoutes';
import {isPlanLimit, openPlanPrompt} from '@/lib/planPrompt';
import {API_BASE_URL} from './config';
import {shareRepeats} from './shareRepeats';
import i18n, {currentLanguage} from '@/i18n';

const api = axios.create({
    baseURL: API_BASE_URL,
    headers: {
        'Content-Type': 'application/json',
    },
});

api.defaults.adapter = shareRepeats(api.defaults.adapter);

api.interceptors.request.use(config => {
    // P5.2: the backend answers AI chat in this language and keeps error codes stable.
    if (config.headers && typeof config.headers.set === 'function') {
        config.headers.set('Accept-Language', currentLanguage());
    } else {
        config.headers = {...config.headers, 'Accept-Language': currentLanguage()};
    }
    const token = localStorage.getItem('jwt');
    if (token) {
        if (config.headers && typeof config.headers.set === 'function') {
            config.headers.set('Authorization', `Bearer ${token}`);
        } else {
            config.headers.Authorization = `Bearer ${token}`;
        }
    }
    return config;
}, error => {
    return Promise.reject(error);
});

/**
 * P5.2: problems carry a stable `code`. Specific codes always get the translated text; generic ones
 * (NOT_FOUND, CONFLICT ...) only outside English, where the server's more specific English text would not fit.
 */
export function translateProblem(data, i18nInstance = i18n) {
    if (!data || typeof data !== 'object' || !data.code) return data?.message;
    const key = `errors:codes.${data.code}`;
    const generic = i18nInstance.exists(`errors:generic.${data.code}`);
    if (i18nInstance.exists(key)) return i18nInstance.t(key, data.params || {});
    if (generic && currentLanguage() !== 'en') return i18nInstance.t(`errors:generic.${data.code}`);
    return data.message;
}

api.interceptors.response.use(response => {
    return response;
}, error => {
    const data = error.response?.data;
    if (data && typeof data === 'object' && data.code) {
        const translated = translateProblem(data);
        if (translated) {
            data.message = translated;
            data.detail = translated;
        }
        // A reached free limit offers the plans that lift it, wherever it happened.
        if (isPlanLimit(data)) openPlanPrompt({limit: data.limit, plans: data.plans});
    }
    if (error.response && error.response.status === 401) {
        localStorage.removeItem('jwt');
        // Clear chat widget related session storage
        try {
            for (let i = sessionStorage.length - 1; i >= 0; i--) {
                const key = sessionStorage.key(i);
                if (key && key.startsWith('couple_movie_chat_')) {
                    sessionStorage.removeItem(key);
                }
            }
        } catch (e) {
            console.error('Failed to clear sessionStorage', e);
        }
        
        // Send the user to login only from pages that need an account; public pages
        // (reset and verify links, pricing, search, 404) stay where they are (IMP-07).
        // The site root goes to the public landing page instead.
        if (!isPublicPath(window.location.pathname)) {
            window.location.href = signedOutRedirect(window.location.pathname);
        }
    }
    return Promise.reject(error);
});

export default api;
