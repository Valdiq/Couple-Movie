import React from 'react';
import {
    Brain, Clapperboard, Coffee, Droplet, Flame, Heart, Mail, Moon, Popcorn,
    Rocket, Smile, Sparkles, Star, Sun, Target, Zap,
} from 'lucide-react';

// Bundled icons instead of a third-party emoji CDN, so mood chips never break when
// that host is down or blocked, and no visitor data goes to it (IMP-07, T-16).
export const EMOJI_ICONS = {
    '💕': {Icon: Heart, color: 'text-accent'},
    '⚡': {Icon: Zap, color: 'text-lamp'},
    '😊': {Icon: Smile, color: 'text-lamp'},
    '☕': {Icon: Coffee, color: 'text-orange-300'},
    '🎯': {Icon: Target, color: 'text-red-400'},
    '☀️': {Icon: Sun, color: 'text-lamp'},
    '🧠': {Icon: Brain, color: 'text-accent'},
    '🌙': {Icon: Moon, color: 'text-primary'},
    '🚀': {Icon: Rocket, color: 'text-primary'},
    '💧': {Icon: Droplet, color: 'text-primary'},
    '🔥': {Icon: Flame, color: 'text-orange-400'},
    '⭐': {Icon: Star, color: 'text-lamp'},
    '🌟': {Icon: Star, color: 'text-lamp'},
    '✨': {Icon: Sparkles, color: 'text-lamp'},
    '✉️': {Icon: Mail, color: 'text-primary'},
    '🎬': {Icon: Clapperboard, color: 'text-muted-foreground'},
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
