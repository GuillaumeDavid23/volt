# Protocole de comparaison des voix (S26 Ultra)

Objectif : choisir la voix recommandée par VoltNav à partir de mesures faites sur le téléphone et en voiture, pas sur PC. Rien de ce protocole n'a encore été mené (16/12/2026). Chaque résultat doit dire où il a été obtenu (à l'arrêt, en roulant, Android Auto) et ne jamais être présenté comme mesuré s'il est estimé.

## Voix comparées

| # | Moteur (app installée à part) | Voix | Licence pour VoltNav |
|---|---|---|---|
| 1 | Marmalade (F-Droid, `app.marmalade.tts`) | Pocket TTS, voix française | Aucune (app tierce) |
| 2 | SherpaTTS (F-Droid, `org.woheller69.ttsengine`) | Piper fr_FR siwis medium | Aucune (app tierce) |
| 3 | SherpaTTS | Piper fr_FR upmc medium | Aucune (app tierce) |
| 4 | HayaiTTS (GitHub) | Piper puis Kokoro, si le français est proposé | Aucune (app tierce) |
| 5 | Samsung TTS | Meilleure voix française téléchargée | Aucune |
| 6 | Speech Services by Google | Meilleure voix française hors ligne | Aucune |

Une voix marquée « réseau » dans VoltNav n'est pas utilisée en navigation : ne la retenir que pour comparaison, en le notant.

## Préparation

1. APK de test unifié installé, « Voix de navigation » activée dans Paramètres › Voix.
2. Toutes les voix ci-dessus téléchargées ; vérifier dans le Laboratoire vocal qu'elles sont marquées « hors ligne ».
3. Téléphone chargé à plus de 80 %, luminosité fixe, Spotify installé, un casque ou l'autoradio Bluetooth appairé.
4. Optionnel (ADB) : `adb shell dumpsys meminfo <paquet du moteur>` et `adb shell dumpsys batterystats --reset` avant chaque série.

## Étape 1 : banc à l'arrêt (Laboratoire vocal)

Pour chaque voix : lancer le banc complet du Laboratoire (phrases de navigation, noms des Hauts-de-France, annonces VE), deux fois, l'une juste après le démarrage du téléphone (démarrage à froid), puis exporter le CSV.

Relever : premier son P50 et P95, durée totale P50 et P95, échecs et délais dépassés, démarrage à froid du moteur. Seuils indicatifs pour une voix de navigation : premier son P95 sous 800 ms, aucun échec sur 30 phrases.

## Étape 1 bis : scénario de navigation (Laboratoire vocal)

Pour chaque voix retenue (réglée dans Voix de navigation, interrupteur allumé), puis voix expérimentale éteinte : « Lancer le scénario de navigation », sans musique puis avec Spotify. Vérifier à l'oreille, étape par étape, l'attendu affiché (▶) : aucun chevauchement, l'alerte VE coupée par « Tournez à droite » puis redite une fois, l'aperçu coupé au recalcul et jamais redit, la musique baissée puis remontée, l'information batterie non dite avec la musique. Faire une capture du journal.

Latence acoustique (le journal ne donne que les temps signalés par Android) : filmer l'écran et écouter le son avec un second téléphone (ralenti 240 i/s si possible), et compter les images entre l'apparition d'une ligne `Play` et le début du son. Noter les deux valeurs séparément : « logiciel » (journal, bilan de trajet) et « acoustique » (vidéo).

## Étape 2 : écoute à l'aveugle (à l'arrêt, puis moteur tournant)

Kit : `voltnav-voice/ecoute-aveugle` (la clé est à part, ne pas l'ouvrir avant la fin). Une deuxième personne lance les échantillons si possible. Noter chaque voix de 1 à 5 sur la grille ci-dessous, sans savoir laquelle c'est.

## Étape 3 : trajet réel

Même trajet d'au moins 20 minutes (ville, rocade, rond-points, nom de commune picard), une voix par trajet, interrupteur « Voix de navigation » allumé.

À vérifier pendant le trajet, en sécurité (passager ou notes vocales à l'arrêt) :

- chaque consigne arrive avant la manœuvre, aucune consigne en double, aucune consigne ancienne après un recalcul (faire exprès de rater une sortie) ;
- Spotify baisse pendant la consigne puis reprend ;
- un appel entrant coupe la consigne et rien n'est dit pendant l'appel ;
- mode avion : la voix continue (sinon la voix n'est pas hors ligne) ;
- Android Auto : la consigne sort sur l'autoradio, la musique baisse et reprend.

À la fin : relever le bilan de trajet affiché dans Paramètres › Voix › Voix de navigation (consignes dites par la voix choisie, replis sur la voix système, annulées, délais dépassés).

## Grille de notation (une ligne par voix)

| Critère | Poids | Note 1 à 5 | Comment noter |
|---|---|---|---|
| Naturel et agrément | 20 % | | Écoute à l'aveugle |
| Prononciation française, noms de lieux | 20 % | | Nombre de noms des Hauts-de-France mal dits sur la liste du banc |
| Intelligibilité en roulant (bruit, musique baissée) | 25 % | | Consignes comprises du premier coup sur le trajet |
| Latence | 15 % | | P95 du premier son (étape 1) et consignes en retard (étape 3) |
| Stabilité | 15 % | | Échecs, replis, délais dépassés (CSV et bilan de trajet) |
| Ressources | 5 % | | RAM, batterie, chauffe (ADB, si mesuré) |

Score = somme des notes pondérées. Une voix qui a eu une consigne obsolète, un doublon, ou qui parle pendant un appel est écartée quel que soit son score.

## Ce qu'il faut renvoyer

Les CSV du Laboratoire, la grille remplie, les bilans de trajet (captures), et pour chaque anomalie : heure, voix, ce qui a été dit et ce qui était attendu. Ces éléments sont reportés dans `VOICE_REVIEW_REPORT.md` avec le niveau de preuve « Téléphone », « Android Auto » ou « Véhicule ».
