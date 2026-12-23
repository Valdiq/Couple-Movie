// Textes juridiques en français. The English source is en.js; wording rules are in locales/README.md.
export default {
    privacy: (v) => `
## Qui sommes-nous ?

CoupleMovie (« nous ») est une application web qui aide les couples et les petits groupes à choisir ensemble des films et
des séries. Elle est gérée par un particulier, et non par une société, qui décide de l'usage de vos données (le
« responsable du traitement » au sens du RGPD). Pour toute question sur vos données, écrivez à ${v.contact}.

## Quelles données, et pourquoi ?

**Votre compte.** Adresse e-mail, nom d'utilisateur, prénom et nom, mot de passe (seule une empreinte irréversible est
conservée), photo de profil, langue, formule et dates d'essai, compteurs pour les limites de la formule. Si vous vous
connectez avec Google : l'identifiant de votre compte Google, votre nom, votre e-mail et l'adresse de votre photo.
*Pourquoi :* pour faire fonctionner votre compte (contrat, art. 6, § 1, b du RGPD).

**Ce que vous faites dans l'application.** Favoris, notes et films vus, lien avec votre partenaire et liste commune,
groupes, listes et invitations, notes secrètes et leurs commentaires, votes du groupe, soirées ciné avec fuseau horaire et
réponses, sessions de swipe en direct et vos choix, films passés, historique importé de Letterboxd ou d'IMDb, votre pays et
vos plateformes, affinité de goûts et conversations avec le chat IA. *Pourquoi :* ce sont les fonctions que vous utilisez
(contrat).

**Ce que voient votre partenaire et votre groupe.** Les personnes liées à vous voient ce que montre chaque fonction : listes
communes, notes révélées, votes, soirées et affinité de goûts. Elles ne voient jamais votre mot de passe, votre e-mail ni
vos conversations privées avec l'IA.

**Personnes invitées.** Une personne qui rejoint un swipe en direct avec votre lien donne seulement un nom à afficher. Ses
choix appartiennent à cette session et disparaissent avec elle.

**Notifications push.** Uniquement si vous les autorisez dans votre navigateur. Nous conservons l'adresse push et les clés du
navigateur, votre langue et vos réglages de notification (consentement, art. 6, § 1, a ; à désactiver à tout moment sur la
page Profil).

**Sécurité et prévention des abus.** Votre adresse IP est utilisée uniquement en mémoire pour limiter le nombre de requêtes,
et nos serveurs tiennent des journaux techniques (heure, chemin, statut, erreurs). *Pourquoi :* pour la sécurité du service
(intérêt légitime, art. 6, § 1, f).

**L'utilisation de l'application.** Quand vous utilisez l'application avec votre compte, nous notons dans notre propre base de
données les jours où vous l'ouvrez (et si vous êtes alors en couple dans l'application), les limites gratuites atteintes, si
vous regardez les prix et quelle formule payante vous demandez. Nous ne consultons pas pour cela vos conversations, vos listes
ni vos notes. *Pourquoi :* pour savoir si l'application est utile et quelles formules payantes proposer (intérêt légitime,
art. 6, § 1, f). Vous pouvez vous y opposer à tout moment : écrivez-nous.

**L'intérêt pour les formules payantes.** Si vous le demandez, nous vous écrirons à l'ouverture des formules payantes, et votre
adresse ne servira à rien d'autre dans ce cadre (consentement, art. 6, § 1, a ; à retirer dans la même fenêtre ou en nous
écrivant). Si vous nous dites ce que vous aimeriez trouver dans une formule, nous lisons votre réponse pour l'améliorer
(intérêt légitime).

**Paiements (pas encore ouverts).** Quand les formules payantes ouvriront, Stripe traitera vos données de paiement. Nous ne
garderons que les identifiants de client et d'abonnement Stripe et votre formule. Nous ne voyons jamais votre numéro de carte.

Nous ne vendons pas vos données, n'affichons pas de publicité et n'utilisons aucun outil externe d'analyse ou de
suivi.

## Les fonctions IA et où elles tournent

Le chat IA et la recherche IA envoient votre message et le contexte utile à la réponse (par exemple vos listes, vos notes et
les goûts communs de votre couple ou groupe) à Google Vertex AI (Gemini), dans la **multirégion de l'UE**. La recherche IA
transforme aussi votre demande en vecteur sur notre propre serveur. Ces données servent à vous répondre, et nous n'en faisons
rien d'autre. Selon les conditions de Google Cloud, Google ne les utilise pas pour entraîner ses modèles d'IA
([gouvernance des données de Vertex AI](https://cloud.google.com/vertex-ai/generative-ai/docs/data-governance)). L'IA peut se
tromper : voir les Conditions d'utilisation.

## Où sont conservées vos données ?

- Notre serveur : Google Cloud Run à **europe-central2 (Varsovie, Pologne)**.
- Notre base de données : **Neon** Postgres, hébergée dans l'**Union européenne**.
- IA : **Google Vertex AI**, multirégion de l'UE.
- Le site lui-même : **Cloudflare Pages**, un réseau mondial qui voit votre adresse IP et les informations de votre navigateur quand il affiche la page.

## Qui traite des données pour nous ?

- **Google Cloud** (Google Ireland / Google LLC) : hébergement, journaux, IA (Vertex AI) et connexion avec Google si vous l'utilisez.
- **Neon, Inc.** : hébergement de la base de données.
- **Cloudflare, Inc.** : hébergement et diffusion du site.
- **Envoi des e-mails** : **Google** (Gmail SMTP) envoie les e-mails d'inscription, de mot de passe et d'invitation.
- **Services push des navigateurs** (Google, Mozilla, Apple ou Microsoft, selon votre navigateur) : ils transmettent des notifications chiffrées.
- **Stripe** (plus tard, à l'ouverture des paiements) : paiements et factures.

Les données sur les films viennent de **TMDB** (celles du streaming sont fournies par **JustWatch**, via TMDB) et d'**OMDb**.
Nous leur envoyons des identifiants de films et, pour certaines recherches, le texte cherché, mais jamais les données de
votre compte.

Ces entreprises traitent vos données selon leurs conditions de traitement des données. Certaines sont établies aux
États-Unis. Quand des données quittent l'UE, le transfert repose sur le cadre de protection des données UE-États-Unis (Data
Privacy Framework) ou sur les clauses contractuelles types de l'UE.

## Combien de temps les gardons-nous ?

- Votre compte et les données de l'application : jusqu'à la suppression du compte, qui est immédiate.
- Aperçu de l'historique importé : 24 heures. Films passés : 180 jours.
- Données d'utilisation : 180 jours. Les formules demandées et vos réponses : jusqu'à la suppression du compte.
- Sessions de swipe en direct : 30 jours après leur fin. Accès invité : 24 heures. Liens d'invitation : 7 jours.
- Liens de connexion et de changement de mot de passe : jusqu'à leur expiration.
- Journaux du serveur : 30 jours (durée par défaut de Google Cloud Logging).
- Sauvegardes : les données supprimées peuvent y rester jusqu'à 30 jours, puis disparaissent définitivement.
- Données de paiement (plus tard) : aussi longtemps que la loi fiscale l'exige.

## Vos droits

Le RGPD vous permet de consulter, corriger, exporter et supprimer vos données, d'en limiter l'usage ou de vous y opposer, et
de retirer votre consentement à tout moment. Vous pouvez faire deux choses directement sur la page **Profil**, dans
**Vos données** :

- **Télécharger mes données** : un fichier JSON avec tout ce qui est conservé sur votre compte.
- **Supprimer mon compte** : supprime aussitôt votre compte et ses données. Le groupe que vous organisez est fermé, le lien
  avec votre partenaire est rompu, et la liste commune, les soirées et les notes secrètes du couple disparaissent.

Pour le reste, écrivez à ${v.contact}. Nous répondons sous un mois. Vous pouvez aussi saisir l'autorité de protection des
données du pays de l'UE où vous vivez, où vous travaillez ou dans lequel le problème a eu lieu selon vous
([liste des autorités](https://www.edpb.europa.eu/about-edpb/about-edpb/members_en)).

## Enfants

CoupleMovie ne s'adresse pas aux moins de 16 ans, quel que soit le pays. Si vous pensez qu'un enfant a un compte,
écrivez-nous et nous le supprimerons.

## Modifications

Si notre usage des données change, nous mettrons cette page à jour et vous préviendrons dans l'application des changements
importants.
`,
    terms: (v) => `
## Le service

CoupleMovie aide les couples et les groupes à choisir ensemble des films et des séries. Il est géré par un particulier, et
non par une société. En créant un compte, vous acceptez ces conditions et la Politique de confidentialité.

## Votre compte

Vous devez avoir au moins 16 ans. Protégez votre mot de passe : vous êtes responsable de ce qui se passe sur votre compte. Un
compte par personne. Vous pouvez le supprimer à tout moment sur la page Profil.

## Formules et prix

Les prix sont en dollars américains. Avant de payer, vous voyez le prix complet, avec les taxes ou la TVA qui s'appliquent à vous.

- **Gratuit** : sans frais, avec les limites par jour et par semaine indiquées sur la page Formules.
- **Solo** : ${v.price.soloMonth} par mois ou ${v.price.soloYear} par an.
- **Duo** : ${v.price.duoMonth} par mois ou ${v.price.duoYear} par an. Une seule personne paie, et vous profitez de Duo tous
  les deux, y compris dans votre espace commun, tant que vos comptes sont liés.
- **Groupe** : ${v.price.group} par mois pour ${v.includedSlots} personnes au plus (organisateur compris), plus
  ${v.price.extraSlot} par mois pour chaque personne supplémentaire, jusqu'à ${v.maxSlots}. La personne qui organise paie, et
  tous les membres ont les fonctions du groupe tant qu'ils en font partie.

Les limites de chaque formule figurent sur la page Formules et peuvent changer. Si un changement réduit une formule payante,
nous vous préviendrons avant.

**Les paiements ne sont pas encore ouverts.** Pour l'instant, seuls la formule gratuite, l'essai Duo et
l'activation gratuite décrite plus bas sont disponibles. Choisir une formule sur la page Formules nous dit seulement qu'elle
vous intéresse : ce n'est pas une commande.

## Essai gratuit

Duo est gratuit pendant ${v.trialDays} jours, sans carte bancaire. Chaque compte peut en profiter **une seule fois**. À la
fin, vous revenez automatiquement à votre formule précédente et rien n'est débité.

Tant que les paiements ne sont pas ouverts, vous pouvez aussi activer gratuitement **une** formule payante de votre choix
pendant ${v.unlockDays} jours, une fois par compte et sans carte bancaire. Elle s'arrête automatiquement et rien n'est débité.

## Renouvellement et résiliation

Les formules payantes se renouvellent automatiquement chaque mois ou chaque année jusqu'à leur résiliation, possible à tout
moment sur la page Profil. La formule reste active jusqu'à la fin de la période payée, et la partie non utilisée n'est pas
remboursée, sauf si la loi l'exige. La suppression de votre compte met fin aussitôt à tout abonnement.

Si vous vivez dans l'UE, vous pouvez vous rétracter d'un achat sous 14 jours sans donner de raison : écrivez à ${v.contact}.
Au moment de payer, nous vous demandons si la formule doit commencer tout de suite. Si vous acceptez puis vous rétractez
pendant ces 14 jours, nous remboursons le prix, moins la part des jours où vous aviez déjà la formule.

## Fonctions IA

Le chat IA, la recherche IA, les suggestions « Surprends-moi » et certaines traductions sont produits par une IA. Ils peuvent
être faux, dépassés ou ne pas vous plaire, et ne remplacent pas un avis professionnel. Vérifiez vous-même ce qui compte,
comme la limite d'âge ou la plateforme où passe un film. N'écrivez pas d'informations personnelles sensibles dans le chat.

## Usage acceptable

Il est interdit : d'enfreindre la loi ; de harceler quelqu'un ou d'usurper son identité ; de publier des contenus haineux,
sexuels ou violents dans les noms, les notes ou les chats ; de contourner les limites des formules, les limites de requêtes ou
la sécurité ; d'extraire en masse les données de l'application ou des films ; de surcharger le service ; d'utiliser l'IA pour
créer des contenus à d'autres fins. Nous pouvons suspendre ou fermer les comptes concernés.

## Partenaires, groupes et invitations

Vous décidez à qui vous vous liez et qui vous invitez. Ce que vous partagez dans un couple ou un groupe (listes, notes
révélées, votes, soirées) est visible par ses membres. Avec un lien d'invitation, n'importe qui peut rejoindre ce swipe en
direct sous un nom de son choix, jusqu'à ce que le lien expire ou que vous l'annuliez. Ne le partagez donc qu'avec des
personnes de confiance.

## Données sur les films

Les informations sur les films, les affiches, les traductions et la disponibilité en streaming viennent de TMDB, de JustWatch
(via TMDB) et d'OMDb. Nous ne garantissons pas qu'elles soient complètes ou exactes, ni qu'un film soit disponible là où c'est
indiqué. Voir les Crédits ci-dessous.

## Notre responsabilité

Nous faisons tout pour que CoupleMovie fonctionne et que vos données soient en sécurité, mais le service est fourni tel quel,
sans garantie d'être toujours disponible ou sans erreur. Dans les limites permises par la loi, nous ne répondons pas des
dommages indirects, et notre responsabilité totale envers vous est limitée à ce que vous nous avez payé au cours des 12
derniers mois. Ces limites ne s'appliquent pas aux dommages causés volontairement ou par négligence grave, aux blessures ou au
décès, ni lorsque la loi les interdit. Rien ici ne limite vos droits de consommateur.

## Modifications et fin

Nous pouvons modifier ces conditions ; nous vous préviendrons dans l'application avant l'entrée en vigueur des changements
importants. Vous pouvez cesser d'utiliser CoupleMovie et supprimer votre compte à tout moment.

## Droit applicable et contact

Ces conditions sont soumises au droit du pays où vous vivez, et vous pouvez saisir les tribunaux de ce pays. Écrivez-nous
d'abord, pour que nous essayions de trouver une solution ensemble : ${v.contact}.

Ces conditions et la Politique de confidentialité existent en anglais, en polonais, en ukrainien, en espagnol et en français.
Si les versions diffèrent, la version anglaise s'applique, sauf si le droit du pays où vous vivez en décide autrement.

## Crédits

**This product uses the TMDB API but is not endorsed or certified by TMDB.** Autrement dit, CoupleMovie utilise l'API de TMDB,
mais TMDB ne l'approuve ni ne le certifie. Les tendances, les titres et résumés traduits, les données sur les séries et les
plateformes de streaming viennent de [The Movie Database (TMDB)](https://www.themoviedb.org/).

**Données de streaming fournies par [JustWatch](https://www.justwatch.com/)**, via TMDB.

Les détails des films (résumé, distribution, durée, affiches, note IMDb) viennent de l'[OMDb API](https://www.omdbapi.com/),
sous licence [CC BY-NC 4.0](https://creativecommons.org/licenses/by-nc/4.0/). IMDb est une marque d'IMDb.com, Inc. ;
CoupleMovie n'est pas affilié à IMDb.
`,
    storage: () => `
## Aucun cookie de suivi

CoupleMovie lui-même **ne dépose aucun cookie** et n'utilise aucun outil externe d'analyse, de publicité ou de suivi. Il n'y a donc
pas de bandeau cookies : tout ce qui suit est strictement nécessaire aux fonctions que vous utilisez.

Cloudflare, qui diffuse le site, peut déposer un cookie de sécurité de courte durée (comme \`__cf_bm\`, 30 minutes au plus) pour
distinguer les personnes des robots. Il ne sert pas à vous suivre
([cookies de Cloudflare](https://developers.cloudflare.com/fundamentals/reference/policies-compliances/cloudflare-cookies/)).

## Ce que garde votre navigateur

**Stockage local** (jusqu'à la déconnexion ou l'effacement) :

- \`jwt\` : vous garde connecté à votre compte. Supprimé à la déconnexion.
- \`lang\` : la langue choisie.
- \`cm_guest_invite\` : un accès invité en attente pendant que vous rejoignez un swipe en direct depuis un lien.
- \`cm_install_dismissed\` : indique que vous avez fermé la carte « installer l'application ».

**Stockage de session** (effacé à la fermeture de l'onglet) : \`couple_movie_chat_*\`, le chat IA affiché à l'écran.

**Cache du service worker** : les fichiers de l'application, pour qu'elle s'ouvre hors ligne. Aucune donnée personnelle.

**Abonnement push** : uniquement si vous autorisez les notifications. Il se gère dans le navigateur et sur la page Profil.

Vous pouvez effacer tout cela à tout moment dans les réglages du navigateur. Il faudra ensuite vous reconnecter.
`,
};
