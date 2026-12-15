# Checklist de validation sur téléphone et Android Auto

APK : artefact `volt-google-debug-arm64` de la CI de la PR. Rien de cette liste n'a encore été fait : cocher seulement ce qui a été vu sur l'appareil, et noter le modèle, la version d'Android et la date.

Préparation : activer le simulateur de batterie (écran « Véhicule électrique ») pour les cas batterie, en sachant que tout y est marqué « [SIMULATION] ». Pour les cas « mesuré », il faut l'adaptateur OBD2 branché.

## 1. Marqueur de position

- [ ] Paramètres > Apparence de navigation : l'aperçu change instantanément de style, de couleur et de halo ; le choix survit à un redémarrage de l'app.
- [ ] Voiture, 9 couleurs, carte de jour : chaque couleur visible sur fond clair et sur la ligne d'itinéraire, contour sombre net (blanc, jaune, vert en priorité).
- [ ] Même chose carte de nuit (navigation de nuit ou `?dark`) : noir et gris en priorité, contour clair visible.
- [ ] Avec et sans halo, de jour et de nuit : le halo ne masque pas le contour, il ne déborde pas sous le panneau du bas.
- [ ] Flèche classique : mêmes vérifications rapides.
- [ ] Changer de couleur pendant une navigation : pas de clignotement, pas de saut du marqueur, pas de ralentissement.
- [ ] Rotation : en roulant, l'avant de la voiture suit le cap (virages, ronds-points, demi-tour), en 2D et en perspective, carte orientée nord et carte orientée cap.
- [ ] Ancrage : la voiture reste sur la route et ne « glisse » pas quand on zoome ou dézoome (zoom mini, moyen, maxi).
- [ ] Taille : lisible en perspective et en 2D, pas disproportionnée au zoom maxi.
- [ ] Position périmée (tunnel, mode avion ou GPS coupé) : carrosserie grisée, plus de halo ; retour normal au retour du GPS.
- [ ] Recréation du moteur : passer l'app en arrière-plan 5 min, tourner l'écran, basculer jour/nuit, activer « Ne pas conserver les activités » : la voiture et sa couleur restent.

## 2. Batterie à l'arrivée (phone)

- [ ] Trajet court, batterie haute : « NN % à l'arrivée (estimation) », fond vert.
- [ ] Arrivée sous 15 % : texte « faible », fond et icône ambre.
- [ ] Trajet trop long sans arrêt (refuser les arrêts proposés ou partir avec 10 %) : ligne rouge « Autonomie insuffisante : il manque N % (estimation) », N cohérent avec la distance.
- [ ] Trajet avec arrêts de recharge ajoutés par Volt : « Recharge prévue sur le trajet », aucun pourcentage ; après le dernier arrêt franchi, le pourcentage réapparaît.
- [ ] Étape ajoutée à la main : traitée comme une étape normale (pourcentage vers la destination).
- [ ] Simulation : préfixe « [SIMULATION] » sur toutes les variantes.
- [ ] Voiture à l'arrêt, adaptateur débranché : la ligne disparaît au plus tard 2 min 15 s après la dernière lecture, sans bouger.
- [ ] Toucher la ligne ouvre l'écran « Véhicule électrique ».

## 3. Panneaux de navigation et commandes

- [ ] Portrait, téléphone 6" : carte de manœuvre, rue, vitesse/limite, panneau du bas, catégories, zoom, recentrage : rien ne se chevauche.
- [ ] Paysage téléphone : catégories en ligne à droite du bouton de recherche, sans recouvrir la carte de manœuvre ni le panneau du bas.
- [ ] Paysage tablette (hauteur ≥ 400 dp) : catégories en colonne, sans chevauchement.
- [ ] Petit écran (≤ 5", ou affichage « Grand » dans les réglages Android).
- [ ] Taille de police 1,3× puis maximale : chiffres arrivée/durée/distance lisibles et non tronqués ; ligne batterie sur deux lignes sans coupure.
- [ ] Encoche / caméra perforée et navigation gestuelle : aucun élément sous l'encoche ni sous la barre de gestes.
- [ ] Mode sombre et clair de l'app.
- [ ] Langue arabe ou hébreu (RTL) : ordre des colonnes et des boutons cohérent.
- [ ] Route sans nom : l'instruction (« Tournez à droite ») s'affiche à la place de la rue.
- [ ] TalkBack : la carte de manœuvre lit « Tournez à droite, dans 300 m » ; les catégories annoncent leur nom et « sélectionné ».
- [ ] Catégorie bornes : résultats de bornes OSM le long du trajet (vérifier qu'il s'agit de bornes voiture, noter si des bornes vélo apparaissent) ; second appui pour effacer.
- [ ] Parking et restauration : idem.

## 4. Android Auto (DHU puis voiture)

- [ ] Carte : voiture, couleur choisie, contour visible de jour et de nuit.
- [ ] Barre d'actions : « 62 % → 18 % », « → ⚠ 8 % », « → ⚠ −12 % », « → ⚡ » selon le cas ; « SIM » en simulation.
- [ ] À l'arrêt sans données : « 62 % ? » sans flèche dans les 2 min 30 s.
- [ ] Prise de main du téléphone pendant la navigation, puis retour à Android Auto : pas de plantage, la batterie se remet à jour.
- [ ] Carte nocturne lisible sur l'écran de la voiture (reflets, luminosité basse).

## 5. Performance

- [ ] Navigation de 30 min : pas d'échauffement inhabituel, fluidité de la carte comparable à la flèche classique.
- [ ] Changement de couleur répété dans les paramètres : pas de fuite visible (mémoire stable dans « Options pour les développeurs > Processus en cours »).

## 6. Passe de finitions visuelles

- [ ] Voiture : nouvelle silhouette crossover, phares blancs à l'avant et feu rouge à l'arrière visibles en perspective ; 9 couleurs ; changement de couleur sans plantage (la texture est rechargée).
- [ ] Halo discret, contour fin ; voiture plus petite en vue d'ensemble (zoom ville) et normale en navigation.
- [ ] Carte de nuit (navigation et consultation) : plus de teintes brunes ou orange, routes ardoise, fonds marine ; carte de jour cohérente.
- [ ] Compteur la nuit : fond ardoise, chiffres clairs ; dépassement en ambre puis rouge ; panneau de limitation inchangé (blanc, couronne rouge).
- [ ] Instruction écrite sous la distance en portrait ; absente en paysage de téléphone ; pas de doublon quand la route n'a pas de nom.
- [ ] Nouveaux pictogrammes : gauche, droite, légère, serrée, demi-tour, sortie d'autoroute, arrivée ; aussi dans la notification de navigation.
- [ ] Bordures des panneaux et boutons fines mais visibles de jour et de nuit.
- [ ] Raccourci bornes en vert.
- [ ] Bulles de durée des itinéraires alternatifs : lisibles de jour et de nuit, la bulle de l'itinéraire choisi en bleu ; toucher une bulle change d'itinéraire.
- [ ] Plus de FPS ni de V.Scale à l'écran ; `?debug-info` les fait réapparaître.
- [ ] Petit écran ou affichage « Grand » : carte de manœuvre et compteur ne se chevauchent pas avec une distance longue.
