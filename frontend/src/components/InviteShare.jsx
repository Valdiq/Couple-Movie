import React, {useState} from "react";
import {Check, Copy, Link2, Share2} from "lucide-react";
import {useTranslation} from "react-i18next";
import {Link} from "react-router-dom";
import {createPageUrl} from "@/utils";
import {inviteLink, inviteService} from "@/services/inviteService";

// F-01: create an invite link (to this session, or to a new starter deck when no session is given), then copy it,
// share it with the phone's share sheet, or revoke it. The token is shown only here, right after it is created.

const primaryButton = "inline-flex cursor-pointer items-center justify-center gap-2 rounded-xl bg-gradient-to-r from-primary to-accent px-5 py-2.5 font-semibold text-primary-foreground transition-opacity hover:opacity-90 disabled:cursor-not-allowed disabled:opacity-50";
const secondaryButton = "inline-flex cursor-pointer items-center justify-center gap-2 rounded-xl border border-border px-4 py-2 font-medium text-foreground transition-colors hover:bg-secondary disabled:cursor-not-allowed disabled:opacity-50";

const errorText = (error, t) => error?.response?.data?.message || error?.message || t("error");

export default function InviteShare({sessionId, compact = false}) {
    const {t, i18n} = useTranslation("swipe");
    const [invite, setInvite] = useState(null);
    const [busy, setBusy] = useState(false);
    const [error, setError] = useState(null);
    const [status, setStatus] = useState("");

    const link = invite ? inviteLink(invite.token) : "";
    const canShare = typeof navigator !== "undefined" && typeof navigator.share === "function";

    const create = async () => {
        setBusy(true);
        setError(null);
        try {
            setInvite(await inviteService.create(sessionId));
            setStatus(t("invite.created"));
        } catch (e) {
            setError(errorText(e, t));
        } finally {
            setBusy(false);
        }
    };

    const copy = async () => {
        try {
            await navigator.clipboard.writeText(link);
            setStatus(t("invite.copied"));
        } catch {
            setStatus(t("invite.copyFailed"));
        }
    };

    const share = async () => {
        try {
            await navigator.share({title: t("invite.shareTitle"), text: t("invite.shareText"), url: link});
        } catch {
            // Cancelled by the user: nothing to do.
        }
    };

    const revoke = async () => {
        setBusy(true);
        setError(null);
        try {
            await inviteService.revoke(invite.id);
            setInvite(null);
            setStatus(t("invite.revoked"));
        } catch (e) {
            setError(errorText(e, t));
        } finally {
            setBusy(false);
        }
    };

    const expires = invite ? new Date(`${invite.expiresAt}Z`).toLocaleString(i18n.language,
        {dateStyle: "medium", timeStyle: "short"}) : "";

    return (
        <div>
            <p aria-live="polite" className="sr-only">{status}</p>
            {!invite ? (
                <button type="button" className={compact ? secondaryButton : primaryButton} onClick={create} disabled={busy}>
                    <Link2 className="h-4 w-4" aria-hidden="true"/>
                    {busy ? t("invite.creating") : t("invite.create")}
                </button>
            ) : (
                <div className="space-y-3">
                    <div>
                        <label htmlFor={`invite-link-${invite.id}`} className="mb-1 block text-sm font-medium text-foreground">
                            {t("invite.linkLabel")}
                        </label>
                        <input id={`invite-link-${invite.id}`} readOnly value={link} onFocus={(e) => e.target.select()}
                               className="w-full rounded-xl border border-border bg-background px-3 py-2 text-sm text-foreground"/>
                        <p className="mt-1 text-xs text-muted-foreground">{t("invite.expires", {date: expires})}</p>
                    </div>
                    <div className="flex flex-wrap gap-2">
                        <button type="button" className={primaryButton} onClick={copy}>
                            {status === t("invite.copied") ? <Check className="h-4 w-4" aria-hidden="true"/>
                                : <Copy className="h-4 w-4" aria-hidden="true"/>}
                            {t("invite.copy")}
                        </button>
                        {canShare && (
                            <button type="button" className={secondaryButton} onClick={share}>
                                <Share2 className="h-4 w-4" aria-hidden="true"/>{t("invite.share")}
                            </button>
                        )}
                        {!sessionId && (
                            <Link to={`${createPageUrl("Swipe")}?session=${invite.sessionId}`} className={secondaryButton}>
                                {t("invite.openSession")}
                            </Link>
                        )}
                        <button type="button" className={secondaryButton} onClick={revoke} disabled={busy}>
                            {t("invite.revoke")}
                        </button>
                    </div>
                </div>
            )}
            {error && <p role="alert" className="mt-2 text-sm text-red-400">{error}</p>}
        </div>
    );
}
