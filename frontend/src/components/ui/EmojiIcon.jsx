import React from 'react';
import {
    Brain, Clapperboard, Coffee, Droplet, Flame, Heart, Mail, Moon, Popcorn,
    Rocket, Smile, Sparkles, Star, Sun, Target, Zap,
} from 'lucide-react';

// Bundled icons instead of a third-party emoji CDN, so mood chips never break when
// that host is down or blocked, and no visitor data goes to it (IMP-07, T-16).
export const EMOJI_ICONS = {
    '💕': {Icon: Heart, color: 'text-pink-400'},
    '⚡': {Icon: Zap, color: 'text-yellow-400'},
    '😊': {Icon: Smile, color: 'text-amber-400'},
    '☕': {Icon: Coffee, color: 'text-orange-300'},
    '🎯': {Icon: Target, color: 'text-red-400'},
    '☀️': {Icon: Sun, color: 'text-yellow-300'},
    '🧠': {Icon: Brain, color: 'text-pink-300'},
    '🌙': {Icon: Moon, color: 'text-indigo-300'},
    '🚀': {Icon: Rocket, color: 'text-sky-400'},
    '💧': {Icon: Droplet, color: 'text-blue-400'},
    '🔥': {Icon: Flame, color: 'text-orange-500'},
    '⭐': {Icon: Star, color: 'text-yellow-400'},
    '🌟': {Icon: Star, color: 'text-yellow-300'},
    '✨': {Icon: Sparkles, color: 'text-yellow-300'},
    '✉️': {Icon: Mail, color: 'text-sky-300'},
    '🎬': {Icon: Clapperboard, color: 'text-slate-300'},
    '🍿': {Icon: Popcorn, color: 'text-red-400'},
};

export default function EmojiIcon({emoji, className = ""}) {
    const entry = EMOJI_ICONS[emoji];
    if (!entry) {
        // Unknown emoji: fall back to the system font, still no network request.
        return <span aria-hidden="true" className={`inline-block align-middle ${className}`}>{emoji}</span>;
    }
    const {Icon, color} = entry;
    return (
        <Icon
            aria-hidden="true"
            data-emoji={emoji}
            className={`inline-block h-[1.2em] w-[1.2em] align-middle -mt-1 ${color} ${className}`}
        />
    );
}
