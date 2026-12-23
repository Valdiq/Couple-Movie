import {Toaster} from "@/components/ui/toaster"
import {QueryClientProvider} from '@tanstack/react-query'
import {queryClientInstance} from '@/lib/query-client'
import {pagesConfig} from './pages.config'
import {BrowserRouter as Router, Navigate, Route, Routes, useLocation, useNavigationType} from 'react-router-dom';
import PageNotFound from './lib/PageNotFound';
import {AuthProvider, useAuth} from '@/lib/AuthContext';
import {canOfferInstall, isLandingForVisitor, isPublicPath} from '@/lib/publicRoutes';
import ServerUnreachable from '@/components/ui/ServerUnreachable';
import {MotionConfig} from 'framer-motion';
import GuestClaim from '@/components/GuestClaim';
import PlanPrompt from '@/components/plans/PlanPrompt';
import PwaPrompts from '@/pwa/PwaPrompts';
import {resyncPush, sendLanguage} from '@/pwa/push';
import i18n from '@/i18n';
import {useEffect, useLayoutEffect} from 'react';

const {Pages, Layout, mainPage} = pagesConfig;
const mainPageKey = mainPage ?? Object.keys(Pages)[0];
const MainPage = mainPageKey ? Pages[mainPageKey] : <></>;

const LayoutWrapper = ({children, currentPageName}) => Layout ?
    <Layout currentPageName={currentPageName}>{children}</Layout>
    : <>{children}</>;

/** A new page opens at its top; Back and Forward keep the browser's own scroll position. */
const ScrollToTop = () => {
    const {pathname} = useLocation();
    const type = useNavigationType();
    useLayoutEffect(() => {
        if (type !== 'POP') window.scrollTo({top: 0, left: 0, behavior: 'instant'});
    }, [pathname, type]);
    return null;
};

const AuthenticatedApp = () => {
    const {isLoadingAuth, isServerUnreachable, retryAuth, isAuthenticated} = useAuth();
    const location = useLocation();

    // F-05: browsers rotate push subscriptions; re-register this one (never asks for permission).
    useEffect(() => {
        if (!isAuthenticated) return undefined;
        resyncPush();
        // R-27: emails about movie nights come in the language the app is in.
        sendLanguage();
        i18n.on('languageChanged', sendLanguage);
        return () => i18n.off('languageChanged', sendLanguage);
    }, [isAuthenticated]);

    const landing = !isAuthenticated && isLandingForVisitor(location.pathname, Boolean(localStorage.getItem('jwt')));
    if (landing && location.pathname === '/') {
        return <Navigate to="/welcome" replace/>;
    }

    if (isLoadingAuth && !landing) {
        return (
            <div className="fixed inset-0 flex items-center justify-center">
                <div className="w-8 h-8 border-4 border-slate-200 border-t-slate-800 rounded-full animate-spin"></div>
            </div>
        );
    }

    // Public pages still render; pages that need the account show a retry state.
    if (isServerUnreachable && !isPublicPath(location.pathname)) {
        return <ServerUnreachable onRetry={retryAuth}/>;
    }

    return (
        <>
        <ScrollToTop/>
        <GuestClaim/>
        <PwaPrompts offerInstall={canOfferInstall(location.pathname)}/>
        <PlanPrompt/>
        <Routes>
            <Route path="/" element={
                <LayoutWrapper currentPageName={mainPageKey}>
                    <MainPage/>
                </LayoutWrapper>
            }/>
            {Object.entries(Pages).map(([path, Page]) => (
                <Route
                    key={path}
                    path={`/${path}`}
                    element={
                        <LayoutWrapper currentPageName={path}>
                            <Page/>
                        </LayoutWrapper>
                    }
                />
            ))}
            {/* R-25: the Data sources page became the Credits section of the Terms. */}
            <Route path="/data-sources" element={<Navigate to="/terms" replace/>}/>
            <Route path="*" element={<PageNotFound/>}/>
        </Routes>
        </>
    );
};


function App() {

    return (
        // UX-03: Framer Motion skips transform and layout animations when the OS asks for reduced motion.
        <MotionConfig reducedMotion="user">
            <AuthProvider>
                <QueryClientProvider client={queryClientInstance}>
                    <Router>
                        <AuthenticatedApp/>
                    </Router>
                    <Toaster/>
                </QueryClientProvider>
            </AuthProvider>
        </MotionConfig>
    )
}

export {AuthenticatedApp};
export default App
