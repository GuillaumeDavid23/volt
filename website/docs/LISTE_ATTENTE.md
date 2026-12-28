# Liste d'attente des futurs testeurs : étude

> **Mise à jour du 28/12/2026.** L'étude ci-dessous date du 18/12 et décrit l'état d'alors. Depuis, la branche du site V5
> contient une page `/devenir-testeur` avec un formulaire de candidature (option B de cette étude : formulaire vers notre
> propre serveur, celui des testeurs), **fermé par défaut** : tant que `APPLICATIONS_OPEN=1` n'est pas posé sur le serveur,
> la page ne montre que le lien `mailto:` (option A) et rien n'est collecté. Ce n'est plus une liste d'attente à prévenir
> une fois, mais une candidature lue et décidée par Guillaume. Détail : `docs/v5/TESTEURS.md` et `docs/volt/TESTERS.md` §13.
> Rien n'est en ligne ; les textes juridiques ajoutés restent à relire.

18/12/2026. Demande de Guillaume : « Étudier une liste d'attente pour les futurs testeurs, sans activer de collecte avant
validation. » **Rien n'est activé.** Le site ne contient aucun formulaire ni champ qui envoie quoi que ce soit : seule une
phrase sur /assistance (#testeurs et FAQ « Comment devenir testeur ? ») annonce qu'une liste ouvrira plus tard.

## 1. Ce qu'on veut, et ce qu'on ne veut pas

- Recueillir l'intérêt de conducteurs de voitures électriques pour les prochains tests (test fermé Google Play, puis
  ouvert), et pouvoir les prévenir **une fois**, au moment de l'ouverture.
- Ne rien recueillir d'autre que ce qui sert à ça. Pas de compte, pas de profil, pas de prospection pour autre chose.
- Rester cohérent avec la promesse du site : ni cookie non essentiel, ni service tiers, ni requête vers un autre hôte
  (vérifié par `tests/run-e2e.mjs` et `tests/check-links.mjs`).
- Garder la CSP actuelle (`connect-src 'self'`, `form-action 'self'`) : un formulaire vers un service externe l'enfreindrait.

## 2. Options

| Option | Comment | Données et transferts | Travail | Avis |
|---|---|---|---|---|
| A. Lien `mailto:` | Bouton « Écrire pour être prévenu » qui ouvre la messagerie avec un sujet prérempli vers `contact@hexoria.fr` | Adresse e-mail et ce que la personne écrit, dans la boîte de l'éditeur (hébergeur de la messagerie à préciser ; le site, lui, est chez IONOS d'après les mentions légales) | Très faible : l'adresse doit d'abord fonctionner (point 4 de `SYNTHESE_JURIDIQUE.md`) | **Recommandé pour commencer** |
| B. Point d'entrée minimal sur le VPS, double opt-in | Formulaire HTML sans JavaScript posté vers `/liste-attente` (même hôte), petit service (une centaine de lignes) qui écrit l'adresse en attente, envoie un lien de confirmation, ne garde que les adresses confirmées | E-mail, date du consentement, version du texte accepté ; serveur sous contrôle de l'éditeur | Moyen : service, base (SQLite suffit), envoi d'e-mails (SPF/DKIM pour ne pas finir en spam), sauvegarde, purge, supervision | Bon si l'option A déborde (plus de quelques dizaines de demandes) |
| C. Test fermé Google Play par Google Group | La personne rejoint un Google Group (ou une liste d'adresses Gmail dans la Play Console), puis s'inscrit au test depuis le lien d'adhésion Play | Google traite l'adresse (compte Google obligatoire) ; l'éditeur voit la liste des membres | Faible, mais seulement **quand le test fermé existe** ; Google impose de toute façon 12 testeurs pendant 14 jours pour un nouveau compte développeur personnel avant la production (à vérifier sur la console au moment voulu) | Excellent pour le test fermé lui-même, pas pour une liste « en attendant » |
| D. Services tiers de formulaires ou d'e-mailing (Google Forms, Typeform, Tally, Mailchimp, Brevo…) | Formulaire intégré ou lien externe | Données chez un sous-traitant, souvent hors UE, avec cookies et traceurs ; contrat de sous-traitance (art. 28) à signer | Faible au départ | **À éviter** (voir §3) |

### Pourquoi éviter les services tiers (option D)

- Ils ajoutent un sous-traitant et souvent un transfert hors UE, à déclarer dans la politique de confidentialité, avec
  un contrat art. 28 et une analyse du transfert.
- Un formulaire intégré charge des scripts, polices ou traceurs d'un autre hôte : le site perdrait son « aucune requête
  tierce », la CSP devrait être élargie et un bandeau cookies pourrait devenir nécessaire.
- Les données sortent du contrôle de l'éditeur (export, suppression, durée de conservation dictés par le service).
- Pour quelques dizaines d'adresses, rien ne justifie ce coût juridique.

## 3. Minimisation des données

À garder, et rien d'autre :

| Donnée | Pourquoi |
|---|---|
| Adresse e-mail | Prévenir à l'ouverture du test |
| Date et heure du consentement (et, option B, date de confirmation) | Prouver le consentement (art. 7.1) |
| Version du texte d'information acceptée | Savoir à quoi la personne a consenti |

Facultatif, seulement si c'est utile au choix des testeurs et dit clairement : modèle de voiture (liste fermée ou
texte libre court) et « j'ai un boîtier OBD2 : oui / non ». Ce serait utile pour l'OBD2 (une seule voiture essayée à ce
jour), mais chaque champ ajouté doit être justifié ; la version minimale s'en passe. Jamais : nom, téléphone, adresse,
plaque d'immatriculation, numéro de série (VIN), position.

Pas de journal d'adresses IP au-delà des journaux techniques du serveur web (déjà décrits dans la politique), pas
d'identifiant d'appareil, pas de pixel de suivi dans les e-mails.

## 4. Base légale, conservation, suppression

- **Base légale** : consentement (RGPD art. 6.1.a), libre, explicite, par une case non cochée ou un geste volontaire
  (écrire l'e-mail en option A). Retrait aussi simple que le don : lien de désinscription dans chaque e-mail, ou simple
  réponse.
- **Finalité unique** : prévenir de l'ouverture des tests de VoltNav. Pas de lettre d'information, pas de prospection
  pour d'autres produits d'Hexoria sans nouveau consentement (prospection électronique : art. L34-5 CPCE).
- **Conservation** : jusqu'à l'ouverture du test et l'envoi de l'invitation, puis suppression ; au plus **12 mois** après
  l'inscription si le test n'a pas ouvert, avec un rappel avant suppression (« toujours intéressé ? ») ou suppression
  directe. Les adresses non confirmées (option B) sont supprimées après **7 jours**.
- **Suppression** : sur simple demande (art. 17), sous un mois ; lien de désinscription qui supprime immédiatement
  (pas de liste noire, sauf un hachage pour empêcher la réinscription forcée, à éviter si inutile).
- **Droits** : accès, rectification, effacement, retrait du consentement, réclamation auprès de la CNIL.
- **Registre des traitements** : ajouter une ligne (art. 30, même pour une petite structure dès que le traitement n'est
  pas occasionnel).
- **Sécurité** : option A : boîte protégée par mot de passe fort et double authentification, dossier dédié, export
  et purge manuels ; option B : base sur le VPS hors de la racine web, sauvegarde chiffrée, accès SSH par clé.

## 5. Texte d'information (brouillon, à faire valider)

> **Être prévenu de l'ouverture des tests de VoltNav**
>
> En laissant votre adresse e-mail, vous acceptez qu'Hexoria vous écrive pour vous prévenir quand les tests de VoltNav
> s'ouvriront. C'est tout : pas de lettre d'information, pas de publicité, aucune transmission à un tiers.
>
> Nous gardons votre adresse et la date de votre accord jusqu'à l'envoi de l'invitation, et au plus 12 mois. Vous
> pouvez la faire supprimer à tout moment, par le lien présent dans chaque message ou en écrivant à
> contact@hexoria.fr. Vous disposez aussi d'un droit d'accès, de rectification et de réclamation auprès de la
> CNIL (cnil.fr). Responsable du traitement : Hexoria, [adresse des mentions légales]. Détails : politique de
> confidentialité, section « Liste d'attente ».

La politique de confidentialité (`src/content/legal/confidentialite.md`) devra gagner une section « Liste d'attente »
(finalité, base, données, durée, destinataires : aucun, hébergeur de la messagerie ou du VPS comme sous-traitant).

## 6. Anti-spam

- Option A : rien à faire côté site (pas de formulaire). Filtrage de la messagerie.
- Option B, sans service tiers ni CAPTCHA externe :
  - double opt-in (le lien de confirmation fait foi ; une adresse saisie par un tiers ne reçoit qu'un seul e-mail) ;
  - champ piège caché (« honeypot ») et délai minimal entre affichage et envoi (jeton signé côté serveur) ;
  - limitation de débit par IP et globale au niveau nginx (`limit_req`), taille de requête bornée ;
  - au plus un e-mail de confirmation par adresse et par 24 h ;
  - validation stricte de l'adresse, aucune donnée renvoyée dans la page (pas d'énumération).
- Pas de reCAPTCHA, hCaptcha ou Turnstile : ce sont des services tiers.

## 7. À valider avant toute activation

1. L'adresse `contact@hexoria.fr` fonctionne (MX, envoi et réception testés) : prérequis de A, et utile à B.
2. Choix de l'option (A d'abord, B plus tard, C au moment du test fermé).
3. Liste des données (minimale ou avec modèle de voiture et OBD2).
4. Texte d'information (§5) et section ajoutée à la politique de confidentialité, relus par Guillaume.
5. Durée de conservation (12 mois proposée) et procédure de suppression.
6. Ligne au registre des traitements.
7. Option B seulement : code relu, envoi d'e-mails configuré (SPF, DKIM, DMARC), sauvegarde et purge automatiques
   testées, CSP inchangée (`form-action 'self'`), tests e2e étendus (aucune requête tierce, formulaire utilisable sans
   JavaScript, message d'erreur accessible).
8. Qui lit la liste et quand on écrit (une seule invitation par phase de test).

## 8. Recommandation

1. **Maintenant** : rien de plus que la phrase actuelle du site.
2. **Dès que `contact@hexoria.fr` fonctionne** : option A, un lien `mailto:` avec le sujet « Liste d'attente
   VoltNav », le texte du §5 juste au-dessus, et la section de la politique de confidentialité. Coût quasi nul, aucune
   donnée sur le serveur du site, aucun tiers ajouté.
3. **À l'ouverture du test fermé Google Play** : option C pour l'inscription au test lui-même ; on écrit une fois aux
   personnes de la liste avec le lien d'adhésion, puis on supprime la liste.
4. **Option B seulement si** le volume dépasse ce qu'une boîte gère à la main (ordre de grandeur : une centaine de
   demandes), ou si l'on veut des champs structurés (voiture, OBD2).
5. **Jamais l'option D.**
