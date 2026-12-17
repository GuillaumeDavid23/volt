# Accès aux flux Bison Futé restreints (Action b, Action c) : dossier préparatoire

> **17/12/2026 :** le service Bison Futé a répondu et propose les licences Action B et Action C. Elles ne sont pas encore signées. Guillaume demande des précisions (accès, gratuité, couverture, conservation historique). Analyse intégrale : [traffic-licences-action-bc.md](traffic-licences-action-bc.md). Plan technique : [../TRAFFIC_EVOLUTION.md](../TRAFFIC_EVOLUTION.md).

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

## 4. Demande prête à envoyer au nom d'Hexoria (NON envoyée)

Le 16/12/2026, Guillaume a validé Hexoria comme entité porteuse de VoltNav pour les demandes d'accès. **Ce message ne part qu'après sa validation explicite**, et aucune licence n'est acceptée avant. Les champs entre crochets restent vides dans le dépôt : Guillaume les remplit au moment de l'envoi, hors GitHub.

**Cette demande n'est pas nécessaire pour démarrer.** Les trois flux ouverts (événements DIR, vitesses DIR, DiaLog) se lisent sans compte ni identifiant, et VoltNav les lit déjà ainsi (voir [pr11-licences-sources.md](pr11-licences-sources.md), §0). La demande ne sert qu'à obtenir ce qu'ils ne couvrent pas : autoroutes concédées, bouchons Action b, événements de sécurité Action c. Décision du 16/12 : commencer avec les flux ouverts et garder ce brouillon pour plus tard.

> **À** : diffusion-numerique@info-routiere.gouv.fr
> **Objet** : Hexoria / VoltNav : demande d'accès aux flux Action b, QTV-SCA et Action c
>
> Bonjour,
>
> Hexoria [forme juridique, SIREN, adresse] édite VoltNav, une application de navigation pour véhicules électriques (Android et Android Auto) qui fonctionne hors ligne. Nous souhaitons informer les conducteurs des fermetures, bouchons et événements de sécurité du réseau routier national, avec la mention de la source et l'heure de mise à jour, comme le prévoient vos licences. Nous utilisons déjà les flux ouverts du réseau non concédé publiés sous Licence Ouverte 2.0.
>
> Nous souhaiterions savoir :
> 1. si Hexoria, en tant que prestataire de services (et non exploitant routier), peut obtenir un accès direct aux flux Action b, QTV-SCA et Action c, et selon quelle procédure ;
> 2. si les sociétés concessionnaires, notamment Sanef sur l'A1, l'A16, l'A26 et l'A29, publient leurs événements dans ces flux, et avec quel délai ;
> 3. si un serveur relais exploité par Hexoria, qui récupère les flux une seule fois puis les transmet à nos applications en conservant le contenu, la source et les horodatages, est conforme aux licences ;
> 4. quelles règles de conservation en cache vous attendez, et si l'information doit rester gratuite pour l'usager lorsque l'application propose aussi des fonctions payantes ;
> 5. si les coordonnées des stations de comptage de la DIR Nord et de la DIR Nord-Ouest, absentes du fichier refDir.csv publié, pourraient y être ajoutées.
>
> Hexoria ne produit pas aujourd'hui de données de trafic et ne collecte pas la position de ses utilisateurs.
>
> Cordialement,
> [Prénom Nom, fonction], Hexoria
> [Téléphone, courriel professionnel]

Pièces à préparer seulement si la réponse le demande : extrait Kbis ou avis de situation SIREN, description de l'application.

## 5. Relais sur le VPS

Principe validé par Guillaume le 16/12/2026, sur son VPS IONOS, **sans déploiement**. La conception complète est dans [pr11-relais-vps.md](pr11-relais-vps.md). Les identifiants éventuels resteront sur le serveur, jamais dans l'APK.

## 6. Décisions qui restent à Guillaume

1. ~~Entité porteuse~~ : Hexoria (validé le 16/12/2026).
2. Envoyer le message du §4 (après avoir rempli les crochets).
3. Accepter ou non les licences Action b / Action c une fois les réponses reçues (engagement de trois ans).
4. Déployer le relais (plus tard).
