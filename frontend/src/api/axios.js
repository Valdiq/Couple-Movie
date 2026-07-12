import axios from 'axios';

const api = axios.create({
    baseURL: import.meta.env.VITE_API_BASE_URL || '/api/v1',
    headers: {
        'Content-Type': 'application/json',
    },
});

api.interceptors.request.use(config => {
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

api.interceptors.response.use(response => {
    return response;
}, error => {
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
        
        // Redirect to login only if not already there
        const currentPath = window.location.pathname.toLowerCase();
        if (!currentPath.includes('/login') && !currentPath.includes('/register') && !currentPath.includes('/welcome')) {
            window.location.href = '/login';
        }
    }
    return Promise.reject(error);
});

export default api;
