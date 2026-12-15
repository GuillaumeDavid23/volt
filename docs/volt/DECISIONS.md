# Décisions techniques et limites connues

## Décisions

| Date | Décision | Raison |
|---|---|---|
| 15/12/2026 | Branche `main` pour Volt, `master` suit upstream sans modification | Fusions upstream simples, historique lisible |
| 15/12/2026 | id `fr.hexoria.volt`, nom « Volt » | Installation à côté d'Organic Maps ; noms de packages Java inchangés pour limiter les conflits |
| 15/12/2026 | Nouveau module `android/libs/ev` en Kotlin sans API Android | Tests JVM rapides, code isolé d'upstream |
| 15/12/2026 | OBD en Bluetooth Classic SPP d'abord | Pas de GATT propre à chaque fabricant ; cohabite avec Android Auto USB |
| 15/12/2026 | Liste blanche des commandes OBD (services 01, 09, 22 + AT locales) | Aucune écriture ni action possible sur les calculateurs, même par erreur |
| 15/12/2026 | Interrogation toutes les 10 s, BMS seulement | Alertes tableau de bord observées sur d'autres Stellantis sous trafic OBD soutenu |
| 15/12/2026 | Seuls SoC et tension exposés ; autres PID lus en interne après validation | Une seule source pour SoH, énergie, température, courant |
| 15/12/2026 | Donnée « fraîche » = moins de 2 min | Au-delà, l'affichage marque l'incertitude et coupe les estimations |
| 15/12/2026 | Planificateur Dijkstra (arrêt, SoC entier) | Optimise le temps total, explore « charger plus et sauter une borne », reste explicable |
| 15/12/2026 | IRVE statique (Licence Ouverte 2.0) pour la V1 des bornes | Gratuit, hors ligne, complet en France, sans clé |
| 15/12/2026 | Courbe DC prudente (test Fastned) | Le modèle donne 34 min pour 10→80 % contre 28 annoncées : préférer arriver avec de la marge |

## Limites connues

- **Rien n'a été testé sur la voiture ni sur un adaptateur réel.** Le transport Bluetooth, les PID et l'affichage Android Auto sont vérifiés par des tests unitaires et la compilation seulement.
- Batterie lisible uniquement voiture allumée (READY). Pendant une recharge voiture éteinte, Volt n'a pas de données.
- Le planificateur n'est pas relié au calcul d'itinéraire : aucune borne n'est encore insérée automatiquement dans un trajet.
- Pas encore de source de bornes (IRVE) intégrée.
- Le modèle énergétique ignore encore la météo, le dénivelé réel de l'itinéraire et les limitations de vitesse : il utilise la vitesse moyenne du trajet restant.
- L'apprentissage (`learn`) existe mais rien ne l'appelle encore ni ne persiste le facteur.
- Pas d'indicateur batterie sur l'écran carte du téléphone (seulement dans Réglages > Véhicule électrique et Android Auto).
- Adresses de support et liens « noter l'app » renvoient encore vers Organic Maps.
- Nom du fichier APK : `OrganicMaps-<version>-google-debug.apk`.
- Fork GitHub pas encore créé : `gh` n'est pas authentifié sur ce poste.
