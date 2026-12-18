# Synthèse des 33 points juridiques (18/12/2026, soir)

Reprend `LEGAL_A_VALIDER.md` point par point, après les décisions P1 à P6 de Guillaume (18/12) et les vérifications faites depuis. Trois catégories :

- **Réglé** : traité techniquement, rien à décider.
- **Technique, à finir par Claude** : vérification ou mesure à faire, sans décision de Guillaume (certaines attendent le PC).
- **Décision ou action de Guillaume** : un choix, un document, un contrat ou un geste que lui seul peut faire. Une recommandation est donnée à chaque fois.

Rien ici n'est un avis juridique.

## Résumé

| Catégorie | Points |
|---|---|
| Réglé (11) | 2, 6, 7, 8, 9, 14, 17*, 20 (GitHub), 21, 30, 31 |
| Technique, à finir par Claude (7) | 3 (technique), 10, 11, 18, 20 (Hugging Face, Organic Maps), 26, 33 |
| Décision ou action de Guillaume (17) | 1, 3 (domaine), 4, 5, 12, 13, 15, 16, 19, 22, 23, 24, 25, 27, 28, 29, 32 |

Les points 3 et 20 apparaissent dans deux catégories, d'où 35 entrées pour 33 points. \* 17 : base légale proposée dans le texte (intérêt légitime + interrupteur), une simple confirmation suffit.

## Décisions de Guillaume, par ordre d'urgence

### Avant toute publication du site

| # | Sujet | Ce qu'il faut | Recommandation |
|---|---|---|---|
| 4 | Adresse de contact | Créer `contact@voltnav.hexoria.fr` (déjà inscrite dans les pages comme « proposée, pas encore opérationnelle ») et la tester | La créer comme alias de la boîte Hexoria ; l'enregistrement MX de `voltnav.hexoria.fr` est à ajouter chez le registrar |
| 3 | Domaine unique | Le site et la télémétrie sont sur `volt.hexoria.fr`, l'adresse proposée et l'étude des liens d'app utilisent `voltnav.hexoria.fr` | Choisir **`voltnav.hexoria.fr`** comme domaine public (site, politique, liens d'app) et garder `volt.hexoria.fr` pour la télémétrie, avec une redirection 301 de `volt.hexoria.fr/` vers le nouveau domaine. À trancher avant la fiche Play, car l'URL de la politique y sera saisie |
| 12 | Identité d'Hexoria | Un extrait Kbis ou RNE récent | Vérifier dénomination, capital, siège, RCS, TVA, téléphone ; je corrige les pages ensuite |
| 13 | Hébergeur | Lire l'entité sur le contrat ou une facture IONOS, plus son téléphone (obligatoire) | Me transmettre l'entité exacte ; le téléphone de l'entité se trouve ensuite sur ses mentions légales |
| 16 | Délégué à la protection des données | Confirmer qu'aucun n'est désigné | Aucun : l'activité ne suit pas les personnes à grande échelle |
| 19 | Conservation des rapports et messages reçus | Fixer une durée | 12 mois au plus, ou suppression dès la correction |

### Avant le test fermé ou la publication sur Google Play

| # | Sujet | Ce qu'il faut | Recommandation |
|---|---|---|---|
| 1 | Licence des cartes Organic Maps | Accord écrit d'Organic Maps, ou cartes produites par VoltNav | Demander l'accord maintenant (courriel à legal@organicmaps.app) tout en poursuivant le pilote de génération ; c'est le seul point vraiment bloquant pour Play |
| 5 | Formulaire Sécurité des données | Le remplir dans la Play Console (obligatoire dès le test fermé) | Reprendre les réponses de l'audit §7 (position approximative collectée et partagée avec MET Norway, optionnelle) après la capture réseau (point 10) |
| 22 | Tranche d'âge | La choisir dans la Play Console | Public adulte (application d'aide à la conduite) |
| 27 | OBDb | Prévenir OBDb avant une diffusion publique | Un court message au projet, que je peux rédiger |
| 28 | Voix « Estelle » (Kyutai) | Envoyer le courriel déjà préparé | Indispensable avant une version payante ; garder la voix éteinte par défaut en attendant |
| 29 | Tarifs de péage | Garder ou non ce jeu de données non officiel | Le garder avec la mention « estimation, source non officielle », ou le retirer de la version publique |
| 32 | Accès au test privé | Ouvrir ou non une inscription | Garder « pas d'inscription ouverte » tant que l'adresse de contact n'existe pas |

### Avant une offre payante

| # | Sujet | Recommandation |
|---|---|---|
| 15 | Marque VoltNav | Vérifier sa disponibilité (INPI, EUIPO) puis la déposer ; d'ici là, les CGU ne parlent pas de marque déposée |
| 23 | Clause de responsabilité des CGU | Relecture par un juriste |
| 24 | Médiateur de la consommation | Obligatoire avant toute vente aux particuliers ; à choisir à ce moment-là |
| 25 | Juridiction pour les professionnels | Tribunaux d'Amiens |

## Réglé

| # | Sujet | Comment |
|---|---|---|
| 2 | Éditeur OpenStreetMap | Retiré de l'application (P1) ; sa section est supprimée de la politique |
| 6 | Météo | Interrupteur « Météo en ligne » (P4) ; la politique et la FAQ le décrivent |
| 7 | HTTPS | Imposé partout (P2) ; la politique dit maintenant « toutes les connexions sont chiffrées » |
| 8 | Configuration distante d'Organic Maps | Ignorée sauf la liste des serveurs de cartes (P3), plus d'en-tête de langue ; politique mise à jour |
| 9 | Liens `omaps.app`, commandes de débogage | Liens retirés (P6), commandes ignorées dans les versions publiques (P2) ; la politique décrit le lien openstreetmap.org partagé |
| 14 | Référence légale | Depuis la loi SREN, identification à l'article 1-1 de la LCEN, sanctions à l'article 1-2 (lecture d'un commentaire d'avocat, Légifrance inaccessible depuis le cloud). Les pages ne citent aucun numéro d'article, donc rien à corriger |
| 17 | Base légale de la météo | Intérêt légitime, avec opposition par l'interrupteur, inscrit dans la politique (confirmation demandée) |
| 20 | GitHub | GitHub, Inc. garde sa propre certification Data Privacy Framework (page Microsoft des entités couvertes) ; inscrit dans la politique |
| 21 | Télémétrie de test | Absente des versions publiques (P5, contrôle automatique à la compilation) ; gardée dans la politique par transparence, section 11 |
| 30 | Liens internes des brouillons | Alignés sur les routes du site |
| 31 | Date de l'Alpha 1 | 16/12/2026 confirmé par le dépôt (préversion v0.1.0-alpha.1 fusionnée le 16/12 à 0 h 04, heure de Paris ; tag `alpha-1` le 16/12) ; formulation corrigée |

## Technique, à finir par Claude

| # | Sujet | Ce qui reste | Dépend de |
|---|---|---|---|
| 3 | Lien vers la politique dans l'application | Ajouter le lien (À propos ou Réglages) une fois le domaine choisi | Choix du domaine ; chantier Alpha 4.5 |
| 10 | Capture réseau de l'APK publique | Démarrage à froid, arrière-plan, carte, météo allumée puis éteinte | PC (demandée par le chantier confidentialité) |
| 11 | Divulgation Google Play services (localisation) | Relire la page Google « Play services data disclosure » et citer précisément | Rien |
| 18 | Journaux Caddy | Lire la rotation réelle sur le VPS et inscrire la durée | Relevés VPS (lecture seule, via le coordinateur) |
| 20 | Hugging Face et serveurs Organic Maps | Hugging Face ne cite pas le cadre UE–États-Unis : proposer d'héberger la voix ailleurs ; localiser les serveurs de cartes | Rien |
| 26 | Licences | Licence exacte Bison Futé (étudiée dans la PR 50), version CC BY-SA d'OBDb, liens vers les textes | Rien |
| 33 | Statuts « essayé » des fonctions | Les relire après le prochain essai sur route | Prochain essai |

## Sources consultées ce soir

- Microsoft, entités couvertes par sa certification Data Privacy Framework (GitHub et LinkedIn gardent leur propre certification) : <https://www.microsoft.com/en-us/privacy/microsoft-data-privacy-framework-covered-entities>
- Hugging Face, politique de confidentialité (serveurs aux États-Unis, établissement principal dans l'UE : Hugging Face SAS, Paris) : <https://huggingface.co/privacy>
- Commentaire d'avocat sur les mentions légales après la loi SREN (LCEN art. 1-1 et 1-2) : <https://www.simonnetavocat.fr/mentions-legales-dun-site-internet-obligations-sanctions-et-modele/>
- Audit de confidentialité Play à jour (P1 à P6) : `/mnt/project-files/audit-play/AUDIT_CONFIDENTIALITE_PLAY.md` §0
