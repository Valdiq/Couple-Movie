/** @type {import('tailwindcss').Config} */
const token = (name) => `hsl(var(--${name}) / <alpha-value>)`;
const pair = (name) => ({DEFAULT: token(name), foreground: token(`${name}-foreground`)});

module.exports = {
    darkMode: ["class"],
    // R-04: `hover:` styles only on devices that really hover. On touch screens a hover style that reveals content
    // makes iOS treat the first tap as a hover, so a film needed two taps to open.
    future: {hoverOnlyWhenSupported: true},
    content: ["./index.html", "./src/**/*.{ts,tsx,js,jsx}"],
    theme: {
        extend: {
            // "Tickets on the roof": Podkova for titles, Nunito for text, both self-hosted; emoji fonts keep the mood
            // emojis in colour.
            fontFamily: {
                sans: ['"Nunito Variable"', 'Nunito', 'system-ui', '-apple-system', 'Segoe UI',
                    'sans-serif', '"Apple Color Emoji"', '"Segoe UI Emoji"', '"Noto Color Emoji"'],
                display: ['"Podkova Variable"', 'Podkova', 'Rockwell', 'Georgia', 'serif', '"Apple Color Emoji"',
                    '"Segoe UI Emoji"', '"Noto Color Emoji"'],
            },
            boxShadow: {
                ticket: '0 8px 20px -10px rgb(4 7 24 / 0.75)',
            },
            // Paper has tight corners: controls 4px, fields 6px, panels 12px. Pills are for tags only.
            borderRadius: {
                sm: '3px',
                md: '4px',
                lg: '4px',
                xl: '6px',
                '2xl': '12px',
                '3xl': '14px',
            },
            // UX-02: text-primary / text-accent / text-destructive use the shades that pass WCAG AA on dark surfaces.
            textColor: {
                primary: {DEFAULT: token('primary-text'), foreground: token('primary-foreground')},
                accent: {DEFAULT: token('accent-text'), foreground: token('accent-foreground')},
                destructive: {DEFAULT: token('destructive-text'), foreground: token('destructive-foreground')},
            },
            colors: {
                background: token('background'),
                foreground: token('foreground'),
                night: token('night'),
                panel: token('panel'),
                lamp: token('lamp'),
                card: pair('card'),
                popover: pair('popover'),
                primary: pair('primary'),
                secondary: pair('secondary'),
                muted: pair('muted'),
                accent: pair('accent'),
                destructive: pair('destructive'),
                border: token('border'),
                input: token('input'),
                ring: token('ring'),
                // Good and bad news in the warm tones of the design (text shades are AA on panels and tickets).
                green: {300: '#b5f0d0', 400: '#9be8c0', 500: '#5fcf9a', 600: '#2f9a6c', 700: '#1f7a54', 900: '#14503c'},
                red: {200: '#ffd3cd', 300: '#ffb9b1', 400: '#ff9d94', 500: '#f2606b', 600: '#c92a44', 700: '#b3203a', 800: '#961730', 900: '#6b0f22'},
            },
        }
    },
    plugins: [require("tailwindcss-animate")],
}
