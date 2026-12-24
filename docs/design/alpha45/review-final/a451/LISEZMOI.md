# Finition Alpha 4.5.1 : captures avant / après

- **Avant** : code be8d2328 (Alpha 4.5 consolidée), mêmes scènes de test.
- **Après** : code f1b90fe8 (4 chantiers fusionnés + nettoyage).
- Origine : **Robolectric uniquement** (vraies vues Android de l'app nourries de données de test). Ni maquette, ni rendu HTML, ni capture fabriquée. Le rendu de la carte (C++) n'apparaît pas : fond uni.
- Les captures de `../robolectric/` restent celles de 7f0a2b4f (état antérieur, conservé pour la comparaison historique).

| Dossier | Contenu |
|---|---|
| `planches/<zone>-avant-apres-NN.png` | 47 planches lisibles, 6 paires par planche |
| `avant-apres/<zone>/` | 278 paires côte à côte (gauche = avant, droite = après) |
| `apres/<Classe>/` | jeux complets après : guidage (79), recharge (216), cohérence (108), balayage recherche/préparation/comparaison/recharge/guidage (240) |

Zones : `guidage` (P1), `recharge` (P2), `recherche-comparaison` (P3), `coherence` (P4 : confidentialité, menu Plus, réserve stricte, choix Hesdin, véhicule, tableau OBD2, OBD2, assistant, labo, réglages, À propos, états des boutons).

Variantes : 320 / 360 / 412 / 600 / 800 dp, paysage 640×320, 740×360, 915×412 ; police 100 / 150 / 200 % ; jour / nuit.

## Limites
- Robolectric approche le volet de guidage (hauteur d'aperçu), les encoches, la barre système et la mise à l'échelle non linéaire des polices d'Android 14 : à confirmer sur émulateur et S26.
- Scène tableau de bord véhicule : la pastille « Sans OBD2 » à côté d'une valeur « mesurée par OBD2 » est un artefact de la scène de test (lecture injectée sans adaptateur actif), impossible dans l'app.
- Pas de jeu « avant » pour les nouvelles scènes s03b (historique) et s08b (cartes de comparaison seules) ; comparer avec `../planches/06-comparaison__Prep__72-prep-compare.png`.
