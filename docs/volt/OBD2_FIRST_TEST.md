# Premier essai OBD2 : Vgate iCar Pro BLE sur la e-208, véhicule à l'arrêt

> Protocole du tout premier essai, gardé pour référence. Pour la 6.1, suivre la partie B de l'essai physique regroupé (`ESSAI_PHYSIQUE_6.1.md`) : le boîtier y est déjà appairé.

But : lire le vrai pourcentage de batterie de la voiture et le comparer au tableau de bord. Durée : 20 à 30 minutes. Rien ici ne demande de rouler.

## Sécurité

- Voiture garée, levier sur P, frein de stationnement serré. On manipule le téléphone à l'arrêt seulement.
- VoltNav n'envoie que des lectures (service `0x22`) et des commandes internes au boîtier. Il n'écrit rien dans la voiture et n'efface aucun défaut : le code refuse ces commandes avant envoi.
- Si un voyant ou un message d'alerte apparaît au tableau de bord pendant l'essai : débrancher le boîtier tout de suite, noter l'heure et le message, exporter le journal.
- Débrancher le boîtier à la fin : laissé branché voiture éteinte, il peut tirer sur la batterie 12 V.

## Avant de partir (5 min, au calme)

1. Installer l'APK de la PR (artefact `VoltNav-…-google-debug.apk` de la CI). Il s'installe par-dessus la version actuelle.
2. Ouvrir VoltNav > Réglages > Véhicule électrique > **Laboratoire OBD2 (expérimental)** (sur l'APK unifié : Réglages > Adaptateur OBD2 > carte Laboratoire OBD2).
3. Essai à blanc avec le simulateur : activer « Boîtier et voiture simulés ». En quelques secondes, l'état passe à « Connecté au véhicule », les valeurs apparaissent avec la mention **SIM** et les échanges bruts défilent. Essayer le scénario « Voiture en veille » (l'état passe en veille, la dernière valeur reste avec son âge), puis revenir à « Voiture allumée ». **Désactiver le simulateur** avant de passer à la voiture.

## Dans la voiture

| # | Action | Ce qu'on doit voir |
|---|---|---|
| 1 | Voiture éteinte, brancher le Vgate sur la prise OBD (sous la planche de bord côté conducteur ; voir le manuel si besoin) | Le voyant du boîtier s'allume |
| 2 | Mettre la voiture en READY (pied sur le frein, bouton de démarrage), rester sur P | Le tableau de bord affiche le % de batterie |
| 3 | Téléphone : Bluetooth activé. **Ne pas appairer** le Vgate dans les réglages Android : c'est un appareil BLE, VoltNav le trouve lui-même | |
| 4 | Laboratoire OBD2 > Profil : remplacer « Choisir votre véhicule… » par **Peugeot e-208 50 kWh 136 ch (2019-2023)** (aucun profil n'est choisi d'office) | Section navigation : « Niveau OBD2 non validé », la navigation n'utilise pas encore la mesure |
| 5 | « Rechercher les boîtiers Bluetooth », accepter les autorisations Bluetooth | Le Vgate apparaît en tête avec ★ (nom probable « IOS-Vlink », « Android-Vlink » ou « V-LINK ») |
| 6 | Toucher le Vgate | « Connexion à l'adaptateur… » puis « Connecté au véhicule » en 5 à 20 s. Ligne « Boîtier : ELM327 v… · 12 V : ~14 V » (le 12 V est rechargé en READY) |
| 7 | Lire « SoC affiché » et le % du tableau de bord | Noter les deux. Attendu : écart d'au plus 1 point |
| 7b | Si l'écart est ≤ 1 point : « Utiliser ce niveau de batterie pour la navigation » | Question « le tableau de bord affiche-t-il la même valeur ? » → « Oui, même valeur », puis « Niveau OBD2 validé par vous… le … ». Écran Véhicule : source « OBD2 mesuré », âge en secondes. Sinon : ne pas approuver, noter l'écart |
| 8 | Noter aussi SoH, Tension pack, Courant pack, Temp. batterie, Énergie restante, Capacité utile | Valeurs marquées « 1 source » : elles servent à valider, pas encore à naviguer |
| 9 | Allumer le chauffage ou la clim à fond, attendre 30 s, « Lire maintenant » | Le courant doit changer nettement. Noter son signe : c'est la décharge |
| 10 | Éteindre la voiture (sortir du READY), attendre 2 min | État « véhicule en veille », puis vers 1 min « Interrogations arrêtées : voiture muette » ; la dernière valeur reste affichée avec son âge ; dans le journal, plus aucune commande après `polling stopped` |
| 11 | Remettre en READY, puis « Lire maintenant » (à l'arrêt, rien ne relance les interrogations tout seul : c'est voulu) | Retour à « Connecté au véhicule » en quelques secondes, valeurs relues |
| 11b | Couper le Bluetooth du téléphone 10 s, le rallumer | « Liaison perdue » puis reconnexion seule en moins de 60 s, compteur « reconnexions » +1 |
| 11c | « Ne plus utiliser le niveau OBD2 pour la navigation », puis « Saisir le niveau affiché au tableau de bord » | Écran Véhicule : « ✎ NN % », source saisie manuelle. Revalider : l'OBD2 reprend la main. Au retour avec un autre niveau de batterie, « Ajouter une comparaison avec le tableau de bord » |
| 12 | « Exporter le journal de diagnostic complet » et « Exporter les relevés horodatés (CSV) », les envoyer (mail à soi-même, Drive) | `voltnav-obd-diag-AAAA-MM-JJ.tsv` (heure UTC, commande, réponse brute, décodage ou erreur, sans adresse Bluetooth complète) ; `voltnav-obd-AAAA-MM-JJ.csv` lisible dans un tableur |
| 13 | Éteindre la voiture, débrancher le Vgate | |

Si le temps le permet, un second relevé du SoC après un trajet (autre niveau de batterie) renforce la validation : `OBD2.md` demande trois niveaux avant de marquer le SoC « validé sur la voiture ».

## Relevés à me renvoyer

| Élément | Valeur |
|---|---|
| Nom du boîtier affiché | |
| Version ELM affichée | |
| Délai jusqu'à « Connecté » | |
| SoC tableau de bord / SoC lu | / |
| SoH, tension, température, énergie, capacité | |
| Courant avant / après chauffage (avec signe) | / |
| Passage en veille et réveil : OK ? | |
| Alerte au tableau de bord : oui / non | |
| Approbation faite : oui / non | |
| Reconnexion après coupure du Bluetooth : OK ? | |
| Journal et CSV exportés | joints |

## Si ça ne marche pas

| Symptôme | Piste |
|---|---|
| Le Vgate n'apparaît pas dans la recherche | Débrancher et rebrancher le boîtier ; vérifier que le Bluetooth et, sur Android 11 ou moins, la localisation sont actifs ; relancer la recherche. Le Vgate se met en veille s'il ne voit pas d'activité sur la prise |
| « No serial-like GATT service » ou « No GATT channel answered ATI » dans le journal | Les UUID du boîtier ne sont pas ceux attendus : exporter le journal, la ligne `GATT:` liste ce que le boîtier expose et suffit à corriger |
| Connecté mais « véhicule en veille » alors que la voiture est en READY | Vérifier le READY. Sur les e-208 de 2020-2021, le CAN diagnostic était parfois câblé sur d'autres broches de la prise, corrigé par une mise à jour en concession : noter la date de fabrication |
| `?` en réponse à `ATFCSM1` ou `ATFCSD…` dans les échanges bruts | Ce clone ne connaît pas la commande : exporter le journal, il faudra une autre méthode de contrôle de flux |
| `NRC=0x31` sur `22D410` | La BMS refuse cet identifiant : exporter le journal |
| Déconnexions répétées | Rapprocher le téléphone, noter le compteur « reconnexions » |

## Ce que cet essai validera ou non

- Validé si tout va bien : le transport BLE avec ce boîtier, l'initialisation, la lecture du SoC sur **cette** voiture à **ce** niveau de batterie, la détection de veille.
- Pas encore validé : le SoC à d'autres niveaux, les valeurs « 1 source », le signe du courant, la tenue en roulant, Android Auto, la profondeur de l'intégration au calcul d'itinéraire.
- Après l'essai, je mettrai à jour `OBD2.md`, `ROADMAP.md` et les niveaux de confiance d'après tes relevés, et seulement d'après eux.
