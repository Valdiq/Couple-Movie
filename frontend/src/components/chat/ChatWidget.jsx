import React, {useState, useRef, useEffect, useCallback} from 'react';
import {motion, AnimatePresence} from 'framer-motion';
import {MessageCircle, X, Minimize2, Sparkles, Send, Loader2, Plus, Check, RotateCcw} from 'lucide-react';
import {Button} from '@/components/ui/button';
import ReactMarkdown from 'react-markdown';
import {aiChatService} from '@/services/aiChatService';
import {Movie} from '@/entities/Movie';
import MovieDetails from '@/components/movie/MovieDetails';
import {useAuth} from '@/lib/AuthContext';
import {Trans, useTranslation} from 'react-i18next';
import i18n from '@/i18n';
import {translateProblem} from '@/api/axios';
import {useScrollLock} from '@/lib/useScrollLock';
import Poster from '@/components/ui/Poster';

const PHONE = '(max-width: 639px)';

/** True below the `sm` breakpoint, where the chat is a full-screen sheet. */
function usePhone() {
    const [phone, setPhone] = useState(() => typeof window !== 'undefined' && Boolean(window.matchMedia?.(PHONE).matches));
    useEffect(() => {
        const mq = window.matchMedia?.(PHONE);
        if (!mq) return undefined;
        const onChange = () => setPhone(mq.matches);
        mq.addEventListener?.('change', onChange);
        return () => mq.removeEventListener?.('change', onChange);
    }, []);
    return phone;
}

/**
 * R-02: on phones the sheet follows the visual viewport, so the input stays right above the on-screen keyboard
 * (iOS shrinks only the visual viewport and may shift it) and the header never slides off the top.
 */
function useVisualViewportBox(active) {
    const [box, setBox] = useState(null);
    useEffect(() => {
        const vv = window.visualViewport;
        if (!active || !vv) {
            setBox(null);
            return undefined;
        }
        const update = () => setBox({top: Math.round(vv.offsetTop), height: Math.round(vv.height)});
        update();
        vv.addEventListener('resize', update);
        vv.addEventListener('scroll', update);
        return () => {
            vv.removeEventListener('resize', update);
            vv.removeEventListener('scroll', update);
        };
    }, [active]);
    return box;
}

// IMP-16: card data comes from the server, which only sends films that exist in our catalogue.
function ChatMovieCard({film, onClick}) {
    return (
        <button
            type="button"
            data-imdb={film.imdbId}
            onClick={() => onClick(film.imdbId)}
            className="flex items-center gap-2 my-1.5 p-1.5 pr-3 rounded-xl bg-primary/5 hover:bg-primary/15 border border-primary/20 hover:border-primary/40 transition-all cursor-pointer text-left group w-full max-w-[260px]"
        >
            <Poster src={film.poster} imdbId={film.imdbId} className="h-14 w-10 shrink-0 rounded-lg shadow-sm"/>
            <div className="min-w-0">
                <p className="text-xs font-semibold text-foreground group-hover:text-primary transition-colors line-clamp-2 leading-tight">
                    {film.title}
                </p>
                <p className="text-xs text-muted-foreground mt-0.5">
                    {film.year || ''}{film.imdbRating ? ` · ⭐ ${film.imdbRating}` : ''}
                </p>
            </div>
        </button>
    );
}

/** P5.2: the list name comes from the stable `list` id; the server's English `label` is only a fallback. */
function listName(t, action) {
    return t(`lists.${action.list}`, {defaultValue: action.label});
}

function ActionPrompt({action, onAnswer}) {
    const {t} = useTranslation('chat');
    const [state, setState] = useState({status: 'pending', message: ''});
    const answer = async (confirm) => {
        setState({status: 'busy', message: ''});
        try {
            const result = await onAnswer(action, confirm);
            const message = confirm
                ? t('action.added', {title: action.title, list: listName(t, action)})
                : t('action.declined');
            setState({status: confirm ? 'added' : 'declined', message: result ? message : ''});
        } catch (error) {
            setState({status: 'pending', message: error.response?.data?.detail || t('action.failed')});
        }
    };
    if (state.status === 'added' || state.status === 'declined') {
        return (
            <p className="mt-2 flex items-center gap-1.5 text-xs text-muted-foreground">
                <Check className="w-3 h-3"/> {state.message}
            </p>
        );
    }
    return (
        <div className="mt-2 rounded-xl border border-primary/20 bg-primary/5 p-2 text-xs">
            <p className="mb-2 text-foreground">
                <Trans t={t} i18nKey="action.ask" values={{title: action.title, list: listName(t, action)}}
                       components={{strong: <strong/>}}/>
            </p>
            <div className="flex gap-2">
                <Button size="sm" className="h-7 px-3 text-xs" disabled={state.status === 'busy'}
                        onClick={() => answer(true)}>{t('action.confirm')}</Button>
                <Button size="sm" variant="outline" className="h-7 px-3 text-xs" disabled={state.status === 'busy'}
                        onClick={() => answer(false)}>{t('action.decline')}</Button>
            </div>
            {state.message && <p className="mt-1.5 text-destructive">{state.message}</p>}
        </div>
    );
}

const MOVIE_LINK_REGEX = /\[([^\]]+)\]\(movie:\/\/([^)]+)\)/g;

function ChatMarkdown({content, onMovieClick}) {
    const segments = [];
    let lastIndex = 0;
    let match;

    const regex = new RegExp(MOVIE_LINK_REGEX.source, 'g');
    while ((match = regex.exec(content)) !== null) {
        if (match.index > lastIndex) {
            segments.push({type: 'text', value: content.slice(lastIndex, match.index)});
        }
        segments.push({type: 'movie', title: match[1], imdbId: match[2]});
        lastIndex = match.index + match[0].length;
    }
    if (lastIndex < content.length) {
        segments.push({type: 'text', value: content.slice(lastIndex)});
    }

    return (
        <div className="chat-markdown-content">
            {segments.map((seg, i) => {
                if (seg.type === 'movie') {
                    return (
                        <button
                            key={i}
                            type="button"
                            className="text-primary font-medium underline-offset-2 hover:underline cursor-pointer"
                            onClick={() => onMovieClick(seg.imdbId)}
                        >
                            {seg.title}
                        </button>
                    );
                }
                return (
                    <ReactMarkdown
                        key={i}
                        // IMP-16: no images or outside links from model text.
                        disallowedElements={['img']}
                        components={{
                            a: ({children}) => <span className="text-primary font-medium">{children}</span>,
                            p: ({children}) => <p className="mb-2 last:mb-0 leading-relaxed">{children}</p>,
                            strong: ({children}) => <strong
                                className="font-semibold text-foreground">{children}</strong>,
                            ul: ({children}) => <ul className="space-y-1 my-2">{children}</ul>,
                            ol: ({children}) => <ol className="space-y-1 my-2 list-decimal list-inside">{children}</ol>,
                            li: ({children}) => <li className="flex gap-1.5 items-start"><span
                                className="text-primary mt-0.5">•</span><span className="flex-1">{children}</span></li>,
                            em: ({children}) => <em className="italic text-muted-foreground">{children}</em>,
                        }}
                    >
                        {seg.value}
                    </ReactMarkdown>
                );
            })}
        </div>
    );
}

const CHAT_STORAGE_PREFIX = 'couple_movie_chat_';
const defaultGreeting = {
    role: 'assistant',
    // P5.2: rendered from chat:greeting in the current language, so a saved chat follows a language switch.
    greeting: true,
    content: '',
    cards: [],
    actions: [],
};

function getUserStorageKey(userEmail) {
    return CHAT_STORAGE_PREFIX + (userEmail || 'anonymous');
}

// The server keeps the conversation (chat memory); the session copy only avoids a reload flash.
function loadChat(userEmail) {
    try {
        const saved = JSON.parse(sessionStorage.getItem(getUserStorageKey(userEmail)) || 'null');
        if (saved && Array.isArray(saved.messages) && saved.messages.length > 0) {
            return {conversationId: saved.conversationId || null, messages: saved.messages};
        }
    } catch {
        // Ignore a broken session copy.
    }
    return {conversationId: null, messages: [defaultGreeting]};
}

function saveChat(userEmail, chat) {
    try {
        sessionStorage.setItem(getUserStorageKey(userEmail), JSON.stringify(chat));
    } catch {
        // Storage full or disabled: the server still has the conversation.
    }
}

// R-24: failures a retry cannot fix (plan allowance, daily AI budget, AI switched off, signed out) get no Retry button.
const FINAL_ERRORS = new Set(['LIMIT_EXCEEDED', 'AI_BUDGET_EXCEEDED', 'AI_UNAVAILABLE']);

function failureOf(error) {
    if (error.status === 401) return {text: i18n.t('chat:errors.signIn'), retry: false};
    if (error.code === 'LIMIT_EXCEEDED' || error.status === 503 || error.status === 429) {
        return {text: error.message, retry: !FINAL_ERRORS.has(error.code)};
    }
    return {text: i18n.t('chat:errors.generic'), retry: true};
}

export default function ChatWidget() {
    const {t} = useTranslation('chat');
    const {isAuthenticated, user, noteAdded} = useAuth();
    const userEmail = user?.email || '';

    const [isOpen, setIsOpen] = useState(false);
    const [isMinimized, setIsMinimized] = useState(false);
    const [chat, setChat] = useState(() => loadChat(userEmail));
    const [input, setInput] = useState('');
    const [isLoading, setIsLoading] = useState(false);
    const [isWaiting, setIsWaiting] = useState(false);
    const abortRef = useRef(null);
    const messages = chat.messages;

    useEffect(() => {
        setChat(loadChat(userEmail));
    }, [userEmail]);
    useEffect(() => {
        if (userEmail) saveChat(userEmail, chat);
    }, [chat, userEmail]);
    useEffect(() => () => abortRef.current?.abort(), []);

    const [selectedMovie, setSelectedMovie] = useState(null);
    const [detailsOpen, setDetailsOpen] = useState(false);

    const messagesEndRef = useRef(null);
    const phone = usePhone();
    // R-02: the phone sheet covers the page, so the page behind must not scroll.
    useScrollLock(isAuthenticated && isOpen && phone);
    const viewportBox = useVisualViewportBox(isAuthenticated && isOpen && phone);

    const scrollToBottom = () => {
        messagesEndRef.current?.scrollIntoView?.({behavior: 'smooth'});
    };

    useEffect(() => {
        if (isOpen) scrollToBottom();
    }, [messages, isOpen]);

    const handleToggle = () => {
        setIsOpen(!isOpen);
        setIsMinimized(false);
    };

    const handleMinimize = () => {
        setIsMinimized(true);
        setIsOpen(false);
    };

    const handleNewChat = () => {
        abortRef.current?.abort();
        setIsLoading(false);
        setIsWaiting(false);
        setChat({conversationId: null, messages: [defaultGreeting]});
    };

    const handleMovieClick = useCallback(async (imdbId) => {
        try {
            const movie = await Movie.getDetails(imdbId);
            setSelectedMovie(movie);
            setDetailsOpen(true);
        } catch (err) {
            console.error('Failed to load movie details', err);
        }
    }, []);

    const handleAction = async (action, confirm) => {
        if (!confirm) return aiChatService.declineAction(action.id);
        const result = await aiChatService.confirmAction(action.id);
        noteAdded(action.list, action.imdbId);
        return result;
    };

    // AI chat is open to every signed-in user; the server enforces each plan's message allowance.
    if (!isAuthenticated) return null;

    // Applies a change to the answer that is streaming in (always the last message).
    const updateLast = (change) => setChat(prev => {
        const msgs = [...prev.messages];
        msgs[msgs.length - 1] = change(msgs[msgs.length - 1]);
        return {...prev, messages: msgs};
    });

    // One answer to userMsg. R-24: every way it can end without an answer (error event, server or network failure,
    // a stream that stops without "done") shows a short reason, and a Retry button when trying again can help.
    const runTurn = async (userMsg) => {
        setIsLoading(true);
        setIsWaiting(true);
        const controller = new AbortController();
        abortRef.current = controller;
        let started = false;
        const startAnswer = () => {
            if (started) return;
            started = true;
            setIsWaiting(false);
            setChat(prev => ({...prev, messages: [...prev.messages, {role: 'assistant', content: '', cards: [], actions: []}]}));
        };
        let ended = false;
        const fail = (text, retry) => {
            ended = true;
            startAnswer();
            updateLast(m => ({...m, content: (m.content ? m.content + '\n\n' : '') + text, retry: retry ? userMsg : undefined}));
        };

        try {
            await aiChatService.stream({
                message: userMsg,
                conversationId: chat.conversationId,
                signal: controller.signal,
                onEvent: ({event, data}) => {
                    if (event === 'meta') {
                        setChat(prev => ({...prev, conversationId: data.conversationId}));
                        return;
                    }
                    if (event === 'done') {
                        ended = true;
                        return;
                    }
                    if (event === 'error') {
                        fail(translateProblem(data) || data.message, !FINAL_ERRORS.has(data.code));
                        return;
                    }
                    startAnswer();
                    if (event === 'token') updateLast(m => ({...m, content: m.content + data.text}));
                    else if (event === 'card') updateLast(m => ({...m, cards: [...(m.cards || []), data]}));
                    else if (event === 'action') updateLast(m => ({...m, actions: [...(m.actions || []), data]}));
                },
            });
            if (!ended && !controller.signal.aborted) fail(t('errors.interrupted'), true);
        } catch (error) {
            if (error.name !== 'AbortError') {
                const failure = failureOf(error);
                fail(failure.text, failure.retry);
            }
        } finally {
            setIsLoading(false);
            setIsWaiting(false);
        }
    };

    const sendMessage = async (e) => {
        e.preventDefault();
        if (!input.trim() || isLoading) return;
        const userMsg = input.trim();
        setInput('');
        setChat(prev => ({...prev, messages: [...prev.messages, {role: 'user', content: userMsg}]}));
        await runTurn(userMsg);
    };

    // The failed reply is replaced by a new attempt; the question is not repeated (the server forgot it).
    const retry = (index, userMsg) => {
        if (isLoading) return;
        setChat(prev => ({...prev, messages: prev.messages.filter((_, i) => i !== index)}));
        runTurn(userMsg);
    };

    return (
        <>
            <AnimatePresence>
                {!isOpen && (
                    <motion.div
                        initial={{scale: 0, opacity: 0}}
                        animate={{scale: 1, opacity: 1}}
                        exit={{scale: 0, opacity: 0}}
                        className="fixed bottom-[calc(1rem+var(--tab-bar)+env(safe-area-inset-bottom))] right-4 md:bottom-[calc(1.5rem+env(safe-area-inset-bottom))] sm:right-6 z-50"
                    >
                        <Button
                            onClick={handleToggle}
                            aria-label={t("open")}
                            className="h-14 w-14 shadow-ticket"
                        >
                            <MessageCircle className="!size-6"/>
                        </Button>
                        {isMinimized && (
                            <div className="absolute -top-2 -right-2 w-4 h-4 rounded-full bg-accent ring-2 ring-background animate-pulse"/>
                        )}
                    </motion.div>
                )}
            </AnimatePresence>

            {/* Covers the page behind the sheet while the keyboard moves it. */}
            {isOpen && phone && <div aria-hidden="true" className="fixed inset-x-0 top-0 z-50 h-[150lvh] bg-background"/>}

            <AnimatePresence>
                {isOpen && (
                    <motion.div
                        initial={{opacity: 0, y: 20, scale: 0.95}}
                        animate={{opacity: 1, y: 0, scale: 1}}
                        exit={{opacity: 0, y: 20, scale: 0.95}}
                        transition={{type: 'spring', damping: 25, stiffness: 300}}
                        role="dialog"
                        aria-label={t("title")}
                        style={phone && viewportBox ? {top: viewportBox.top, height: viewportBox.height} : undefined}
                        className="fixed z-50 flex flex-col overflow-hidden shadow-2xl border-border bg-popover
              inset-x-0 top-0 h-[100dvh] w-full rounded-none border-0
              sm:inset-x-auto sm:top-auto sm:border sm:bottom-4 sm:right-4 sm:w-[24rem] sm:h-[36rem] sm:rounded-2xl
              md:w-[28rem] md:h-[40rem]
              lg:w-[32rem] lg:h-[44rem]"
                    >
                        <div
                            className="bg-primary shadow-ticket p-4 border-night border-t-[length:env(safe-area-inset-top)] sm:border-t-0 text-primary-foreground shadow-sm z-10 shrink-0">
                            <div className="flex items-center justify-between">
                                <div className="flex items-center gap-3">
                                    <div className="w-9 h-9 rounded-md bg-primary-foreground/15 flex items-center justify-center">
                                        <Sparkles className="w-5 h-5"/>
                                    </div>
                                    <div>
                                        <h3 className="font-semibold text-sm">{t("title")}</h3>
                                        <p className="text-xs opacity-80">{t("subtitle")}</p>
                                    </div>
                                </div>
                                <div className="flex gap-1">
                                    <Button variant="ghost" size="icon" onClick={handleNewChat} aria-label={t("newChat")}
                                            title={t("newChat")} className="h-10 w-10 sm:h-8 sm:w-8 text-primary-foreground hover:bg-primary-foreground/15 hover:text-primary-foreground">
                                        <Plus className="h-4 w-4"/>
                                    </Button>
                                    <Button variant="ghost" size="icon" onClick={handleMinimize} aria-label={t("minimise")}
                                            className="h-10 w-10 sm:h-8 sm:w-8 text-primary-foreground hover:bg-primary-foreground/15 hover:text-primary-foreground">
                                        <Minimize2 className="h-4 w-4"/>
                                    </Button>
                                    <Button variant="ghost" size="icon" onClick={() => setIsOpen(false)} aria-label={t("close")}
                                            className="h-10 w-10 sm:h-8 sm:w-8 text-primary-foreground hover:bg-primary-foreground/15 hover:text-primary-foreground">
                                        <X className="h-4 w-4"/>
                                    </Button>
                                </div>
                            </div>
                        </div>
                        <div className="flex-1 overflow-y-auto overscroll-contain p-4 space-y-4 bg-background">
                            {messages.map((msg, idx) => (
                                <motion.div
                                    key={idx}
                                    initial={{opacity: 0, y: 8}}
                                    animate={{opacity: 1, y: 0}}
                                    transition={{duration: 0.2}}
                                    className={`flex ${msg.role === 'user' ? 'justify-end' : 'justify-start'}`}
                                >
                                    <div className={`max-w-[90%] rounded-2xl px-4 py-3 text-sm ${
                                        msg.role === 'user'
                                            ? 'bg-primary text-primary-foreground rounded-tr-sm'
                                            : 'bg-secondary text-secondary-foreground rounded-tl-sm border border-border'
                                    }`}>
                                        {msg.role === 'assistant' ? (
                                            <>
                                                <ChatMarkdown content={msg.greeting ? t('greeting') : msg.content} onMovieClick={handleMovieClick}/>
                                                {(msg.cards || []).map(film => (
                                                    <ChatMovieCard key={film.imdbId} film={film} onClick={handleMovieClick}/>
                                                ))}
                                                {(msg.actions || []).map(action => (
                                                    <ActionPrompt key={action.id} action={action} onAnswer={handleAction}/>
                                                ))}
                                                {msg.retry && idx === messages.length - 1 && !isLoading && (
                                                    <Button size="sm" variant="outline" onClick={() => retry(idx, msg.retry)}
                                                            className="mt-2 h-7 px-3 text-xs cursor-pointer">
                                                        <RotateCcw className="w-3 h-3 mr-1.5" aria-hidden="true"/>
                                                        {t('retry')}
                                                    </Button>
                                                )}
                                            </>
                                        ) : (
                                            msg.content
                                        )}
                                    </div>
                                </motion.div>
                            ))}
                            {isWaiting && (
                                <div className="flex justify-start">
                                    <div
                                        className="bg-secondary rounded-2xl rounded-tl-sm px-4 py-3 flex items-center gap-2 border border-border">
                                        <Loader2 className="w-4 h-4 text-primary animate-spin"/>
                                        <span className="text-xs text-muted-foreground">{t("thinking")}</span>
                                    </div>
                                </div>
                            )}
                            <div ref={messagesEndRef}/>
                        </div>
                        <div className="p-3 pb-[calc(0.75rem+env(safe-area-inset-bottom))] sm:pb-3 bg-popover border-t border-border shrink-0">
                            <form onSubmit={sendMessage} className="flex items-center gap-2">
                                <input
                                    type="text"
                                    value={input}
                                    onChange={(e) => setInput(e.target.value)}
                                    aria-label={t("inputLabel")}
                                    placeholder={t("placeholder")}
                                    className="flex-1 min-w-0 h-11 sm:h-10 px-4 py-2 rounded-md border border-input bg-background text-base sm:text-sm focus:outline-none focus:ring-2 focus:ring-primary/50 transition-shadow"
                                    disabled={isLoading}
                                />
                                <Button type="submit" size="icon" disabled={!input.trim() || isLoading} aria-label={t("send")}
                                        className="h-11 w-11 shrink-0 sm:h-10 sm:w-10">
                                    {isLoading ? <Loader2 className="h-4 w-4 animate-spin"/> :
                                        <Send className="h-4 w-4"/>}
                                </Button>
                            </form>
                        </div>
                    </motion.div>
                )}
            </AnimatePresence>

            <MovieDetails
                movie={selectedMovie}
                isOpen={detailsOpen}
                onClose={() => {
                    setDetailsOpen(false);
                    setSelectedMovie(null);
                }}
                onNext={null}
                onPrevious={null}
            />
        </>
    );
}