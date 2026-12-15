// IMP-14: plan checks for the UI. The backend enforces every limit; these only decide what to show.
// `user.entitlements` comes from GET /api/v1/me/entitlements (loaded in AuthContext).

/** Solo, Duo (own, trial or a partner's) lifts the Me limits: favourites, AI search, Surprise Me. */
export const meUpgraded = (user) => Boolean(user?.entitlements?.me?.upgraded);

/** The user pays for Solo or Duo themselves (billing is theirs to manage). */
export const hasOwnPaidPlan = (user) => user?.subscriptionPlan === 'SOLO' || user?.subscriptionPlan === 'DUO';

/** Short label for the header badge. */
export const planLabel = (user) => {
    const plan = user?.entitlements?.plan || user?.subscriptionPlan;
    if (plan === 'DUO' || user?.entitlements?.coveredByPartnerDuo) return 'Duo';
    if (plan === 'SOLO') return 'Solo';
    return 'Free';
};
