import {useEffect, useRef} from "react";
import {useTranslation} from "react-i18next";
import {useNavigate} from "react-router-dom";
import {createPageUrl} from "@/utils";
import {useAuth} from "@/lib/AuthContext";
import {useToast} from "@/components/ui/use-toast";
import {clearPendingGuest, inviteService, pendingGuest} from "@/services/inviteService";

// F-01: once someone who swiped as a guest is signed in (new account by email or Google, or an existing one), their
// guest swipes move to the account and they become the inviter's partner when both are single. Runs once per pass.
export default function GuestClaim() {
    const {t} = useTranslation("swipe");
    const {user, refreshUser} = useAuth();
    const {toast} = useToast();
    const navigate = useNavigate();
    const claiming = useRef(false);

    useEffect(() => {
        const pass = user ? pendingGuest() : null;
        if (!pass || claiming.current) return;
        claiming.current = true;
        inviteService.accept(pass.inviteToken, pass.guestToken).then((result) => {
            clearPendingGuest();
            toast({
                title: t("invite.claimedTitle"),
                description: result.partnerLinked ? t("invite.claimedPartner") : t("invite.claimedSession"),
            });
            refreshUser?.();
            navigate(`${createPageUrl("Swipe")}?session=${result.sessionId}`);
        }).catch((e) => {
            // A pass that can no longer be used (expired, revoked, own link) is dropped; a network error retries later.
            if (e?.response && e.response.status < 500) clearPendingGuest();
        }).finally(() => {
            claiming.current = false;
        });
    }, [user, refreshUser, toast, navigate, t]);

    return null;
}
