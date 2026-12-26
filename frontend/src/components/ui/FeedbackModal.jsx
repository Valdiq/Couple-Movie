import React, {useEffect, useRef, useState} from "react";
import {
    Dialog,
    DialogContent,
    DialogDescription,
    DialogHeader,
    DialogTitle,
} from "@/components/ui/dialog";
import {Button} from "@/components/ui/button";
import {Textarea} from "@/components/ui/textarea";
import {Select, SelectContent, SelectItem, SelectTrigger, SelectValue} from "@/components/ui/select";
import {Loader2} from "lucide-react";
import {submitFeedback} from "@/services/supportService";
import {useTranslation} from "react-i18next";

export function FeedbackModal({isOpen, onClose}) {
    const {t} = useTranslation();
    const [topic, setTopic] = useState("");
    const [message, setMessage] = useState("");
    const [loading, setLoading] = useState(false);
    const [success, setSuccess] = useState(false);
    const [error, setError] = useState(null);
    const closing = useRef(null);
    useEffect(() => () => clearTimeout(closing.current), []);

    const handleSubmit = async (e) => {
        e.preventDefault();
        if (!topic || !message) return;

        setLoading(true);
        setError(null);
        try {
            await submitFeedback({topic, message});
            setSuccess(true);
            closing.current = setTimeout(handleClose, 3000);
        } catch (err) {
            console.error(err);
            setError(t("feedback.error"));
        } finally {
            setLoading(false);
        }
    };

    const handleClose = () => {
        // Closed by hand first: the timer must not close a new message being written.
        clearTimeout(closing.current);
        setSuccess(false);
        setTopic("");
        setMessage("");
        setError(null);
        onClose();
    };

    return (
        <Dialog open={isOpen} onOpenChange={(open) => !open && handleClose()}>
            <DialogContent className="sm:max-w-md">
                <DialogHeader>
                    <DialogTitle>{t("nav.help")}</DialogTitle>
                    <DialogDescription>
                        {t("feedback.intro")}
                    </DialogDescription>
                </DialogHeader>

                {success ? (
                    <div
                        className="flex flex-col items-center justify-center py-8 text-center animate-in fade-in zoom-in duration-300">
                        <div className="mb-4 text-5xl">✉️</div>
                        <h3 className="mb-2 text-xl font-bold text-foreground">{t("feedback.sentTitle")}</h3>
                        <p className="text-sm text-muted-foreground">{t("feedback.sentBody")}</p>
                    </div>
                ) : (
                    <form onSubmit={handleSubmit} className="flex flex-col gap-5 pt-2">
                        {error && (
                            <div className="rounded-lg bg-destructive/10 p-3 text-sm font-medium text-destructive">
                                {error}
                            </div>
                        )}

                        <div className="flex flex-col gap-2">
                            <label className="text-sm font-semibold text-foreground">{t("feedback.topic")}</label>
                            <Select value={topic} onValueChange={setTopic}>
                                <SelectTrigger className="w-full" aria-label={t("feedback.topic")}>
                                    <SelectValue placeholder={t("feedback.topicPlaceholder")}/>
                                </SelectTrigger>
                                <SelectContent>
                                    <SelectItem value="Bug Report">🐛 {t("feedback.topics.bug")}</SelectItem>
                                    <SelectItem value="Feature Suggestion">💡 {t("feedback.topics.feature")}</SelectItem>
                                    <SelectItem value="Movie Missing">🎬 {t("feedback.topics.missing")}</SelectItem>
                                    <SelectItem value="Need Help">❓ {t("feedback.topics.help")}</SelectItem>
                                    <SelectItem value="General Feedback">💭 {t("feedback.topics.general")}</SelectItem>
                                </SelectContent>
                            </Select>
                        </div>

                        <div className="flex flex-col gap-2">
                            <label htmlFor="feedback-message" className="text-sm font-semibold text-foreground">{t("feedback.message")}</label>
                            <Textarea
                                id="feedback-message"
                                placeholder={t("feedback.messagePlaceholder")}
                                rows={5}
                                value={message}
                                onChange={(e) => setMessage(e.target.value)}
                                className="resize-none focus-visible:ring-primary"
                            />
                        </div>

                        <div className="flex justify-end gap-3 mt-2">
                            <Button type="button" variant="outline" onClick={handleClose}>
                                {t("actions.cancel")}
                            </Button>
                            <Button type="submit" disabled={!topic || !message || loading} className="min-w-[120px]">
                                {loading ? <Loader2 className="mr-2 h-4 w-4 animate-spin"/> : null}
                                {loading ? t("feedback.sending") : t("feedback.send")}
                            </Button>
                        </div>
                    </form>
                )}
            </DialogContent>
        </Dialog>
    );
}
