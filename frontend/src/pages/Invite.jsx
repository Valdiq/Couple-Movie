import React, {useEffect, useMemo, useState} from "react";
import {Loader2, Sparkles} from "lucide-react";
import {useTranslation} from "react-i18next";
import {Link, useLocation, useNavigate} from "react-router-dom";
import {createPageUrl} from "@/utils";
import {isServerUnreachable} from "@/lib/publicRoutes";
import ServerUnreachable from "@/components/ui/ServerUnreachable";
import {useAuth} from "@/lib/AuthContext";
import {GOOGLE_LOGIN_URL} from "@/api/config";
import {clearPendingGuest, inviteService, pendingGuest, savePendingGuest} from "@/services/inviteService";
import {Session} from "@/pages/LiveSwipe";

// F-01: the page an invite link opens (/invite#<token>). Without an account the invitee gives only a display name
// and swipes as a guest; signed in, they join as themselves. A guest is offered sign-up (email or Google); after it
// the app claims the guest pass (see GuestClaim) and the swipes move to the new account.

const card = "rounded-2xl panel p-5";
const primaryButton = "inline-flex cursor-pointer items-center justify-center gap-2 rounded-xl bg-primary shadow-ticket px-5 py-2.5 font-semibold text-primary-foreground transition-opacity hover:opacity-90 disabled:cursor-not-allowed disabled:opacity-50";
const secondaryButton = "inline-flex cursor-pointer items-center justify-center gap-2 rounded-xl glass px-4 py-2 font-medium text-foreground transition-colors hover:bg-white/10 disabled:cursor-not-allowed disabled:opacity-50";

const errorText = (error, t) => error?.response?.data?.message || error?.message || t("error");

export default function Invite() {
    const {t} = useTranslation("swipe");
    const {user} = useAuth();
    const location = useLocation();
    const navigate = useNavigate();
    const token = decodeURIComponent((location.hash || "").replace(/^#/, ""));
    const [preview, setPreview] = useState(null);
    const [invalid, setInvalid] = useState(false);
    const [unreachable, setUnreachable] = useState(false); // no answer says nothing about the link
    const [attempt, setAttempt] = useState(0);
    const [pass, setPass] = useState(() => {
        const saved = pendingGuest();
        return saved && saved.inviteToken === token ? saved : null;
    });
    const [name, setName] = useState("");
    const [busy, setBusy] = useState(false);
    const [error, setError] = useState(null);

    useEffect(() => {
        if (!token) {
            setInvalid(true);
            return undefined;
        }
        let alive = true;
        setUnreachable(false);
        inviteService.preview(token).then((p) => alive && setPreview(p))
            .catch((e) => alive && (isServerUnreachable(e) ? setUnreachable(true) : setInvalid(true)));
        return () => {
            alive = false;
        };
    }, [token, attempt]);

    const client = useMemo(() => {
        if (!pass) return null;
        const base = inviteService.guestClient(pass.guestToken);
        // An expired or revoked guest pass sends the guest back to the name form.
        return {
            ...base,
            load: () => base.load().catch((e) => {
                if (e?.response?.status === 401) {
                    clearPendingGuest();
                    setPass(null);
                }
                throw e;
            }),
        };
    }, [pass]);

    const joinAsGuest = async (event) => {
        event.preventDefault();
        if (!name.trim()) {
            setError(t("invite.nameRequired"));
            return;
        }
        setBusy(true);
        setError(null);
        try {
            const joined = await inviteService.joinAsGuest(token, name.trim());
            const saved = {inviteToken: token, guestToken: joined.guestToken, sessionId: joined.sessionId,
                expiresAt: joined.expiresAt};
            savePendingGuest(saved);
            setPass(saved);
        } catch (e) {
            setError(errorText(e, t));
        } finally {
            setBusy(false);
        }
    };

    const joinSignedIn = async () => {
        setBusy(true);
        setError(null);
        try {
            const accepted = await inviteService.accept(token);
            navigate(`${createPageUrl("Swipe")}?session=${accepted.sessionId}`);
        } catch (e) {
            setError(errorText(e, t));
            setBusy(false);
        }
    };

    if (pass && client && !user) {
        const signUp = (
            <section aria-labelledby="keep-title" className={`${card} mb-4`}>
                <h2 id="keep-title" className="mb-1 text-lg font-semibold text-foreground">{t("invite.keepTitle")}</h2>
                <p className="mb-3 text-sm text-muted-foreground">{t("invite.keepBody")}</p>
                <div className="flex flex-wrap gap-2">
                    <Link to="/register" className={primaryButton}>{t("invite.signUpEmail")}</Link>
                    <a href={GOOGLE_LOGIN_URL} className={secondaryButton}>{t("invite.signUpGoogle")}</a>
                    <Link to="/login" className={secondaryButton}>{t("invite.logIn")}</Link>
                </div>
            </section>
        );
        return <Session key={pass.guestToken} id={pass.sessionId} client={client} guestPanel={signUp}/>;
    }

    if (unreachable) return <ServerUnreachable onRetry={() => setAttempt((n) => n + 1)}/>;

    return (
        <div className="mx-auto flex min-h-[70vh] max-w-md flex-col justify-center px-4 py-8">
            {invalid ? (
                <div className={`${card} text-center`}>
                    <h1 className="mb-2 text-2xl font-bold text-foreground">{t("invite.invalidTitle")}</h1>
                    <p className="mb-4 text-muted-foreground">{t("invite.invalidBody")}</p>
                    <Link to="/" className={secondaryButton}>{t("invite.home")}</Link>
                </div>
            ) : !preview ? (
                <div className="flex justify-center">
                    <h1 className="sr-only">{t("invite.loadingTitle")}</h1>
                    <Loader2 className="h-8 w-8 animate-spin text-primary" aria-label={t("loading")}/>
                </div>
            ) : (
                <div className={card}>
                    <h1 className="mb-2 flex items-center gap-2 text-2xl font-bold text-foreground">
                        <Sparkles className="h-6 w-6 text-primary" aria-hidden="true"/>
                        {t("invite.heading", {name: preview.inviterName})}
                    </h1>
                    <p className="mb-5 text-muted-foreground">
                        {preview.kind === "INVITE" ? t("invite.bodyDeck") : t("invite.bodyLive")}
                    </p>
                    {user ? (
                        <button type="button" className={`${primaryButton} w-full`} onClick={joinSignedIn} disabled={busy}>
                            {busy ? t("invite.joining") : t("invite.joinAsMe")}
                        </button>
                    ) : (
                        <form onSubmit={joinAsGuest} noValidate>
                            <label htmlFor="guest-name" className="mb-1 block text-sm font-medium text-foreground">
                                {t("invite.nameLabel")}
                            </label>
                            <input id="guest-name" value={name} onChange={(e) => setName(e.target.value)} maxLength={40}
                                   autoComplete="nickname" aria-describedby="guest-name-hint"
                                   className="mb-1 w-full rounded-xl border border-border bg-background px-3 py-2 text-sm text-foreground"/>
                            <p id="guest-name-hint" className="mb-4 text-xs text-muted-foreground">{t("invite.nameHint")}</p>
                            <button type="submit" className={`${primaryButton} w-full`} disabled={busy}>
                                {busy ? t("invite.joining") : t("invite.joinAsGuest")}
                            </button>
                            <p className="mt-4 text-center text-sm text-muted-foreground">
                                {t("invite.haveAccount")}{" "}
                                <Link to="/login" className="font-medium text-primary underline-offset-2 hover:underline">
                                    {t("invite.logIn")}
                                </Link>
                            </p>
                        </form>
                    )}
                    {error && <p role="alert" className="mt-3 text-sm text-red-400">{error}</p>}
                </div>
            )}
        </div>
    );
}
