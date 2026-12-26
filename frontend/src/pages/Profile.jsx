import React, {useState, useEffect, useRef} from 'react';
import {resizeImageToDataUrl} from '@/lib/resizeImage';
import Avatar from '@/components/ui/Avatar';
import {motion, AnimatePresence} from 'framer-motion';
import {useAuth} from '@/lib/AuthContext';
import {hasOwnPaidPlan} from '@/lib/plan';
import {formatPrice, ownedPlans} from '@/lib/pricing';
import {User as UserEntity} from '@/entities/User';
import {UserFavorite} from '@/entities/UserFavorite';
import {isServerUnreachable} from '@/lib/publicRoutes';
import ServerUnreachable from '@/components/ui/ServerUnreachable';
import {Couple} from '@/entities/Couple';
import {authService} from '@/services/authService';
import {Badge} from '@/components/ui/badge';
import {
    User,
    Camera,
    Heart,
    LogOut,
    Check,
    X,
    UserPlus,
    Loader2,
    Lock,
    Eye,
    EyeOff,
    ChevronDown,
    ChevronUp,
    Unlink,
    Users,
    Crown,
    BarChart3
} from 'lucide-react';
import {Link} from 'react-router-dom';
import {createPageUrl} from '@/utils';
import { subscriptionService } from '@/services/subscriptionService';
import ModalOverlay from '@/components/ui/ModalOverlay';
import {useTranslation} from 'react-i18next';
import LanguageSwitcher from '@/components/ui/LanguageSwitcher';
import {currentLanguage} from '@/i18n';
import NotificationSettings from '@/pwa/NotificationSettings';
import SkipSettings from '@/components/skips/SkipSettings';
import WatchSettings from '@/components/watch/WatchSettings';
import AccountDataSettings from '@/components/account/AccountDataSettings';

const MONTH_YEAR = {month: 'short', year: 'numeric'};

export default function Profile() {
    const {t} = useTranslation('profile');
    const {user: authUser, isLoadingAuth, refreshUser, logout} = useAuth();
    const [loadFailed, setLoadFailed] = useState(false);
    const [pwMessage, setPwMessage] = useState(null);
    const [currentUser, setCurrentUser] = useState(null);
    const [isLoading, setIsLoading] = useState(true);
    const [stats, setStats] = useState({favorites: 0, joinDate: null});
    const [invites, setInvites] = useState([]);
    const [partner, setPartner] = useState(null);
    const [avatarUploading, setAvatarUploading] = useState(false);
    const [message, setMessage] = useState(null);
    const fileInputRef = useRef(null);
    const [showPasswordForm, setShowPasswordForm] = useState(false);
    const [currentPassword, setCurrentPassword] = useState('');
    const [newPassword, setNewPassword] = useState('');
    const [confirmPassword, setConfirmPassword] = useState('');
    const [showCurrentPw, setShowCurrentPw] = useState(false);
    const [showNewPw, setShowNewPw] = useState(false);
    const [isResettingPw, setIsResettingPw] = useState(false);
    const [showBreakConfirm, setShowBreakConfirm] = useState(false);
    const [isBreaking, setIsBreaking] = useState(false);
    const [isResending, setIsResending] = useState(false);
    const [showSubscription, setShowSubscription] = useState(false);
    const [isManagingSub, setIsManagingSub] = useState(false);

    useEffect(() => {
        loadProfile();
    }, [authUser?.id]);

    const loadProfile = async (quiet = false) => {
        if (!quiet) setIsLoading(true);
        setLoadFailed(false);
        try {
            const userData = await UserEntity.me();
            if (userData) {
                setCurrentUser(userData);
                setStats(prev => ({...prev, joinDate: userData.created_date}));
                try {
                    const favs = await UserFavorite.list();
                    setStats(prev => ({...prev, favorites: Array.isArray(favs) ? favs.length : 0}));
                } catch (e) {
                }
                try {
                    const inviteData = await Couple.getInvites();
                    setInvites(inviteData || []);
                } catch (e) {
                }
                try {
                    const partnerData = await Couple.getPartner();
                    setPartner(partnerData);
                } catch (e) {
                }
            }
        } catch (error) {
            setLoadFailed(!quiet && isServerUnreachable(error));
        }
        setIsLoading(false);
    };

    const handleAvatarClick = () => fileInputRef.current?.click();

    const handleAvatarChange = async (e) => {
        const file = e.target.files?.[0];
        e.target.value = ''; // the same photo can be picked again after a failure
        if (!file) return;
        if (file.size > 2 * 1024 * 1024) {
            setMessage({type: 'error', text: t('messages.imageTooLarge')});
            return;
        }
        setAvatarUploading(true);
        setMessage(null);
        try {
            const dataUrl = await resizeImageToDataUrl(file);
            await UserEntity.updateMyUserData({avatar_url: dataUrl});
            setCurrentUser(prev => ({...prev, avatar_url: dataUrl}));
            setMessage({type: 'success', text: t('messages.avatarUpdated')});
        } catch (error) {
            setMessage({type: 'error', text: error.response?.data?.message || t('messages.avatarFailed')});
        }
        setAvatarUploading(false);
    };

    const handleAcceptInvite = async (requestId) => {
        try {
            await Couple.acceptInvite(requestId);
            setMessage({type: 'success', text: t('couple:messages.accepted')});
            setInvites(invites.filter(inv => inv.id !== requestId));
            loadProfile(true);
            refreshUser?.(); // Swipe and Surprise me have to know about the partner too
        } catch (error) {
            setMessage({type: 'error', text: error.response?.data?.message || t('couple:messages.acceptFailed')});
        }
    };

    const handleRejectInvite = async (requestId) => {
        try {
            await Couple.rejectInvite(requestId);
            setInvites(invites.filter(inv => inv.id !== requestId));
        } catch (error) {
            setMessage({type: 'error', text: t('couple:messages.declineFailed')});
        }
    };

    // The shared sign-out: it also stops notifications and clears the chat on this device.
    const handleLogout = () => logout();

    const handleResetPassword = async (e) => {
        e.preventDefault();
        setPwMessage(null);
        if (newPassword !== confirmPassword) {
            setPwMessage({type: 'error', text: t('auth:reset.errors.mismatch')});
            return;
        }
        if (newPassword.length < 8) {
            setPwMessage({type: 'error', text: t('messages.minLength')});
            return;
        }
        setIsResettingPw(true);
        try {
            await authService.resetPassword(currentPassword, newPassword);
            setPwMessage({type: 'success', text: t('messages.passwordUpdated')});
            setCurrentPassword('');
            setNewPassword('');
            setConfirmPassword('');
            setShowPasswordForm(false);
        } catch (error) {
            setPwMessage({type: 'error', text: error.response?.data?.message || t('messages.passwordFailed')});
        }
        setIsResettingPw(false);
    };

    const handleBreakCouple = async () => {
        setIsBreaking(true);
        try {
            await Couple.breakCouple();
            setMessage({type: 'success', text: t('messages.linkBroken')});
            setPartner(null);
            setShowBreakConfirm(false);
            loadProfile(true);
            refreshUser?.();
        } catch (error) {
            const errMsg = error.response?.data?.message || error.response?.data || t('messages.breakFailed');
            setMessage({type: 'error', text: typeof errMsg === 'string' ? errMsg : t('messages.breakFailed')});
        }
        setIsBreaking(false);
    };

    const handleResendVerification = async () => {
        setIsResending(true);
        try {
            await authService.resendVerification(currentUser.email);
            setMessage({type: 'success', text: t('messages.verificationSent')});
        } catch (error) {
            setMessage({type: 'error', text: error.response?.data?.message || t('messages.verificationFailed')});
        }
        setIsResending(false);
    };

    const handleManageSubscription = async () => {
        setIsManagingSub(true);
        setMessage(null);
        try {
            const data = await subscriptionService.createPortalSession();
            if (data.url) {
                window.location.href = data.url;
            }
        } catch (error) {
            setMessage({type: 'error', text: t('subscription.portalError')});
            setIsManagingSub(false);
        }
    };

    if (isLoadingAuth || isLoading) {
        return <div className="flex min-h-screen items-center justify-center"><Loader2
            className="h-8 w-8 animate-spin text-primary"/></div>;
    }

    if (loadFailed) return <ServerUnreachable onRetry={() => loadProfile()}/>;

    if (!currentUser) {
        return (
            <div className="flex min-h-screen items-center justify-center">
                <div className="text-center">
                    <User className="mx-auto mb-4 h-16 w-16 text-muted-foreground"/>
                    <h1 className="mb-2 text-2xl font-bold text-foreground">{t("loggedOut")}</h1>
                    <a href="/login"
                       className="inline-block rounded-xl bg-primary shadow-ticket px-6 py-3 font-semibold text-primary-foreground">{t("common:actions.logIn")}</a>
                </div>
            </div>
        );
    }

    // P4.4: the real plan and price (entitlements come from the auth context).
    const plans = ownedPlans({...currentUser, entitlements: authUser?.entitlements});
    const fullName = [currentUser.firstname, currentUser.lastname].filter(Boolean).join(' ') || currentUser.full_name || t('fallbackName');

    return (
        <div className="mx-auto max-w-2xl space-y-6 p-6">
            <motion.div initial={{opacity: 0, y: 20}} animate={{opacity: 1, y: 0}} className="text-center">
                <button type="button" aria-label={t("changePhoto")} className="group relative mx-auto mb-4 block h-28 w-28 cursor-pointer rounded-full" onClick={handleAvatarClick}>
                    <Avatar src={currentUser.avatar_url} fallback={<User className="h-14 w-14 text-muted-foreground"/>}
                            className="h-28 w-28 border-2 border-border bg-secondary"/>
                    <div
                        className={`absolute inset-0 flex items-center justify-center rounded-full bg-black/50 transition-opacity group-hover:opacity-100 group-focus-visible:opacity-100 ${avatarUploading ? 'opacity-100' : 'opacity-0'}`}>
                        {avatarUploading ? <Loader2 className="h-6 w-6 animate-spin text-white"/> :
                            <Camera className="h-6 w-6 text-white"/>}
                    </div>
                    {/* A finger cannot hover: a small camera shows that the photo can be changed. */}
                    <span className="absolute bottom-0 right-0 hidden h-9 w-9 items-center justify-center rounded-full border-2 border-background bg-primary text-primary-foreground [@media(hover:none)]:flex">
                        <Camera className="h-4 w-4" aria-hidden="true"/>
                    </span>
                </button>
                <input ref={fileInputRef} type="file" accept="image/*" onChange={handleAvatarChange}
                       className="hidden" aria-hidden="true" tabIndex={-1}/>
                <h1 className="text-2xl font-bold text-foreground">{fullName}</h1>
                {currentUser.username && <p className="mt-1 text-sm text-muted-foreground">@{currentUser.username}</p>}
                {currentUser && (
                    <div className="mt-3 flex items-center justify-center gap-2 text-sm">
                        {currentUser.is_verified ? (
                            <Badge variant="outline"
                                   className="border-green-500/30 bg-green-500/10 text-green-400 gap-1"><Check
                                className="h-3 w-3"/> {t("verified")}</Badge>
                        ) : (
                            <div className="flex items-center gap-2 mt-2">
                                <Badge variant="outline"
                                       className="border-lamp/30 bg-lamp/10 text-lamp gap-1"><X
                                    className="h-3 w-3"/> {t("unverified")}</Badge>
                                <button onClick={handleResendVerification} disabled={isResending}
                                        className="text-xs text-primary hover:text-primary/80 transition-colors disabled:opacity-50">
                                    {isResending ? t('common:status.sending') : t('resend')}
                                </button>
                            </div>
                        )}
                    </div>
                )}
            </motion.div>

            <AnimatePresence>
                {message && (
                    <motion.div initial={{opacity: 0, y: -10}} animate={{opacity: 1, y: 0}} exit={{opacity: 0}}
                                className={`rounded-xl border p-3 text-center text-sm ${message.type === 'success' ? 'border-green-500/30 bg-green-900/20 text-green-400' : 'border-red-500/30 bg-red-900/20 text-red-400'}`}>
                        {message.text}
                    </motion.div>
                )}
            </AnimatePresence>

            {invites.length > 0 && (
                <motion.div initial={{opacity: 0, y: 10}} animate={{opacity: 1, y: 0}}
                            className="rounded-2xl panel p-5"
                >
                    <h2 className="mb-3 flex items-center gap-2 text-base font-semibold text-foreground">
                        <UserPlus className="h-5 w-5 text-primary"/>{t("invites", {count: invites.length})}
                    </h2>
                    <div className="space-y-3">
                        {invites.map(invite => (
                            <div key={invite.id}
                                 className="flex items-center justify-between gap-3 rounded-xl bg-card/60 p-4">
                                <div className="min-w-0">
                                    <p className="break-words font-medium text-foreground">{invite.sender?.firstName} {invite.sender?.lastName}</p>
                                    <p className="text-sm text-muted-foreground">{t("couple:invites.wants")}</p>
                                </div>
                                <div className="flex shrink-0 gap-2">
                                    <button onClick={() => handleAcceptInvite(invite.id)} aria-label={t("couple:invites.accept")}
                                            className="rounded-lg bg-green-600/20 p-2 text-green-400 transition-colors hover:bg-green-600/40">
                                        <Check className="h-5 w-5"/></button>
                                    <button onClick={() => handleRejectInvite(invite.id)} aria-label={t("couple:invites.decline")}
                                            className="rounded-lg bg-red-600/20 p-2 text-red-400 transition-colors hover:bg-red-600/40">
                                        <X className="h-5 w-5"/></button>
                                </div>
                            </div>
                        ))}
                    </div>
                </motion.div>
            )}

            <motion.div initial={{opacity: 0, y: 10}} animate={{opacity: 1, y: 0}} transition={{delay: 0.05}}
                        className="rounded-2xl panel p-5"
            >
                <h2 className="mb-3 flex items-center gap-2 text-base font-semibold text-foreground">
                    <Heart className="h-5 w-5 text-accent"/> {t("common:nav.couple")}
                </h2>
                {partner ? (
                    <div className="space-y-4">
                        <div className="flex flex-wrap items-center gap-x-4 gap-y-3">
                            <div className="flex items-center gap-3">
                                <Avatar src={currentUser?.avatar_url} fallback={(currentUser.firstname || fullName || '?')[0].toUpperCase()}
                                        className="h-10 w-10 bg-primary font-bold text-primary-foreground"/>
                                <span
                                    className="text-sm font-medium text-foreground">{currentUser.firstname || fullName}</span>
                            </div>
                            <Heart className="h-4 w-4 fill-accent text-accent"/>
                            <div className="flex items-center gap-3">
                                <Avatar src={partner?.avatarUrl} fallback={(partner.firstName || partner.username || '?')[0].toUpperCase()}
                                        className="h-10 w-10 bg-accent font-bold text-accent-foreground"/>
                                <span
                                    className="text-sm font-medium text-foreground">{partner.firstName} {partner.lastName}</span>
                            </div>
                            <Badge variant="outline"
                                   className="ml-auto border-green-600/30 bg-green-900/30 text-xs text-green-400">{t("couple:connected")}</Badge>
                        </div>
                        <button onClick={() => setShowBreakConfirm(true)}
                                className="flex w-full items-center justify-center gap-2 rounded-xl border border-border bg-background py-2.5 text-sm text-muted-foreground transition-all hover:border-red-500/40 hover:text-red-400">
                            <Unlink className="h-4 w-4"/> {t("breakLink")}
                        </button>
                    </div>
                ) : (
                    <div className="py-4 text-center">
                        <Users className="mx-auto mb-2 h-10 w-10 text-muted-foreground"/>
                        <p className="mb-3 text-sm text-muted-foreground">{t("noPartner")}</p>
                        <Link to={createPageUrl("Couple")}
                              className="inline-block rounded-xl bg-primary shadow-ticket px-5 py-2 text-sm font-semibold text-primary-foreground transition-opacity hover:opacity-90">
                            {t("goCouple")}
                        </Link>
                    </div>
                )}
            </motion.div>

            <div className="grid grid-cols-2 gap-4 [&>*]:min-w-0 [&>*]:px-3">
                <motion.div initial={{opacity: 0, y: 10}} animate={{opacity: 1, y: 0}} transition={{delay: 0.1}}
                            className="rounded-2xl panel p-5 text-center">
                    <div className="mb-1 text-3xl font-bold text-foreground">{stats.favorites}</div>
                    <div className="text-sm text-muted-foreground">{t("stats.favorites")}</div>
                </motion.div>
                <motion.div initial={{opacity: 0, y: 10}} animate={{opacity: 1, y: 0}} transition={{delay: 0.15}}
                            className="rounded-2xl panel p-5 text-center">
                    <div className="mb-1 flex min-h-9 items-center justify-center text-xl font-bold text-foreground sm:text-3xl">
                        {stats.joinDate ? new Date(stats.joinDate).toLocaleDateString(currentLanguage(), MONTH_YEAR) : t('notAvailable')}
                    </div>
                    <div className="text-sm text-muted-foreground">{t("stats.memberSince")}</div>
                </motion.div>
            </div>

            <motion.div initial={{opacity: 0, y: 10}} animate={{opacity: 1, y: 0}} transition={{delay: 0.2}}
                        className="space-y-2"
            >
                {currentUser?.role === 'ADMIN' && (
                    <Link to={createPageUrl("Statistics")}
                          className="flex items-center gap-3 rounded-xl glass px-5 py-3 text-sm font-medium text-foreground transition-colors hover:border-primary/30">
                        <BarChart3 className="h-4 w-4 text-primary"/> {t("statistics")}
                    </Link>
                )}
                <Link to={createPageUrl("Favorites")}
                      className="flex items-center gap-3 rounded-xl glass px-5 py-3 text-sm font-medium text-foreground transition-colors hover:border-primary/30">
                    <Heart className="h-4 w-4 text-accent"/> {t("myFavorites")}
                </Link>
                {plans.length > 0 ? (
                    !showSubscription ? (
                        <button onClick={() => setShowSubscription(true)} aria-expanded="false"
                                className="flex w-full items-center justify-center gap-2 rounded-xl border border-primary/30 bg-card px-5 py-3 text-sm font-medium text-foreground transition-colors hover:border-primary">
                            <Crown className="h-4 w-4 text-primary"/>{t("subscription.yourPlan")}<ChevronDown className="ml-auto h-4 w-4 text-muted-foreground"/>
                        </button>
                    ) : (
                        <div className="rounded-xl border border-primary/30 bg-card p-5">
                            <div className="mb-4 flex items-center justify-between">
                                <h2 className="flex items-center gap-2 text-base font-semibold text-foreground"><Crown className="h-5 w-5 text-primary"/>{t("subscription.yourPlan")}</h2>
                                <button onClick={() => setShowSubscription(false)} aria-label={t("common:actions.collapse")} aria-expanded="true" className="text-muted-foreground hover:text-foreground"><ChevronUp className="h-5 w-5"/></button>
                            </div>
                            <dl className="space-y-3 text-sm text-muted-foreground mb-4">
                                {plans.map((p) => (
                                    <div key={p.plan} className="flex justify-between gap-4 border-b border-border pb-2" data-testid={`owned-${p.plan}`}>
                                        <dt>{t(`subscription.plans.${p.plan}`, {slots: p.slots})}</dt>
                                        <dd className="text-right font-medium text-foreground">
                                            {p.amount != null
                                                ? t("subscription.pricePerMonth", {price: formatPrice(p.amount, currentLanguage())})
                                                : p.endsAt
                                                    ? t("subscription.trialEnds", {date: new Date(p.endsAt).toLocaleDateString(currentLanguage())})
                                                    : t("subscription.included")}
                                        </dd>
                                    </div>
                                ))}
                            </dl>
                            {hasOwnPaidPlan(currentUser) && (
                                <>
                                    <p className="text-xs italic mb-4 opacity-80 text-muted-foreground">{t("subscription.portalHint")}</p>
                                    <button onClick={handleManageSubscription} disabled={isManagingSub}
                                            className="mb-2 flex w-full items-center justify-center gap-2 rounded-xl border border-border bg-background py-2.5 text-sm font-medium text-foreground transition-colors hover:bg-secondary disabled:opacity-50">
                                        {isManagingSub ? <Loader2 className="h-4 w-4 animate-spin"/> : null}
                                        {isManagingSub ? t('subscription.redirecting') : t('subscription.manageStripe')}
                                    </button>
                                </>
                            )}
                            <Link to={createPageUrl("Pricing")} className="block text-center text-sm font-medium text-primary hover:underline">
                                {t("subscription.comparePlans")}
                            </Link>
                        </div>
                    )
                ) : (
                    <Link to={createPageUrl("Pricing")}
                          className="flex items-center gap-3 rounded-xl border border-primary/30 bg-primary/5 px-5 py-3 text-sm font-medium text-primary transition-colors hover:bg-primary/10">
                        <Crown className="h-4 w-4 text-primary"/> {t("upgrade")}
                    </Link>
                )}
            </motion.div>

            <div className="flex items-center justify-between rounded-2xl panel px-5 py-3 text-sm font-medium text-foreground">
                <span>{t("common:language.label")}</span>
                <LanguageSwitcher id="language-switcher-profile"/>
            </div>

            <NotificationSettings/>

            <WatchSettings/>

            <SkipSettings/>

            <AccountDataSettings/>

            <motion.div initial={{opacity: 0, y: 10}} animate={{opacity: 1, y: 0}} transition={{delay: 0.25}}>
                {!showPasswordForm ? (
                    <button onClick={() => setShowPasswordForm(true)}
                            className="flex w-full items-center justify-center gap-2 rounded-2xl panel px-5 py-3 text-sm font-medium text-foreground transition-colors hover:border-primary/30">
                        <Lock className="h-4 w-4 text-primary"/>{t("password.title")}<ChevronDown
                        className="ml-auto h-4 w-4 text-muted-foreground"/>
                    </button>
                ) : (
                    <div className="rounded-2xl panel p-5">
                        <div className="mb-4 flex items-center justify-between">
                            <h2 className="flex items-center gap-2 text-base font-semibold text-foreground"><Lock
                                className="h-5 w-5 text-primary"/>{t("password.title")}</h2>
                            <button onClick={() => setShowPasswordForm(false)} aria-label={t("common:actions.collapse")}
                                    className="text-muted-foreground hover:text-foreground"><ChevronUp
                                className="h-5 w-5"/></button>
                        </div>
                        <form onSubmit={handleResetPassword} className="space-y-3">
                            <div className="relative">
                                <input type={showCurrentPw ? 'text' : 'password'} placeholder={t("password.current")} aria-label={t("password.current")}
                                       value={currentPassword} onChange={(e) => setCurrentPassword(e.target.value)}
                                       required
                                       className="w-full rounded-xl border border-border bg-background px-4 py-2.5 pr-10 text-sm text-foreground placeholder-muted-foreground focus:border-primary focus:outline-none"/>
                                <button type="button" onClick={() => setShowCurrentPw(!showCurrentPw)}
                                        aria-label={showCurrentPw ? t("auth:reset.hidePassword") : t("auth:reset.showPassword")}
                                        className="absolute right-3 top-1/2 -translate-y-1/2 text-muted-foreground hover:text-foreground">
                                    {showCurrentPw ? <EyeOff className="h-4 w-4"/> : <Eye className="h-4 w-4"/>}
                                </button>
                            </div>
                            <div className="relative">
                                <input type={showNewPw ? 'text' : 'password'} placeholder={t("password.new")} aria-label={t("password.new")}
                                       value={newPassword} onChange={(e) => setNewPassword(e.target.value)} required
                                       minLength={8}
                                       className="w-full rounded-xl border border-border bg-background px-4 py-2.5 pr-10 text-sm text-foreground placeholder-muted-foreground focus:border-primary focus:outline-none"/>
                                <button type="button" onClick={() => setShowNewPw(!showNewPw)}
                                        aria-label={showNewPw ? t("auth:reset.hidePassword") : t("auth:reset.showPassword")}
                                        className="absolute right-3 top-1/2 -translate-y-1/2 text-muted-foreground hover:text-foreground">
                                    {showNewPw ? <EyeOff className="h-4 w-4"/> : <Eye className="h-4 w-4"/>}
                                </button>
                            </div>
                            <input type="password" placeholder={t("auth:reset.confirmPassword")} aria-label={t("auth:reset.confirmPassword")} value={confirmPassword}
                                   onChange={(e) => setConfirmPassword(e.target.value)} required
                                   className="w-full rounded-xl border border-border bg-background px-4 py-2.5 text-sm text-foreground placeholder-muted-foreground focus:border-primary focus:outline-none"/>
                            <button type="submit"
                                    disabled={isResettingPw || !currentPassword || !newPassword || !confirmPassword}
                                    className="flex w-full items-center justify-center gap-2 rounded-xl bg-primary shadow-ticket py-2.5 text-sm font-medium text-primary-foreground disabled:opacity-50">
                                {isResettingPw ? <Loader2 className="h-4 w-4 animate-spin"/> :
                                    <Lock className="h-4 w-4"/>}{isResettingPw ? t('password.updating') : t('password.update')}
                            </button>
                        </form>
                    </div>
                )}
            </motion.div>

            {pwMessage && (
                <p role={pwMessage.type === 'success' ? 'status' : 'alert'}
                   className={`rounded-xl border p-3 text-center text-sm ${pwMessage.type === 'success' ? 'border-green-500/30 bg-green-900/20 text-green-400' : 'border-red-500/30 bg-red-900/20 text-red-400'}`}>
                    {pwMessage.text}
                </p>
            )}

            <motion.div initial={{opacity: 0, y: 10}} animate={{opacity: 1, y: 0}} transition={{delay: 0.3}}
                        className="pt-2 text-center">
                <button onClick={handleLogout}
                        className="inline-flex items-center gap-2 rounded-xl glass px-5 py-2.5 text-sm text-muted-foreground transition-colors hover:border-red-500/30 hover:text-red-400">
                    <LogOut className="h-4 w-4"/>{t("logout")}
                </button>
            </motion.div>

            <ModalOverlay open={showBreakConfirm} onClose={() => setShowBreakConfirm(false)} labelledBy="break-couple-title">
                <div className="mb-6 text-center">
                    <div
                        className="mx-auto mb-4 flex h-16 w-16 items-center justify-center rounded-full border border-red-500/30 bg-red-900/30">
                        <Unlink className="h-8 w-8 text-red-400"/></div>
                    <h2 id="break-couple-title" className="mb-2 text-xl font-bold text-foreground">{t("breakDialog.title")}</h2>
                    <p className="text-sm text-muted-foreground">{t("breakDialog.body")}</p>
                </div>
                <div className="flex gap-3">
                    <button onClick={() => setShowBreakConfirm(false)}
                            className="flex-1 rounded-xl border border-border bg-secondary px-4 py-3 text-foreground hover:bg-secondary/80">{t("common:actions.cancel")}
                    </button>
                    <button onClick={handleBreakCouple} disabled={isBreaking}
                            className="flex flex-1 items-center justify-center gap-2 rounded-xl bg-red-600 px-4 py-3 font-semibold text-white hover:bg-red-700 disabled:opacity-50">
                        {isBreaking ? <Loader2 className="h-5 w-5 animate-spin"/> :
                            <Unlink className="h-4 w-4"/>}{isBreaking ? t('breakDialog.breaking') : t('breakDialog.confirm')}
                    </button>
                </div>
            </ModalOverlay>
        </div>
    );
}