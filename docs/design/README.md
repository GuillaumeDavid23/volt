# Identité visuelle de VoltNav

Ce dossier contient la référence visuelle de VoltNav et la description du système de design appliqué à l'application Android.

Refonte globale de l'interface (système de design, paramètres, splash, écrans VoltNav) : [UI_2_0.md](UI_2_0.md).

Propositions d'ergonomie 2.1 (navigation principale, volet, Mes lieux, guidage), à valider : [UI_2_1_PROPOSALS.md](UI_2_1_PROPOSALS.md).

## Maquettes de référence

| Fichier | Écran |
|---|---|
| [`mockups/navigation-dark.png`](mockups/navigation-dark.png) | Navigation de nuit : bandeau de route, carte de manœuvre, vitesse, barre de points d'intérêt, zoom et recentrage, panneau inférieur, batterie à l'arrivée |
| [`mockups/vehicle-customization.png`](mockups/vehicle-customization.png) | Paramètres > Apparence de navigation : icône, aperçu, couleur, halo, style |

Les maquettes ont été produites avec ChatGPT (15/12/2026). Elles fixent une direction artistique, pas une spécification au pixel près : l'implémentation peut s'en écarter quand l'ergonomie en conduite le justifie (voir `IMPLEMENTATION_REPORT.md`).

## Principes

1. **La carte d'abord.** Les panneaux sont compacts, flottants et arrondis ; aucun bandeau plein écran inutile.
2. **Lisible en un coup d'œil.** Grands chiffres à chasse fixe, contraste fort, une seule information par zone.
3. **Une seule source par donnée.** La vitesse n'apparaît qu'une fois (à côté de la limitation).
4. **Jamais de donnée inventée.** Batterie, autonomie et bornes ne s'affichent que si la donnée existe ; une donnée simulée ou estimée est toujours signalée comme telle.
5. **Premium mais sobre.** Pas d'effets gratuits : halo discret, animations courtes (≤ 220 ms), pas de dégradés criards.

## Palette

Les jetons sont centralisés dans `android/app/src/main/res/values/volt_colors.xml` (jour) et `values-night/volt_colors.xml` (nuit). Les couleurs sémantiques d'Organic Maps (`base_accent`, `bg_primary`, `bg_cards`, `bg_window`, `bg_menu`…) pointent vers ces jetons, si bien que toute l'application suit sans dupliquer de valeurs.

| Jeton | Jour | Nuit | Usage |
|---|---|---|---|
| `volt_brand` | `#0A72E8` | `#2E9BFF` | Accent, itinéraire, valeurs mises en avant |
| `volt_cyan` | `#0891B2` | `#22D3EE` | Sélection, contour de la carte de manœuvre, icônes de réglages |
| `volt_maneuver` | `#0A72E8` | `#3FC8F5` | Flèche de direction |
| `volt_success` | `#15803D` | `#34D399` | Batterie |
| `volt_toolbar` | `#0D1726` | `#0A111C` | Barres d'outils et d'état (identité « nuit bleue ») |
| `volt_bg` | `#F2F4F8` | `#0A111C` | Fond des écrans |
| `volt_surface` | `#FFFFFF` | `#131C2A` | Cartes, panneau inférieur |
| `volt_surface_map` | `#FFFFFF` à 96 % | `#131C2A` à 95 % | Panneaux posés sur la carte |
| `volt_on_surface` | `#0B1220` | `#F2F6FB` | Texte principal |
| `volt_on_surface_secondary` | `#586579` | `#9AA8BB` | Libellés, unités |

Contrastes calculés (WCAG 2.1) : texte principal 18,7:1 (jour) et 15,8:1 (nuit) ; libellés secondaires 5,9:1 et 7,1:1 ; accent 4,6:1 sur blanc et 5,9:1 sur surface nuit ; flèche de manœuvre nuit 8,8:1 ; vert batterie 5,0:1 et 8,9:1. Le cyan jour (3,7:1) est réservé aux contours et icônes, jamais au texte.

## Typographie

Police système (Roboto sur la plupart des appareils), sans fichier de police ajouté à l'APK. Les styles sont dans `values/volt_styles.xml` :

| Style | Taille | Usage |
|---|---|---|
| `Volt.TextAppearance.Display` | 32 sp gras | Distance avant la manœuvre |
| `Volt.TextAppearance.Value` | 24 sp gras | Heure d'arrivée, durée, distance |
| `Volt.TextAppearance.Street` | 18 sp medium | Nom de la prochaine route |
| `Volt.TextAppearance.Title` | 18 sp medium | Titres de sections |
| `Volt.TextAppearance.Body` | 15 sp | Texte courant |
| `Volt.TextAppearance.Unit` / `Label` | 15 / 13 sp | Unités, libellés |

Tous les chiffres utilisent les chiffres tabulaires (`tnum`) : les valeurs ne « dansent » pas quand elles changent chaque seconde.

## Formes et espacements

`values/volt_dimens.xml` : espacements 2/4/8/12/16/24 dp, rayons 12 (petit), 18 (cartes), 24 (feuille inférieure), 28 dp (pilules). Contours 1 dp, 1,5 dp pour l'accent. Cibles tactiles de 52 dp sur la carte (48 dp minimum Android).

Composants réutilisables (`res/drawable`) : `bg_volt_card`, `bg_volt_card_accent`, `bg_volt_pill`, `bg_volt_sheet`, `bg_volt_battery`, `bg_volt_option` (tuile sélectionnable), `bg_volt_section`. Icônes `ic_volt_*` au trait de 2 dp, teintées à l'usage.

## Marqueur du véhicule

Par défaut, la position est une **mini voiture vue de dessus** rendue en 3D par le moteur (maillage `data/symbols/default/car.obj`, texture `car.png` en niveaux de gris, ombre et halo `car_shadow.obj`). La couleur est appliquée à l'exécution en multipliant la texture : une seule ressource pour toutes les teintes. Le maillage est généré par `tools/volt/vehicle_marker.py` (bibliothèque standard Python uniquement).

Réglages (Paramètres > Apparence de navigation), enregistrés dans les préférences locales :

- style : mini voiture ou flèche classique (la flèche prend aussi la couleur choisie) ;
- couleur : bleu électrique, blanc, noir, gris, rouge, vert, jaune, orange, violet ;
- halo lumineux discret (clair pour les teintes sombres, pour rester visible la nuit).

Une position périmée garde la couleur « obsolète » du style de carte, pour ne jamais passer pour une position fraîche.

## Carte nocturne

Le style véhicule nuit (`data/styles/vehicle/dark/`) passe d'un noir pur à un bleu nuit, avec végétation légèrement verte, bâtiments bleutés, routes plus claires, libellés et halos plus contrastés, et un itinéraire bleu électrique. Les fichiers `data/drules_vehicle.*` et `data/colors.txt` sont régénérés par `tools/unix/generate_drules.sh`.
