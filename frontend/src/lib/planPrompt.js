// The offer shown when a free limit is reached, and the thank-you after someone asks for a plan (PlanPrompt.jsx).
// Any code can open it, also outside React (the axios interceptor, the chat stream).

const EVENT = 'plan-prompt';

/** What can lead someone to the prices (InterestSource on the server). */
export const SOURCES = ['FAVORITES', 'SHARED_LIST', 'AI_SEARCH', 'SURPRISE', 'AI_CHAT', 'LIVE_SWIPE', 'CREATE_GROUP',
    'SWIPE_FILTERS', 'SEALED', 'VOTING', 'NIGHTS', 'TASTE', 'WRAPPED'];

/** The pricing page, remembering what the person wanted when they went there. */
export const pricingUrl = (source) => `/Pricing?from=${source}`;

/** A problem that says a free limit was reached and which plans lift it. */
export const isPlanLimit = (problem) =>
    problem?.code === 'LIMIT_EXCEEDED' && Boolean(problem.limit) && Boolean(problem.plans?.length);

/**
 * `{limit, plans}` shows the offer for a reached limit; `{plan, period, source}` counts the wish for that plan and
 * thanks for it. Payments are not open, so nothing is charged either way.
 */
export const openPlanPrompt = (detail) => window.dispatchEvent(new CustomEvent(EVENT, {detail}));

export const onPlanPrompt = (listener) => {
    const handle = (e) => listener(e.detail);
    window.addEventListener(EVENT, handle);
    return () => window.removeEventListener(EVENT, handle);
};
