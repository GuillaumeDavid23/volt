# Essai réel : reconnexion OBD2 (S26 Ultra + Android-Vlink + e-208)

But : vérifier sur le matériel réel les corrections de `reviews/OBD2_BLUETOOTH_AUDIT.md` et mesurer les délais. Durée : environ 45 min, voiture à l'arrêt (sauf étape 8). Aucun résultat de ce protocole n'est connu à la rédaction.

## Préparation

1. Installer l'APK de test par-dessus la version actuelle (ne pas désinstaller : on vérifie aussi que le boîtier enregistré est conservé).
2. Laisser le boîtier **appairé** dans Android. Ne jamais le désappairer pendant l'essai, sauf étape 9.
3. Labo OBD2 (outils de développement) : journal de diagnostic allumé. Noter l'heure de début.
4. Fermer les autres applications OBD2 (Car Scanner, Torque…).

Pour chaque étape, noter : ce qu'affiche l'écran Véhicule (ligne d'état), le temps jusqu'à « Connecté : valeurs en direct » au chronomètre, et toute fenêtre ou notification inattendue.

## Étapes

| # | Action | Attendu |
|---|---|---|
| 1 | Mise à jour de l'APK puis ouverture, contact mis | Boîtier toujours enregistré ; « Connecté » sans aucune manipulation ; délai noté (cible < 5 s une fois l'application au premier plan) |
| 2 | Couper le contact, application ouverte, attendre 2 min | « Boîtier connecté, la voiture ne répond pas » puis « Voiture éteinte : lecture en pause » après ~1 min |
| 3 | Remettre le contact, application toujours ouverte, puis ouvrir l’écran Véhicule | Reprise à l’ouverture de l’écran Véhicule (VoltNav n’interroge pas une voiture endormie sans déclencheur, pour la batterie 12 V) ; sinon toucher **Reconnecter le boîtier** et le noter |
| 4 | Contact coupé 10 min (boîtier qui s'endort), application fermée par balayage, puis contact et ouverture de l'application | Reconnexion automatique à l'ouverture ; délai noté |
| 5 | Répéter 5 fois : application en arrière-plan 30 s puis premier plan, contact mis | Jamais de blocage ; jamais besoin de désappairer |
| 6 | Bluetooth du téléphone éteint 20 s puis rallumé | « Bluetooth désactivé », puis reconnexion seule au rallumage ; délai noté |
| 7 | Débrancher le boîtier 30 s puis le rebrancher (contact mis) | « Boîtier injoignable, nouvel essai dans N s », puis reconnexion seule (2, 5, 10, 20, 30 s) |
| 8 | Android Auto branché, navigation lancée, court trajet avec un arrêt contact coupé de 2 min | Guidage jamais interrompu ; niveau marqué « estimé » pendant la coupure ; lecture reprise dès qu'on roule à nouveau |
| 9 | (facultatif, à la fin) Options du boîtier → Oublier ce boîtier, puis Changer de boîtier | L'appairage Android reste présent ; l'assistant le propose en premier |

## Si le problème réapparaît

1. Ne pas désappairer tout de suite : toucher d'abord **Reconnecter le boîtier** et noter le résultat et la ligne d'état.
2. Exporter le journal depuis le labo et le déposer dans le projet.
3. Essai croisé utile pour départager boîtier et téléphone : ouvrir Car Scanner sur le même boîtier, puis, si possible, un autre téléphone Android.

## Ce que le journal permet de trancher

- `connection attempt #n failed after X ms cause=…` : cause et durée de chaque échec (refus, délai, boîtier injoignable).
- `rfcomm connect (secure|insecure socket)` : mode de chaque tentative et celui qui réussit (hypothèse H3).
- `open … N link(s) open` : doit toujours valoir 0 avant une ouverture ; une valeur ≥ 1 signale une liaison orpheline.
- `system: adapter Bluetooth link up/down`, `adapter pairing a -> b` : événements Android du boîtier.
