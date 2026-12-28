# Parcours « Devenir testeur » (V5)

28/12/2026. Sur la branche `claude/website-v5`, rien n'est en ligne, rien n'est commité. Les candidatures sont fermées par
défaut : sans action de Guillaume sur le serveur, la page ne collecte rien.

## Ce qui existe

- **`/devenir-testeur`** (`src/pages/devenir-testeur.astro`, indexable, fil d'Ariane en JSON-LD). Deux parcours dès le
  premier écran : « Je souhaite devenir testeur » (formulaire) et « J'ai déjà une invitation » (code, puis
  `/invitation#CODE`, avec `normalize` et `maps` de `src/lib/invitation.ts`).
- **Règles du formulaire** : `src/lib/apply.ts`, testées par `tests/apply.test.ts`, miroir de `Store.application` dans
  `tools/volt/testers/store.py`. Script de la page : `src/scripts/apply.ts`.
- **Au chargement**, la page demande `GET /testeurs/api/v1/apply`. Ouvert : le formulaire s'affiche. Fermé, serveur muet
  ou navigateur sans JavaScript : un message et un lien `mailto:` vers contact@hexoria.fr, avec les mêmes questions.
- **Serveur, administration, conservation, ouverture** : `docs/volt/TESTERS.md` §13.
- `/testeurs` pointe vers la nouvelle page. `tests/check-release.mjs` et `deploy/check-endpoints.sh` la contrôlent.
- `deploy/nginx.conf` n'a pas changé : la politique de contenu par défaut autorise déjà `connect-src 'self'`, et l'envoi
  passe par Caddy vers le serveur des testeurs, pas par nginx. Son commentaire « the site has no forms or API » reste vrai
  pour nginx seul.

## À relire par Guillaume avant mise en ligne

Ces textes sont nouveaux et n'ont été validés par personne. Les deux pages juridiques gardent `status: valide` et leur
date du 23/12 : à ajuster à la validation.

1. `src/content/legal/confidentialite.md`, section 10 : la phrase « ne contient aucun formulaire » est remplacée, et un
   paragraphe « Candidatures au programme de test » est ajouté. Section 13 : une ligne « Candidature au programme de test ».
2. `src/content/legal/testeurs-confidentialite.md`, section 2 : sous-partie « Avant d'être testeur : votre candidature ».
3. Le texte d'information sous le formulaire (« Ce que deviennent vos réponses ») et le libellé de la case d'accord, dans
   `devenir-testeur.astro`. S'il change après l'ouverture, augmenter `NOTICE` (`apply.ts`) et `APPLICATION_NOTICE`
   (`store.py`) ensemble.
4. Les durées, nouvelles : 12 mois en attente, 30 jours après un refus, durée de l'accès pour une candidature acceptée.
5. Base légale retenue : consentement (art. 6.1.a). Hébergeur : IONOS, Espagne, comme le reste du programme.
6. Deux affirmations à vérifier sur le VPS avant de les publier : « votre adresse IP n'est pas enregistrée avec la
   candidature » est vraie pour le service des testeurs (il n'écrit aucun journal par requête) ; le journal d'erreurs de
   Caddy, déjà décrit en section 10, peut noter l'adresse d'un envoi refusé.

## Ouvrir les candidatures

Après validation des points ci-dessus, mise en ligne du site et du service : `APPLICATIONS_OPEN=1` dans le `.env` du
service des testeurs, conteneur `voltnav-testers` recréé (`docs/volt/TESTERS.md` §13). Un déploiement est une action à
part, à demander.

## Vérifié le 28/12, en local seulement

- Tests Python du service : 90 dans `test_testers.py`, dont 10 pour les candidatures.
- `npm run test:unit`, `astro check`, `astro build`.
- Essai dans Chromium (Playwright) avec `dist/` servi selon les règles de nginx et `/testeurs/*` relayé vers un service
  local, base temporaire, adresses en `@example.org` : candidature au clavier seul, doublon, champs invalides, refus du
  serveur, champ leurre, parcours invitation, mode fermé, serveur muet, sans JavaScript, 320, 390, 768 et 1440 px sans
  débordement, cibles de 44 px, console sans erreur, puis l'onglet Candidatures de l'espace de suivi (accepter, créer
  l'invitation, refus expliqué, supprimer).
- Non fait : essai derrière le vrai Caddy et le vrai nginx, Firefox et WebKit, lecteur d'écran, téléphone réel, envoi
  réel d'un `mailto:`.
