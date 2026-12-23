// Legal texts in English, the source for the other languages. Values in `v` come from documents.js.
export default {
    privacy: (v) => `
## Who we are

CoupleMovie ("we", "us") is a web app that helps couples and small groups choose films and series together.
It is run by a private person, not by a company, who decides how your data is used (the "controller" in the GDPR). For
anything about your data, write to ${v.contact}.

## What we collect and why

**Your account.** Email address, username, first and last name, password (stored only as a one-way hash), profile
picture, language, plan and trial dates, usage counters for plan limits. If you sign in with Google: your Google
account id, name, email and picture URL. *Why:* to run your account (contract, GDPR Art. 6(1)(b)).

**What you do in the app.** Favourites, ratings and watch status, your partner link and shared list, groups, group
lists and invitations, sealed ratings and their short notes, group votes, movie nights with time zone and answers,
live swipe sessions and swipes, films you skipped, imported Letterboxd or IMDb history, your streaming country and
services, taste scores, and AI chat conversations. *Why:* these are the features you use (contract).

**Your partner's and group's view.** People you link with see what the feature shows them: shared lists, ratings
once revealed, votes, nights and taste scores. They never see your password, email or private AI chats.

**Guest invites.** A guest who joins a live swipe from your link gives only a display name. Their swipes belong to
that session and expire with it.

**Push notifications.** Only if you allow them in your browser. We store the browser's push address and keys,
your language and your notification settings (consent, Art. 6(1)(a); switch off at any time on the Profile page).

**Security and abuse prevention.** Your IP address is used in memory to limit request rates, and our servers keep
technical logs (time, path, status, errors). *Why:* to keep the service safe (legitimate interests, Art. 6(1)(f)).

**How the app is used.** For signed-in people we count, in our own database, the days you open the app (and whether you are
linked with a partner that day), which free limits you reach, whether you look at the prices and which paid plan you ask
for. We don't look at your chats, lists or ratings for this. *Why:* to see whether the app is useful and which paid plans to
offer (legitimate interests, Art. 6(1)(f)). You can object at any time: write to us.

**Interest in paid plans.** If you ask us to, we email you when paid plans open and use your address for nothing else in
this context (consent, Art. 6(1)(a); take it back in the same window or by writing to us). If you tell us what you would
like to see in a plan, we read your answer to improve it (legitimate interests).

**Payments (not live yet).** When paid plans open, Stripe processes your payment details; we keep only Stripe's
customer and subscription ids and your plan. We never see your card number.

We do not sell your data, show ads or use outside analytics or tracking tools.

## AI features and where they run

The AI chat and AI search send your message, and the context needed to answer it (for example your lists, ratings
and your partner's or group's shared tastes), to Google Vertex AI (Gemini) in the **EU multi-region**. AI search
also turns your query into a vector on our own server. Prompts are processed for the answer and not used by us for
anything else. Under Google Cloud's terms, Google does not use them to train its AI models
([Vertex AI data governance](https://cloud.google.com/vertex-ai/generative-ai/docs/data-governance)). AI answers can be wrong: see the Terms of service.

## Where your data is stored

- Our server: Google Cloud Run in **europe-central2 (Warsaw, Poland)**.
- Our database: **Neon** Postgres hosted in the **European Union**.
- AI: **Google Vertex AI**, EU multi-region.
- The website itself: **Cloudflare Pages**, a worldwide network; it sees your IP address and browser details when it
  serves the page.

## Who processes data for us

- **Google Cloud** (Google Ireland / Google LLC): hosting, logs, AI (Vertex AI), and Google Sign-In if you use it.
- **Neon, Inc.**: database hosting.
- **Cloudflare, Inc.**: website hosting and delivery.
- **Email delivery**: **Google** (Gmail SMTP) sends sign-up, password reset and invitation emails.
- **Browser push services** (Google, Mozilla, Apple or Microsoft, depending on your browser) deliver encrypted
  notifications.
- **Stripe** (later, once payments open): payments and invoices.

Film data comes from **TMDB** (with streaming data by **JustWatch**, through TMDB) and **OMDb**. We send them film
ids and, for some searches, the search text, but never your account details.

These companies handle your data under their data processing terms. Some of them are based in the US. Where data leaves
the EU, the transfer relies on the EU-US Data Privacy Framework or the EU Standard Contractual Clauses.

## How long we keep it

- Your account and app data: until you delete your account. Deletion is immediate.
- Imported history previews: 24 hours. Skipped films: 180 days.
- Usage counts: 180 days. The plans you asked for and your answers: until you delete your account.
- Live swipe sessions: 30 days after they end. Guest passes: 24 hours. Invite links: 7 days.
- Sign-in and password reset links: until they expire.
- Server logs: 30 days (Google Cloud Logging default retention).
- Database backups: deleted data can stay in backups for up to 30 days before it is gone for good.
- Payment records (later): as long as tax law requires.

## Your rights

Under the GDPR you can access, correct, export and delete your data, restrict or object to its use, and withdraw
consent at any time. Two of these are self-serve on the **Profile** page, under **Your data**:

- **Download my data**: a JSON file with everything stored about your account.
- **Delete my account**: removes your account and its data at once. A group you host is closed; your partner is
  unlinked and your shared list, nights and sealed ratings go with the couple.

For anything else, write to ${v.contact}. We answer within one month. You can also complain to the data protection authority
of the EU country where you live, work or where you think the problem happened
([list of authorities](https://www.edpb.europa.eu/about-edpb/about-edpb/members_en)).

## Children

CoupleMovie is not meant for anyone under 16, in any country. If you think a child has an account, write to us and we
will delete it.

## Changes

We will update this page when our data use changes and tell you in the app about important changes.
`,
    terms: (v) => `
## The service

CoupleMovie helps couples and groups choose films and series together. It is run by a private person, not by a company. By creating an account you
agree to these terms and to the Privacy policy.

## Your account

You must be at least 16. Keep your password safe; you are responsible for what happens in your account. One person
per account. You can delete your account at any time on the Profile page.

## Plans and prices

Prices are in US dollars. Before you pay, checkout shows the full price, including any tax or VAT that applies to you.

- **Free**: no charge, with daily and weekly limits shown on the Pricing page.
- **Solo**: ${v.price.soloMonth} a month or ${v.price.soloYear} a year.
- **Duo**: ${v.price.duoMonth} a month or ${v.price.duoYear} a year. One partner, the host, pays; both
  linked partners and the shared space get Duo while they stay linked.
- **Group**: ${v.price.group} a month for up to ${v.includedSlots} people (the host counts as one), plus
  ${v.price.extraSlot} a month for each extra person, up to ${v.maxSlots}. The host pays; every member gets the
  group's features while they are in the group.

The limits of each plan are on the Pricing page and can change; we will tell you before a change that reduces a
paid plan.

**Payments are not open yet.** Until they are, only the free plan, the Duo trial and the free unlock below are
available. Pressing a plan on the Pricing page only tells us that you would like it: it is not an order.

## Free trial

Duo is free for ${v.trialDays} days, with no card needed. Each account can start the trial **once**. When it ends,
you go back to your previous plan automatically; nothing is charged.

While payments are closed, you can also switch on **one** paid plan of your choice for free for ${v.unlockDays} days, once per
account and with no card. It switches off by itself and nothing is charged.

## Renewal and cancellation

Paid plans renew automatically each month or year until you cancel. You can cancel at any time from the Profile
page; the plan stays active until the end of the period you paid for, and there are no refunds for partial periods
unless the law requires them. Deleting your account cancels any subscription at once.

If you live in the EU, you can withdraw from a purchase within 14 days without giving a reason: write to
${v.contact}. At checkout we ask whether the plan should start at once. If you say yes and then withdraw within the 14
days, we refund the price minus the part for the days you already had the plan.

## AI features

The AI chat, AI search, Surprise Me suggestions and some translations are made by AI. They can be wrong, outdated
or not to your taste, and they are not professional advice. Check important details (such as age ratings or
where a film streams) yourself. Do not put sensitive personal information into the chat.

## Acceptable use

Do not: break the law; harass or impersonate anyone; post hateful, sexual or violent content in names, notes or
chats; try to get around plan limits, rate limits or security; scrape the app or its film data; overload the
service; or use the AI to make content for other purposes. We may suspend or close accounts that do.

## Partners, groups and guest invites

You decide whom you link with or invite. Things you share in a couple or a group (lists, ratings once revealed,
votes, nights) are visible to its members. An invite link lets anyone who has it join that live swipe as a guest
with a display name until the link expires or you revoke it, so share it only with people you trust.

## Film data

Film information, posters, translations and streaming availability come from TMDB, JustWatch (through TMDB) and
OMDb. We do not guarantee that it is complete or correct, or that a film is available where shown. See Credits
below.

## Our responsibility

We work to keep CoupleMovie available and your data safe, but the service is provided as it is, without a
guarantee that it is always available or error-free. As far as the law allows, we are not liable for indirect losses, and
our total liability to you is limited to what you paid us in the last 12 months. These limits do not apply to harm caused on
purpose or by gross negligence, to injury or death, or wherever the law does not allow them. Nothing here limits your
rights as a consumer.

## Changes and ending

We may change these terms; we will tell you in the app before important changes take effect. You can stop using
CoupleMovie and delete your account at any time.

## Law and contact

The law of the country where you live applies to these terms, and you can bring a dispute to the courts there. Please
write to us first, so we can try to solve it together: ${v.contact}.

These terms and the Privacy policy are available in English, Polish, Ukrainian, Spanish and French. If the versions
differ, the English one applies, unless the law where you live says otherwise.

## Credits

**This product uses the TMDB API but is not endorsed or certified by TMDB.** Trending lists, translated titles and
plots, series details and streaming providers come from [The Movie Database (TMDB)](https://www.themoviedb.org/).

**Streaming data provided by [JustWatch](https://www.justwatch.com/)**, through TMDB.

Film details (plot, cast, runtime, posters, IMDb rating) come from the [OMDb API](https://www.omdbapi.com/), licensed
under [CC BY-NC 4.0](https://creativecommons.org/licenses/by-nc/4.0/). IMDb is a trademark of IMDb.com, Inc.;
CoupleMovie is not affiliated with IMDb.
`,
    storage: () => `
## No tracking cookies

CoupleMovie itself sets **no cookies** and uses no outside analytics, advertising or tracking tools. So there is no cookie banner:
everything below is strictly necessary for features you use.

Cloudflare, which delivers the website, may set a short security cookie (such as \`__cf_bm\`, up to 30 minutes) to tell
people from bots. It is not used to track you
([Cloudflare cookies](https://developers.cloudflare.com/fundamentals/reference/policies-compliances/cloudflare-cookies/)).

## What your browser stores

**Local storage** (stays until you sign out or clear it):

- \`jwt\`: keeps you signed in. Removed when you sign out.
- \`lang\`: the language you chose.
- \`cm_guest_invite\`: a pending guest pass while you join a live swipe from an invite link.
- \`cm_install_dismissed\`: that you closed the "install the app" card.

**Session storage** (gone when you close the tab): \`couple_movie_chat_*\`, the AI chat on screen.

**Service worker cache**: the app's own files, so it opens offline. No personal data.

**Push subscription**: only if you allow notifications; managed by your browser and the Profile page.

You can clear all of this in your browser settings at any time; you will then be signed out.
`,
};
