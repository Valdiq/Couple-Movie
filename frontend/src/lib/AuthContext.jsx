import React, {createContext, useState, useContext, useEffect} from 'react';
import {authService} from '../services/authService';
import api from '../api/axios';
import {isServerUnreachable} from './publicRoutes';
import {userFavoriteService} from '../services/userFavoriteService';
import {coupleMovieService} from '../services/coupleMovieService';
import {watchGroupService} from '../services/watchGroupService';
import {forgetPushOnSignOut} from '../pwa/push';

const AuthContext = createContext(null);

export const AuthProvider = ({children}) => {
    const [user, setUser] = useState(null);
    const [isAuthenticated, setIsAuthenticated] = useState(false);
    const [isLoadingAuth, setIsLoadingAuth] = useState(true);
    const [userFavorites, setUserFavorites] = useState([]);
    const [myCoupleMovieIds, setMyCoupleMovieIds] = useState([]);
    const [userGroup, setUserGroup] = useState(null);
    const [serverUnreachable, setServerUnreachable] = useState(false);

    useEffect(() => {
        checkUserAuth();
    }, []);

    const checkUserAuth = async (silent = false) => {
        if (!silent) setIsLoadingAuth(true);
        try {
            const currentUser = await authService.getCurrentUser();
            if (currentUser) {
                // IMP-14: plan entitlements drive what the UI shows; on failure the UI acts as Free.
                const entitlements = await api.get('/me/entitlements').then(r => r.data).catch(() => null);
                setUser({...currentUser, entitlements});
                setIsAuthenticated(true);
                try {
                    const [favIds, coupleIds, groupList] = await Promise.all([
                        userFavoriteService.getIds(),
                        currentUser.partner_id ? coupleMovieService.getMyIds() : Promise.resolve([]),
                        watchGroupService.getMyGroups()
                    ]);
                    setUserFavorites(favIds);
                    setMyCoupleMovieIds(coupleIds);
                    if (groupList && groupList.length > 0) {
                        setUserGroup(groupList[0]);
                    } else {
                        setUserGroup(null);
                    }
                } catch (e) {
                    console.error("Failed to load user preferences", e);
                }
            } else {
                setIsAuthenticated(false);
                setUserFavorites([]);
                setMyCoupleMovieIds([]);
                setUserGroup(null);
            }
            setServerUnreachable(false);
        } catch (error) {
            console.error("Auth check failed", error);
            setIsAuthenticated(false);
            setServerUnreachable(isServerUnreachable(error));
        } finally {
            if (!silent) setIsLoadingAuth(false);
        }
    };

    const refreshGroup = async () => {
        const token = localStorage.getItem('jwt');
        if (!token) return null;
        try {
            const groupList = await watchGroupService.getMyGroups();
            if (groupList && groupList.length > 0) {
                setUserGroup(groupList[0]);
                return groupList[0];
            } else {
                setUserGroup(null);
                return null;
            }
        } catch (e) {
            console.error("Failed to refresh watch group", e);
        }
        return null;
    };

    const login = async (email, password) => {
        try {
            const data = await authService.login(email, password);
            if (data && data.token) {
                localStorage.setItem('jwt', data.token);
            }
            await checkUserAuth();
            return data;
        } catch (e) {
            throw e;
        }
    }

    const logout = async () => {
        // F-05: this browser stops getting this account's notifications (needs the token, so first).
        await forgetPushOnSignOut();
        // Revoke the token on the server first, while we still have it (IMP-04).
        try {
            await api.post('/auth/logout');
        } catch (e) {
        }
        setUser(null);
        setIsAuthenticated(false);
        setUserFavorites([]);
        setMyCoupleMovieIds([]);
        setUserGroup(null);
        localStorage.removeItem('jwt');
        // F-01: a guest pass must not be claimed by the next person who signs in on this browser.
        localStorage.removeItem('cm_guest_invite');
        try {
            for (let i = sessionStorage.length - 1; i >= 0; i--) {
                const key = sessionStorage.key(i);
                if (key && key.startsWith('couple_movie_chat_')) {
                    sessionStorage.removeItem(key);
                }
            }
        } catch (e) {}
        window.location.href = '/login';
    };

    const addFavoriteId = (id) => setUserFavorites(prev => [...prev, id]);
    const removeFavoriteId = (id) => setUserFavorites(prev => prev.filter(fid => fid !== id));

    const addCoupleMovieId = (id) => setMyCoupleMovieIds(prev => [...prev, id]);
    const removeCoupleMovieId = (id) => setMyCoupleMovieIds(prev => prev.filter(fid => fid !== id));

    /** A film was put on a list outside the film's page (live swipe, AI chat, a vote): its page must say so too. */
    const noteAdded = (list, imdbId) => {
        if (list === 'couple') addCoupleMovieId(imdbId);
        else if (list === 'favorites') addFavoriteId(imdbId);
        else if (list === 'group') refreshGroup();
    };

    const navigateToLogin = () => {
        window.location.href = '/login';
    };

    return (
        <AuthContext.Provider value={{
            user,
            isAuthenticated,
            isLoadingAuth,
            login,
            logout,
            navigateToLogin,
            userFavorites,
            addFavoriteId,
            removeFavoriteId,
            myCoupleMovieIds,
            addCoupleMovieId,
            removeCoupleMovieId,
            noteAdded,
            refreshUser: () => checkUserAuth(true),
            retryAuth: () => checkUserAuth(),
            isServerUnreachable: serverUnreachable,
            userGroup,
            refreshGroup
        }}>
            {children}
        </AuthContext.Provider>
    );
};

/** The signed-in user, or null; safe outside the provider (shared widgets rendered alone in tests). */
export const useAuthUser = () => useContext(AuthContext)?.user ?? null;

export const useAuth = () => {
    const context = useContext(AuthContext);
    if (!context) {
        throw new Error('useAuth must be used within an AuthProvider');
    }
    return context;
};
