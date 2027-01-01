# Fiche Google Play de VoltNav : brouillon

Écrit le 25/12/2026. **Brouillon à relire par Guillaume. Rien n'est envoyé à Google.** Complète
[PLAY_INTERNAL_TEST_PREP.md](PLAY_INTERNAL_TEST_PREP.md).

Le test interne n'attend pas cette fiche : Google accepte un premier bundle avant la fin de la configuration et montre un
nom provisoire ([Tests](https://support.google.com/googleplay/android-developer/answer/9845334?hl=en)). La fiche devient
nécessaire pour ouvrir plus largement.

## 1. Textes proposés

**Nom** (30 caractères au plus)

```text
VoltNav
```

**Description courte** (80 au plus)

```text
GPS hors connexion qui prévoit l’énergie de votre trajet et ses recharges.
```

**Description complète** (4 000 au plus)

```text
VoltNav est une application de navigation pour la voiture. Elle fonctionne sans réseau une fois vos cartes téléchargées, et elle tient compte de votre véhicule : batterie ou réservoir, consommation, arrêts à prévoir.

AVANT DE PARTIR
• Choisissez votre véhicule : électrique, essence, diesel ou hybride.
• Indiquez votre niveau de batterie ou de carburant.
• VoltNav calcule l’itinéraire et estime ce qu’il vous restera à l’arrivée.
• En électrique, si la batterie ne suffit pas, l’application propose des arrêts de recharge avec une prise compatible. Vous pouvez les changer ou les retirer.

PENDANT LE TRAJET
• Guidage vocal étape par étape.
• Heure d’arrivée, distance restante et niveau estimé à l’arrivée.
• Alerte si la destination ne semble plus atteignable avec l’énergie restante.

SANS RÉSEAU
• Cartes à télécharger par région, directement sur le téléphone.
• Recherche, calcul d’itinéraire et guidage fonctionnent ensuite hors connexion.
• Un téléchargement interrompu reprend où il s’était arrêté.

VOS DONNÉES
• Aucun compte n’est nécessaire pour naviguer.
• Pas de publicité.
• Le partage de mesures est facultatif et éteint au départ. Vous choisissez chaque type de mesure et pouvez tout arrêter ou effacer.

BON À SAVOIR
• Les niveaux à l’arrivée et les durées de recharge sont des estimations. Ils dépendent de la météo, de la vitesse, du relief et de l’état du véhicule. Gardez toujours une marge.
• L’existence, l’accès et la disponibilité d’une borne peuvent changer. Vérifiez sur place.
• Respectez toujours la signalisation et réglez l’application à l’arrêt.
• La météo, les mises à jour et le téléchargement des cartes demandent une connexion.

VoltNav est développée en France par Hexoria. Les cartes utilisent les données des contributeurs d’OpenStreetMap. L’application est fondée sur le logiciel libre Organic Maps ; elle n’est ni éditée ni approuvée par ce projet.

Une question ou un problème : contact@hexoria.fr
```

**Autres champs**

| Champ | Proposition |
|---|---|
| Catégorie | Cartes et navigation |
| Langue par défaut | Français (France) |
| E-mail public | contact@hexoria.fr |
| Site | https://volt.hexoria.fr |
| Politique de confidentialité | https://volt.hexoria.fr/confidentialite |
| Prix, publicité, achats | Gratuite, sans publicité, sans achat |

**Nouveautés de la première version de test** (500 au plus)

```text
Première version de VoltNav pour ses testeurs.

À essayer :
• Choisissez votre véhicule et préparez un trajet : VoltNav estime ce qu’il vous restera à l’arrivée.
• Téléchargez les cartes autour de vous, puis cherchez une adresse en mode avion.
• Cherchez la borne ou la station la plus proche.

Un défaut, une idée ? Réglages, Programme de testeurs, Signaler un problème.

VoltNav est en test : gardez une marge d’énergie et suivez toujours la signalisation.
```

## 2. Ce que le texte ne dit pas, et pourquoi

À ajouter seulement quand la preuve existe.

| Sujet | Pourquoi il est absent |
|---|---|
| Android Auto | Jamais vu dans la 6.1, ni sur simulateur ni en voiture |
| Trafic, travaux, routes fermées | Réservé aux invités, éteint par défaut, sans effet sur l'itinéraire |
| Prix des carburants, recherche détaillée des lieux | Réservés aux invités aujourd'hui : un visiteur de la fiche ne les aurait pas |
| Prix des bornes et disponibilité en direct | Couverture partielle |
| Boîtier OBD2 | Un seul boîtier et une seule voiture réellement essayés, avec l'Alpha 5 |
| Alertes de radars | Absentes des cartes en service, régénération prévue |
| Voix naturelle | Éteinte |
| Cartes hors de France | Non publiées |

## 3. Phrases à prouver avant l'envoi

| Phrase | État au 25/12 |
|---|---|
| Hors connexion, arrêts de recharge, alerte d'énergie, reprise d'un téléchargement | Vus sur émulateur, pas sur le S26 |
| Reprise même quand le téléphone est plein | Corrigée (PR 185), à revoir sur émulateur |
| Véhicule hybride | Tests automatiques seulement : le voir à l'écran, sinon retirer le mot |
| Essence et diesel | Vus sur émulateur, aucun vrai véhicule |
| « Partage éteint au départ », rien d'envoyé sans accord | Tests et émulateur ; capture réseau à faire |
| Recherche hors connexion | La recherche des cartes marche pour tous ; la recherche détaillée est réservée aux invités |

## 4. Images à fournir

Règles : [éléments visuels](https://support.google.com/googleplay/android-developer/answer/9866151?hl=en) et
[métadonnées](https://support.google.com/googleplay/android-developer/answer/9898842?hl=en).

| Image | Format |
|---|---|
| Icône | PNG 32 bits, 512 × 512, 1 Mo au plus |
| Image de présentation | JPEG ou PNG sans transparence, 1 024 × 500 |
| Captures de téléphone | 2 à 8, PNG ou JPEG, 8 Mo au plus, côtés de 320 à 3 840 px, le grand au plus 2,3 fois le petit |

Une capture du S26 Ultra en 1 440 × 3 120 convient (rapport 2,17).

**Icône et image de présentation : faites**, en attente de l'avis de Guillaume. `android/app/ic_launcher-playstore.png`
(carré plein, 32 bits) et `docs/volt/play/feature-1024x500.png` (sans transparence) viennent de `icon.svg` et
`feature.html`, par `node docs/volt/play/render.cjs`. L'image de présentation est un dessin : ni écran de l'application, ni
chiffre, ni lieu.

**Captures à prendre, dans cet ordre**, avec le `googlePlaytest` de la version finale :

| N° | Écran | Ce qu'on doit voir |
|---|---|---|
| 1 | Trajet préparé, voiture électrique | Itinéraire entier, durée, niveau estimé à l'arrivée |
| 2 | Arrêts de recharge du même trajet | Au moins un arrêt, puissance et durée |
| 3 | Guidage de jour | Prochaine manœuvre, heure d'arrivée, niveau à l'arrivée |
| 4 | Guidage de nuit | Même écran, thème sombre |
| 5 | Recherche en mode avion | Icône d'avion visible, résultats pertinents |
| 6 | Cartes autour de vous | Régions, taille, progression commune |
| 7 | Choix du véhicule | Électrique et essence ou diesel dans la liste |
| 8 | Partages du programme de testeurs | Les cinq partages éteints |

La capture 8 ne vaut que pour la version de test : le programme n'existe pas dans la version de production. La remplacer
alors par une station-service ou les réglages.

**Règles de prise de vue**

- Téléphone en français, thème Clarté sauf la 4, taille de texte normale.
- Barre d'état propre : pas de notification ni de nom d'opérateur ; batterie et réseau pleins, sauf la 5 en mode avion.
- Trajet inventé entre deux lieux publics. Jamais un vrai trajet, un domicile, un lieu de travail, un nom ou un pseudo réel.
- Écran réel, sans retouche du contenu. Aucune donnée simulée ou de démonstration présentée comme mesurée.
- Pas de « meilleur », de classement, de prix, ni de marque d'un autre service mise en avant.
- Vérifier chaque chiffre visible : une capture fausse est un défaut, pas une image à garder.

## 5. À décider par Guillaume

1. Valider ou corriger les textes du § 1.
2. Garder « VoltNav » seul, ou un nom plus parlant dans la limite de 30 caractères, par exemple « VoltNav : GPS hors connexion ».
3. Valider l'icône et l'image de présentation.
