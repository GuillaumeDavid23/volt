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
| Décision ou action de Guillaume (17, dont 3 et 4 déjà tranchés : 15 restent) | 1, 3 (domaine), 4, 5, 12, 13, 15, 16, 19, 22, 23, 24, 25, 27, 28, 29, 32 |

Les points 3 et 20 apparaissent dans deux catégories, d'où 35 entrées pour 33 points. \* 17 : base légale proposée dans le texte (intérêt légitime + interrupteur), une simple confirmation suffit.

## Liste consolidée des 17 points qui demandaient Guillaume (état au 18/12, 21 h 45)

Deux sont déjà tranchés : le domaine (point 3, `volt.hexoria.fr`) et l'adresse de contact (point 4, `contact@volt.hexoria.fr`, que Guillaume crée). Il en reste **15**, rangés par échéance. Les mentions légales restent en brouillon jusqu'au point 12.

| # | Échéance | Sujet | Ce qu'il faut de Guillaume | Ma recommandation |
|---|---|---|---|---|
| 3 | — | Domaine unique | **Tranché** : `volt.hexoria.fr` | — |
| 4 | Avant le site | Adresse de contact | **Décidé** : créer `contact@volt.hexoria.fr` (MX de `volt.hexoria.fr` à ajouter) et me dire quand elle fonctionne | Je retire alors la mention « pas encore opérationnelle » |
| 12 | Avant le site | Identité d'Hexoria | Un extrait Kbis ou RNE récent | Je corrige les mentions légales ensuite et retire le brouillon |
| 13 | Avant le site | Hébergeur | L'entité IONOS du contrat ou d'une facture | Je complète le nom, l'adresse et le téléphone (obligatoire) |
| 16 | Avant le site | Délégué à la protection des données | Confirmer « aucun » | Aucun |
| 19 | Avant le site | Conservation des messages et rapports reçus | Une durée | 12 mois au plus, ou dès la correction |
| 1 | Avant Play (test fermé) | Licence des cartes Organic Maps | Demander l'accord écrit, ou attendre nos propres cartes | Écrire à Organic Maps maintenant, en parallèle du pilote de cartes ; seul point vraiment bloquant pour Play |
| 5 | Avant Play (test fermé) | Formulaire Sécurité des données | Le saisir dans la Play Console | Après la capture réseau, avec les réponses de l'audit §7 |
| 22 | Avant Play (test fermé) | Tranche d'âge | La choisir dans la Play Console | Adultes |
| 27 | Avant toute diffusion publique | OBDb | Prévenir le projet | Je rédige le message, tu l'envoies |
| 28 | Avant toute diffusion publique | Voix « Estelle » (Kyutai) | Envoyer le courriel préparé | Voix éteinte par défaut en attendant |
| 29 | Avant toute diffusion publique | Tarifs de péage non officiels | Garder ou retirer | Garder avec la mention « estimation, source non officielle » |
| 32 | Quand l'adresse existe | Accès au test privé | Ouvrir ou non une inscription | Rester fermé tant que le test se fait entre proches |
| 15 | Avant une offre payante | Marque VoltNav | Recherche d'antériorité puis dépôt | INPI ou EUIPO ; d'ici là les CGU ne parlent pas de marque déposée |
| 23 | Avant une offre payante | Clause de responsabilité des CGU | Relecture par un juriste | — |
| 24 | Avant une offre payante | Médiateur de la consommation | En choisir un | Obligatoire avant toute vente aux particuliers |
| 25 | Avant une offre payante | Juridiction pour les professionnels | Choisir | Tribunaux d'Amiens |

Point 17 (base légale de la météo) : intérêt légitime avec opposition par l'interrupteur, déjà inscrit ; une confirmation suffit, il n'est pas compté ici.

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
