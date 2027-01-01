# Réglages de VoltNav

État au 01/01/2027. Demande : comprendre en un instant à quoi sert chaque catégorie, même pour un enfant, et n'y trouver que l'essentiel. Vu en images simulées et sur émulateur ; rien n'est vu sur téléphone.

## L'arbre

| Entrée | Ce qu'on y trouve |
|---|---|
| Ma voiture | véhicules, batterie et autonomie, connexion OBD2, voiture sur la carte |
| La route | routes à éviter, zones à éviter, recharges (voiture qui se branche seulement) |
| Voix et alertes | la voix, les alertes |
| La carte | jour ou nuit, couleurs, bâtiments en 3D, textes plus gros, téléchargement |
| Confidentialité | ce qui est envoyé, ce qui reste, effacer ses données |
| Aide et mises à jour | mises à jour, profil, testeurs, rapports de plantage, à propos |
| Réglages avancés | pendant la conduite, détails de la carte, téléchargements, téléphone, essais et dépannage |

Fichier : `android/app/src/main/res/xml/prefs_main.xml`, lignes branchées par `VoltSettings` et `SettingsPrefsFragment`. Textes : `volt_settings_strings.xml`.

Les alertes (`volt_prefs_alerts.xml`) montrent un interrupteur par sorte d'alerte. « Choisir en détail » laisse sa place aux détails et à l'origine des informations.

## Ajouter un réglage

1. Peut-on choisir à la place du conducteur ? Alors pas de réglage.
2. Il va dans « Réglages avancés », sauf si la plupart des conducteurs en ont besoin.
3. Un nom de tous les jours, sans sigle, et une courte phrase au plus. Ce qui est envoyé, estimé ou incomplet reste dit.
4. Sept lignes au plus par écran (`SettingsTreeTest.everyScreenStaysShort`).
5. Jamais deux lignes qui mènent au même écran.

## Ce qui ne doit pas bouger

- Les clés des réglages : un changement de place ne perd pas le choix du conducteur.
- Les clés d'Organic Maps lues par `SettingsPrefsFragment` : les cacher (`app:isPreferenceVisible="false"`), ne pas les retirer, sinon l'écran plante.
- « Réglages, Confidentialité » et les noms « Météo en ligne », « Services de localisation de Google Play », « Supprimer mes données », « Partager les rapports de plantage » sont cités par la politique de confidentialité en ligne.

Lignes retirées : « Dates des données » (elles sont dans Mises à jour) et « Prix de l'énergie » (même écran que Mes véhicules). Le choix des images de notes en données mobiles est caché.

L'iPhone n'est pas changé.
