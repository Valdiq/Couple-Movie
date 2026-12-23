// P4.4: plan prices in USD (owner decision, final plan Phase 4). Limits come from GET /api/v1/plans.
// shortcut: prices live in the frontend while Stripe is mocked; IMP-18 moves them next to the Stripe price IDs.
export const PRICES = {
    solo: {month: 5.99, year: 54},
    duo: {month: 9.99, year: 89},
    // Group is billed monthly only: no yearly Group price has been decided yet.
    group: {month: 19.99, extraSlot: 4.99, includedSlots: 6},
};

const cents = (amount) => Math.round(amount * 100) / 100;

/** Monthly Group price for a number of slots (the host counts as one). */
export const groupMonthlyPrice = (slots) =>
    cents(PRICES.group.month + Math.max(0, slots - PRICES.group.includedSlots) * PRICES.group.extraSlot);

export const formatPrice = (amount, language) =>
    new Intl.NumberFormat(language, {style: 'currency', currency: 'USD'}).format(amount);

/**
 * What the signed-in user has, for the profile: own Solo or Duo, a running Duo trial or free unlock, Duo covered by the partner,
 * and a Group plan they host. Each entry has a `plan` key and a monthly `amount` when the user pays for it.
 * shortcut: the billing interval is not stored while Stripe is mocked, so prices show as monthly until IMP-18.
 */
export function ownedPlans(user) {
    const e = user?.entitlements;
    const own = user?.subscriptionPlan;
    const plans = [];
    if (own === 'SOLO') plans.push({plan: 'solo', amount: PRICES.solo.month});
    if (own === 'DUO') plans.push({plan: 'duo', amount: PRICES.duo.month});
    if (e?.trialActive && own !== 'DUO') plans.push({plan: 'duoTrial', endsAt: e.trialEndsAt});
    if (e?.unlockPlan) plans.push({plan: 'unlock', name: e.unlockPlan.toLowerCase(), endsAt: e.unlockEndsAt});
    if (e?.coveredByPartnerDuo && own !== 'DUO' && !e?.trialActive) plans.push({plan: 'partnerDuo'});
    if (e?.groupPlanSlots && e.unlockPlan !== 'GROUP') {
        const slots = Math.max(PRICES.group.includedSlots, e.groupPlanSlots);
        plans.push({plan: 'group', slots, amount: groupMonthlyPrice(slots)});
    }
    return plans;
}
