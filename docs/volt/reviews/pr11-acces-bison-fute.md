# Accès aux flux Bison Futé restreints (Action b, Action c) : dossier préparatoire

Préparé le 16/12/2026 pour Guillaume (Hexoria). **Aucune demande n'a été déposée et aucune licence n'a été acceptée.** Ce document sert à décider. Sources : pages Bison Futé [Action b](https://www.bison-fute.gouv.fr/action-b.html), [Action c](https://www.bison-fute.gouv.fr/imprimer,article10590.html), [données RRN](https://www.bison-fute.gouv.fr/imprimer,article11219.html), [licence Action b v9](https://www.bison-fute.gouv.fr/IMG/pdf/Licence_reutilisation_donnees_action_b_-_v9.pdf) et [licence Action c](https://m.bison-fute.gouv.fr/IMG/pdf/Licence_reutilisation_donnees_action_c_-_vdef-3-3.pdf), lues le 16/12/2026.

## 1. Ce qu'on gagnerait

| Flux | Contenu utile pour VoltNav | Couverture ajoutée |
|---|---|---|
| Action b DIR (identifiants) | Événements temps réel, dont **bouchons**, fermetures, travaux | Réseau DIR (déjà en partie couvert par le flux ouvert) |
| QTV-SCA (identifiants) | Volume de trafic des sociétés d'autoroutes. Vitesses et temps de parcours SCA annoncés « ultérieurement » | Autoroutes concédées, dont Sanef, mais **sans vitesse aujourd'hui** |
| Action c (identifiants) | 7 catégories d'événements liés à la sécurité : chaussée glissante, obstacle, accident non sécurisé, travaux courts, visibilité réduite, contresens, obstruction | Réseau national, y compris les sociétés d'autoroutes qui publient |

À vérifier par écrit avant d'en attendre beaucoup : si les sociétés d'autoroutes (Sanef) publient bien leurs événements dans Action b / Action c, et avec quel délai. Les pages ne le disent pas clairement.

## 2. Démarche

1. Écrire à **diffusion-numerique@info-routiere.gouv.fr** en demandant des identifiants Action b (et QTV-SCA, Action c si ouverts à un prestataire de services).
2. « Valider » la licence correspondante (Action b v9 du 08/04/2026, Action c vdef 3-3). C'est un engagement contractuel de trois ans, reconduit tacitement, en droit français.
3. Recevoir les identifiants, puis lire les flux sous `http://tipi.bison-fute.gouv.fr/bison-fute-restreint/publications-restreintes/…`.

Coût : aucun n'est mentionné. Délais : non indiqués.

Point à clarifier : la page Action c décrit l'accès direct pour les **exploitants routiers**. Pour les **prestataires de services**, elle renvoie à des opérateurs privés (Coyote, Mediamobile, Michelin, TomTom). Il faut demander si Hexoria peut obtenir un accès direct en tant que prestataire.

## 3. Conditions de la licence (résumé, non juridique)

| Point | Action b v9 | Action c |
|---|---|---|
| Qui | Toute personne physique ou morale qui réutilise | Idem |
| Droits | Reproduire, publier, diffuser, extraire, combiner, intégrer dans un produit ; monde entier ; non exclusif | Idem, y compris redistribuer |
| Usage commercial | Pas interdit. Des « données payantes » éventuelles relèvent d'autres contrats | Pas interdit. L'information doit être **gratuite pour l'usager**, même dans un produit payant (art. 6) |
| Attribution | « Information fournie par … » + date de dernière mise à jour | Idem, sans suggérer une caution officielle |
| Intégrité | Ne pas altérer ni dénaturer ; l'événement doit être cité et localisé | Idem ; un changement de format reste possible |
| Durée des droits sur une donnée dynamique | Du début de diffusion de l'événement jusqu'à sa fin ou un changement d'état | Durée de l'événement |
| Mise en cache | Non traitée explicitement. Lecture prudente : garder un événement seulement tant qu'il est publié, le retirer dès sa disparition du flux | Idem |
| Obligations du licencié | Respecter le règlement (UE) 2015/962 ; si on **produit** soi-même ce type de données (ex. vitesses communautaires VoltNav), les publier sur le point d'accès national et remplir la déclaration de conformité | Diffuser l'information de sécurité avant les autres informations trafic ; mêmes obligations de publication si on produit |
| Déclaration de conformité | Peut être demandée aux prestataires ; formulaire annuel avant le 13 juillet (AFIMB) | Annuelle avant le 1er octobre (AFIMB), pour exploitants et prestataires |
| Contenus interdits | Promotion d'alcool, de la vitesse, contraires à la sécurité routière | Idem |
| Responsabilité | Données « en l'état », aucune garantie de continuité ; le licencié est seul responsable | Idem |
| Fin d'accès | Médiation possible, puis fermeture de l'accès en cas de manquements répétés | — |

Conséquences pour VoltNav :
- compatible avec une version Pro payante, à condition que l'information trafic reste accessible gratuitement (par exemple aussi dans la version gratuite) : **à confirmer par écrit** ;
- l'attribution et l'heure de mise à jour sont déjà prévues dans `TrafficSource` et `FeedTimes` ;
- une future source communautaire VoltNav pourrait faire de Hexoria un **producteur**, avec des obligations de publication : à anticiper avant de collecter des vitesses.

## 4. Projet de message (non envoyé)

> Objet : Demande d'accès aux flux Action b, QTV-SCA et Action c — application VoltNav (Hexoria)
>
> Bonjour,
>
> Hexoria développe VoltNav, une application de navigation hors ligne pour véhicules électriques (Android, Android Auto). Nous souhaitons afficher aux conducteurs les fermetures, bouchons et événements de sécurité du réseau routier national, avec la mention de la source et l'heure de mise à jour.
>
> Pourriez-vous nous indiquer :
> 1. les conditions d'accès aux flux Action b, QTV-SCA et Action c pour un prestataire de services (et non un exploitant routier) ;
> 2. si les sociétés concessionnaires (notamment Sanef sur l'A1, l'A16, l'A26 et l'A29) publient leurs événements dans ces flux, et avec quel délai ;
> 3. si un relais serveur qui récupère les flux puis les transmet à nos applications, sans les modifier, est conforme à la licence ;
> 4. les règles de conservation en cache attendues, et si l'information doit rester gratuite dans une application dont certaines fonctions sont payantes.
>
> Nous ne produisons pas aujourd'hui de données de trafic.
>
> Cordialement,
> [Nom, Hexoria, coordonnées]

## 5. Architecture relais sur le VPS Hexoria (étude, rien de déployé)

Objectif : que les identifiants ne soient **jamais** dans l'APK, et que l'application ne fasse qu'une requête légère.

```
Bison Futé (Action b / c, QTV-SCA)  ─┐
Bison Futé DIR ouvert               ─┼─> relais VPS Hexoria ──HTTPS──> application VoltNav
                                     │     (identifiants côté serveur)     (TrafficProvider « relais »,
                                     │                                      même interface que Bison Futé)
```

- **Récupération** : toutes les 2 à 5 minutes, requêtes conditionnelles (ETag), validation DATEX II avant remplacement, comme `BisonFuteDirProvider`.
- **Diffusion** : les fichiers DATEX II tels quels, compressés, par fournisseur. Aucune altération du contenu (licence), avec l'heure de publication d'origine et l'heure de récupération. L'application garde sa propre politique de fraîcheur. Un filtrage géographique, par région ou par emprise, réduirait le volume, mais il faut d'abord vérifier qu'il ne constitue pas une « altération ».
- **Vie privée** : pas de compte, pas d'identifiant d'appareil, pas de journal des positions. Si l'application demande une emprise, l'arrondir à une grille large (ex. un département). Journaux du serveur sans adresse IP complète, conservés peu de temps.
- **Sécurité** : identifiants dans un fichier hors du dépôt, lisible seulement par le service ; TLS ; limitation de débit. L'application vérifie le nom d'hôte, pas de clé embarquée qui donnerait accès aux flux bruts.
- **Coût** : rien de nouveau si le VPS existant suffit. Estimation à vérifier : quelques centaines de Ko par appareil et par quart d'heure de navigation, servis compressés.
- **Panne** : si le relais tombe, l'application retombe sur le flux ouvert direct, puis sur son cache, avec l'âge réel des données.
- **Licence** : le relais redistribue à des tiers (les utilisateurs). Les licences le permettent en transmettant les mêmes conditions. Les attributions sont gardées dans chaque fichier.

Côté application, c'est un nouveau `TrafficProvider` (`VoltRelayProvider`) qui produit des `TrafficSnapshot` : rien d'autre ne change.

## 6. Décisions qui restent à Guillaume

1. Envoyer ou non le message du §4, et au nom de quelle entité.
2. Accepter ou non les licences (engagement de trois ans).
3. Déployer ou non le relais sur le VPS.
