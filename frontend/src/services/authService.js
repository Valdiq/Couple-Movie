import api from '../api/axios';
import {isServerUnreachable} from '@/lib/publicRoutes';

export const authService = {
    login: async (email, password) => {
        const response = await api.post('/auth/authenticate', {email, password});
        return response.data;
    },
    register: async (firstname, lastname, username, email, password) => {
        const response = await api.post('/auth/register', {
            firstName: firstname,
            lastName: lastname,
            username,
            email,
            password
        });
        return response.data;
    },
    // Google sign-in redirects back with a one-time code; swap it for a JWT (IMP-04).
    exchangeOAuthCode: async (code) => {
        const response = await api.post('/auth/oauth2/exchange', {code});
        return response.data;
    },
    // Tells the server to revoke the token, then forgets it locally.
    logout: async () => {
        try {
            await api.post('/auth/logout');
        } catch (e) {
        }
        localStorage.removeItem('jwt');
        window.location.href = '/login';
    },
    getCurrentUser: async () => {
        try {
            const response = await api.get('/auth/me');
            return response.data;
        } catch (e) {
            // Not signed in (4xx) means "no user"; a network error or 5xx is passed on
            // so the UI can say the server is unreachable instead of "please log in".
            if (isServerUnreachable(e)) throw e;
            return null;
        }
    },
    updateUser: async (data) => {
        const response = await api.put('/auth/me', data);
        return response.data;
    },
    resetPassword: async (currentPassword, newPassword) => {
        const response = await api.post('/auth/update-password', {currentPassword, newPassword});
        // Other sessions are signed out; keep this one with the fresh token.
        if (response.data?.token) {
            localStorage.setItem('jwt', response.data.token);
        }
        return response.data;
    },
    verifyEmail: async (token) => {
        const response = await api.post('/auth/verify-email', {token});
        return response.data;
    },
    resendVerification: async (email) => {
        const response = await api.post('/auth/resend-verification', {email});
        return response.data;
    },
    forgotPassword: async (email) => {
        const response = await api.post('/auth/forgot-password', {email});
        return response.data;
    },
    resetPasswordToken: async (token, newPassword) => {
        const response = await api.post('/auth/forgot-password-token', {token, newPassword});
        return response.data;
    }
};
