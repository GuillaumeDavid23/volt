# Licences Bison Futé « Action B » et « Action C » : analyse intégrale

Rédigé le 17/12/2026, après la réponse officielle du service Bison Futé à Guillaume. Ce n'est pas un avis juridique : c'est une lecture clause par clause, faite pour un développeur. **Aucune licence n'est signée. Rien n'est archivé, déployé ni payé.**

| Document | Version | Pages | SHA-256 du PDF téléchargé le 17/12/2026 |
|---|---|---|---|
| [Licence Action B](https://www.bison-fute.gouv.fr/IMG/pdf/Licence_reutilisation_donnees_action_b_-_v9.pdf) : informations en temps réel sur la circulation, règlement délégué (UE) 2015/962 | v9 (titre interne « v7 », PDF du 08/04/2026) | 5 | `7e314b03…f730761ae` |
| [Licence Action C](https://www.bison-fute.gouv.fr/IMG/pdf/Licence_reutilisation_donnees_action_c_-_vdef-3-3.pdf) : informations liées à la sécurité routière, règlement délégué (UE) 886/2013, décret 2015-474 | vdef 3-3 (PDF du 08/04/2026) | 4 | `9c71babe…bf73739c4858` |

Empreintes complètes : B `7e314b036dcd66784c9f1ad86ff2b26bd309f41f731c115ef2fbb98f730761ae`, C `9c71babe8a6f2f5dd51f4e6048bc2c3ac0097cdd0dea68fcf06bfb73739c4858`. Si le fournisseur envoie une autre version à signer, il faudra comparer.

## 1. En bref

- **Usage commercial permis**, y compris dans une application payante. Redistribution et intégration dans un produit permises (art. 5, B et C).
- **Licence B :** elle peut être complétée par un accord écrit séparé, qui fixerait des conditions financières (art. 4). La gratuité n'est donc pas écrite dans la licence : c'est la question posée au fournisseur.
- **Licence C :** l'information de sécurité doit être diffusée **gratuitement**, même dans une application payante. Elle passe **avant toute autre information de trafic** et doit toucher le plus d'usagers possible (art. 6). Conséquence pour une future version Pro : ces alertes ne peuvent pas être réservées aux abonnés.
- **Droit d'usage limité à la vie de l'événement.** Il court de la première diffusion jusqu'à la fin de l'événement, et pour la B aussi jusqu'à un **changement d'état** (art. 5). Aucune clause n'autorise à conserver les données ensuite. **Pas d'historique, donc pas de trafic prédictif** construit sur ces flux sans autorisation écrite en plus.
- **Attribution :** « Information fournie par » suivie du **producteur**, c'est-à-dire la DIR, la société d'autoroutes ou la gendarmerie qui a créé l'événement, et non « Bison Futé ». S'y ajoute la **date de dernière mise à jour**, visible par l'utilisateur final (art. 5).
- **Contenu :** l'événement ne doit pas être altéré ni dénaturé : il est « cité et localisé ». Changer de format est permis.
- **Licence B, art. 6, règlement 2015/962 :** les plans de circulation sont pris en compte. Les **déviations officielles géoréférencées remplacent nos itinéraires alternatifs**, sauf si elles sont congestionnées. Les mesures sans déviation sont affichées au moins comme information.
- **Données produites par VoltNav :** si VoltNav produit des données de trafic, comme des signalements d'utilisateurs ou des vitesses agrégées, il doit les publier sur le point d'accès national et remplir une déclaration de conformité (B art. 6, C art. 6).
- **Durée et sanction :** 3 ans, reconduction tacite, droit français (art. 9 et 10). En cas de manquements répétés : médiation du ministère, puis **fermeture de l'accès**.
- **Aucune garantie** de continuité ni d'exactitude (art. 7). Les formats peuvent changer avec un préavis de 90 jours. Le mode dégradé est donc obligatoire, pas optionnel.
- **Interdit :** toute réutilisation qui fait la promotion de la vitesse, de l'alcool, etc. (art. 7).

## 2. Clause par clause

| Article | Licence B (temps réel) | Licence C (sécurité) | Conséquence pour VoltNav |
|---|---|---|---|
| 1. Préambule | Données dynamiques et « données concernant la circulation » du règlement 2015/962. Les données **statiques** restent sous Licence Ouverte. | 7 catégories seulement : chaussée glissante ; animal, personne, obstacle ou débris ; zone d'accident non sécurisée ; travaux courte durée ; visibilité réduite ; contresens ; obstruction non gérée. | Les catégories C sont codées dans `SafetyCategory` (ev/traffic). |
| 2. Définitions | « Information » : données dynamiques et de circulation. « Informations dérivées » : tout ce qu'on en tire, y compris combiné. | Idem, limité aux 7 catégories. | Un bandeau, un temps de parcours corrigé ou un coût d'itinéraire tiré de ces données sont des « Informations dérivées » : mêmes obligations. |
| 3. Objet | Mise à disposition non exclusive. | Idem. | — |
| 4. Documents | Licence plus, si besoin, documents écrits exprès, **dont conditions financières**. | **La licence et ses avenants, à l'exclusion de tout autre document.** | B : gratuité à faire confirmer par écrit. C : pas de place pour un tarif. |
| 5. Droits | Personnels, non exclusifs, monde entier. Durée : statiques sans limite ; dynamiques de la diffusion **à la fin de l'événement ou à un changement d'état**. Reproduire, diffuser, redistribuer, extraire, combiner, intégrer dans un produit. | Mêmes libertés, pour **la durée de l'événement ou de la circonstance**. | Purge à la fin ou au retrait de l'événement (`TrafficPresentation.mayKeep`). Pas d'archive. |
| 5. Redistribution | Les conditions suivent la donnée chez le tiers. | Idem. | Le relais et l'app transmettent les obligations. Les CGU de l'app doivent le dire avant toute diffusion publique. |
| 5. Intégrité | Pas d'altération ni de dénaturation : l'événement est cité et localisé, source et date sont mentionnées. | Idem. | Le bandeau doit dire quoi et où (type, route, distance ou lieu), qui et quand. Le texte d'origine reste accessible. |
| 5. Paternité | « Information fournie par … » + nom du producteur, sans ambiguïté sur les informations dérivées. Pas de caractère officiel ni de caution. Logo et lien « pour en savoir plus » possibles sur un site web. | Idem, plus la phrase « Toute reproduction non autorisée est strictement interdite », isolée et ambiguë (voir §5). | `TrafficPresentation.attribution` : producteur par événement (`TrafficEvent.producer`, lu dans `sourceIdentification`). |
| 5. Horodatage | Date de dernière mise à jour portée à la connaissance de l'utilisateur final. | Elle doit **garantir l'actualité objective et effective**. | Heure toujours affichée. Données trop vieilles masquées (règles de fraîcheur existantes). |
| 6. Engagements | Respect du règlement 2015/962 : plans de circulation, **déviations géoréférencées en substitution de nos alternatives sauf congestion**, mesures sans déviation au moins en information. Si VoltNav produit des données de circulation : publication sur le point d'accès national + déclaration de conformité (art. 3 et 11 du règlement). | Diffusion **avant toute autre info trafic**, au plus grand nombre, **gratuite** même dans un produit payant. Si VoltNav produit des données de sécurité : publication sur le point d'accès national + déclaration (art. 7 et 9 du règlement 886/2013). | Tri sécurité d'abord (`TrafficPresentation.order`). Les déviations officielles entrent dans le moteur d'itinéraires (§4 de TRAFFIC_EVOLUTION.md). Pas de signalement communautaire sans prévoir cette publication. |
| 7. Responsabilité | Données « telles que produites », sans garantie, continuité non garantie. Formats modifiables avec préavis de 90 jours, restant conformes au règlement. Le licencié est seul responsable et ne doit pas induire en erreur. Interdit : promotion de la vitesse, de l'alcool, etc. | Idem, format DATEX II ou compatible. | Mode dégradé obligatoire. Libellés « signalé », jamais « confirmé » sans croisement. Aucun message du type « gagnez du temps en roulant plus vite ». |
| 8. Propriété intellectuelle | Le producteur garantit l'absence de droits de tiers et concède ses droits pour la durée de la licence. | Concédés pour toute la durée des droits. | Rien de bloquant pour Apache 2.0 : les données ne sont pas dans le dépôt. |
| 9. Durée | 3 ans, reconduction tacite. Manquement : mise en conformité, puis médiation du ministère, puis fermeture de l'accès. | 3 ans, reconduction tacite (pas de clause de sanction écrite). | Signer au nom d'Hexoria, avec une alerte de renouvellement à 3 ans. |
| 10. Droit | Droit français. | Idem. | — |
| Annexe (B) | Catégories du règlement 2015/962 : fermetures de routes, voies et ponts ; travaux ; accidents ; limitations dynamiques ; conditions dégradées ; mesures temporaires ; **disponibilité des bornes de recharge** ; volume, vitesse, bouchons, temps de parcours… | — | La disponibilité des bornes en temps réel est dans le périmètre B, si un producteur la publie un jour. |

## 3. Écarts avec la première lecture du coordinateur

Elle est juste sur l'essentiel. Précisions :

1. **B, art. 5 :** le droit s'arrête aussi à un **changement d'état**, pas seulement à la fin de l'événement. Une version remplacée ne doit pas être gardée.
2. **Données statiques :** elles sont exclues de B et relèvent de la Licence Ouverte (référentiels, localisations).
3. **Attribution :** le producteur de chaque événement, pas le point d'accès. Le flux ouvert DIR le donne par enregistrement : DIR Nord, DIR Ouest, Gendarmerie/CORG, APRR… (17/12, 10h24).
4. **B, art. 4 / C, art. 4 :** seule la B peut être complétée par des conditions financières. La C exclut tout autre document.
5. **Obligation de publication :** elle existe dans les deux licences, avec deux règlements différents (2015/962 pour B, 886/2013 pour C).
6. **C, art. 6, « gratuit » :** cela vise la diffusion de l'information de sécurité à l'usager, pas la licence. C'est une contrainte sur le modèle Pro.
7. **Ambiguïté de C :** la phrase « Toute reproduction non autorisée est strictement interdite » contredit en apparence la liberté de reproduire du même article. Elle est à faire préciser (§5).

## 4. Ce que cela change pour les flux déjà utilisés

Le flux ouvert DIR (`publicationsDIR`) est publié sur transport.data.gouv.fr sous **Licence Ouverte 2.0**. On y trouve pourtant les mêmes types d'événements que la licence B couvre sur le flux restreint. Pour éviter toute ambiguïté, VoltNav applique **à toutes les sources** les règles les plus strictes, qui ne coûtent rien :

- producteur et heure affichés ;
- sécurité d'abord ;
- purge à la fin de l'événement ;
- aucun historique.

Cela ne retire rien à l'Alpha 3. Reste à demander au fournisseur quelle licence s'applique au flux ouvert (§5).

## 5. Questions à joindre à celles de Guillaume

Guillaume demande déjà les modalités d'accès, la gratuité, la couverture et la conservation historique. À ajouter :

1. Le flux `publicationsDIR` ouvert reste-t-il sous Licence Ouverte 2.0, ou la licence B s'y applique-t-elle aussi ?
2. Les sociétés d'autoroutes (Sanef : A1, A16, A26, A29) publient-elles leurs événements dans Action B / Action C, et avec quel délai ?
3. Les déviations (`ReroutingManagement`) sont-elles **géoréférencées** dans les flux restreints ? Dans le flux ouvert du 17/12, les 24 déviations ne sont qu'un texte (« Sortie 1 vers D7 fermée… ») et un point.
4. Que signifie « Toute reproduction non autorisée est strictement interdite » dans la licence C, art. 5 ?
5. **Relais mutualisé :** un serveur qui télécharge une fois et redistribue aux téléphones de nos utilisateurs est-il bien de la « redistribution » permise (art. 5) ? Faut-il une licence par serveur, ou par application ?
6. **Mise en cache :** une copie conservée quelques minutes après la fin d'un événement, le temps du prochain rafraîchissement, est-elle tolérée ?
7. **Statistiques agrégées :** produire des statistiques anonymes, comme le nombre de fermetures par mois, sans conserver les événements, est-il compatible avec la durée limitée du droit ?
8. Le **logo** Bison Futé peut-il apparaître dans une application mobile, ou seulement sur un site web (art. 5) ?

## 6. Décisions qui restent à Guillaume

- Signer B et C au nom d'Hexoria, après les réponses du fournisseur.
- Accepter que les alertes de sécurité restent gratuites dans une future version Pro. La licence C l'impose.
- Renoncer à tout signalement communautaire tant que la publication sur le point d'accès national n'est pas prévue.
- Relais : rien n'est déployé, voir `pr11-relais-vps.md` §13.
