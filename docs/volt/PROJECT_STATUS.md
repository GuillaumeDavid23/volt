# État du projet VoltNav

Document tenu à la main par le fil principal (« VoltNav : application, produit et infrastructure »). Mis à jour à chaque livraison. Dernière mise à jour : 19/12/2026, Alpha 4.5.2 consolidée.

L'ancien tableau généré par `docs/volt/status/status.py` (Alpha 3) est désormais écrit dans `docs/volt/status/AVANCEMENT_GENERE.md`.

Niveaux de validation utilisés partout : **D** développé · **T** tests automatiques (JVM / Robolectric) · **S** simulé (données simulées) · **E** testé sur émulateur · **A** testé sur téléphone (S26 Ultra) · **V** validé en voiture · **AA** validé dans Android Auto.

## 1. Version Android de référence

| | |
|---|---|
| Version de référence | **Alpha 4.5.2 consolidée** : commit `b3cc9295` (4.5.1 `8f9910dc` + reconnexion OBD2 de la PR 73), branche `claude/project-thread-gm7j0x` (PR 69) |
| APK de référence | `VoltNav-ALPHA452-consolidee-b3cc9295-arm64.apk`, versionCode 30507697, SHA-256 `5dc1bee5344652b03b5b3f8aecd336c27a7ca6d3f44ebcb235fe151c38bfcf36` (fichiers du projet, `alpha45/integration/apk/`) ; tests 1413 verts |
| Version précédente | Alpha 4.5.1 `8f9910dc` (vc 30507590, SHA-256 `a6f0a890…221c`) : pré-release GitHub brouillon publiée depuis le PC, base des APK de test de rotation de clé |
| Branche d'intégration | `claude/project-thread-gm7j0x` : toute correction finalisée y entre ; une seule APK de référence par version |
| main | Inchangée depuis l'Alpha 2. Aucune fusion dans main sans validation de Guillaume |

## 2. Fonctionnalités

### Terminées (D + T, en attente de terrain sauf mention)

| Domaine | Contenu | Niveau |
|---|---|---|
| Interface A3 hybride | Accueil, recherche, fiche lieu, préparation, comparaison, chronologie, guidage, recharge, garage, réglages, dialogues ; finition 4.5.1 + stabilisation | D T ; E partiel (campagnes Alpha 4) ; A sur 89449aa6 seulement |
| Planificateur électrique | Arrêts, réserve souhaitée / stricte, choix Hesdin (deux boutons), D2 (détours revérifiés à chaque plan), D6 (tolérance 0,5 point) | D T ; banc moteur réel (420 combinaisons) |
| Énergie | Modèle energy-2.0, profils e-208 2020 et Kona 48 kWh sourcés, météo MET Norway, comparaison départ / arrivée (labo, debug) | D T ; V à faire |
| OBD2 | Assistant 3 étapes, tableau de bord, décodeur e-208, lecture seule ; reconnexion automatique (4.5.2) | D T ; A partiel (Vgate 17/12) ; reconnexion : essai S26 à faire |
| Confidentialité Play | PR 72 : éditeur OSM retiré, HTTPS, config distante, météo facultative, politique dans Réglages | D T ; capture réseau réelle à faire |
| Télémétrie de test | Serveur VPS https://volt.hexoria.fr/telemetrie/, rapports de plantage | En service, bout en bout validé sur S26 le 18/12 |
| Android Auto | Écrans existants, ligne d'étape, Domicile/Travail | D T ; AA réel à valider |

### Expérimentales

- Coloration énergétique du tracé : désactivée par défaut, inactive avec trafic.
- Laboratoires OBD2 et énergie : outils de développement (`VOLT_DEV_TOOLS`).

### Prévues

- Alpha 4.5.2 (reconnexion OBD2) puis essais routiers.
- Mises à jour automatiques et signature privée (PR 74, étude) : continuent sans bloquer les livraisons.
- Site officiel (PR 71) : mise en ligne autorisée le 19/12, en cours.
- Stratégies Rapide / Équilibré / Confort et optimisation par borne : Alpha 5, non commencé.

## 3. Branches et PR actives

| PR | Branche | Cible | Rôle | État |
|---|---|---|---|---|
| 69 | `claude/project-thread-gm7j0x` | `claude/project-thread-0rzviz` | **Intégration Alpha 4.5.x** | Brouillon, tête de référence |
| 73 | `claude/project-thread-vv12bs` | 69 | Reconnexion OBD2 | Intégrée dans la branche 69 pour la 4.5.2 (avance rapide) |
| 74 | `claude/project-thread-lh3xhl` | 69 | Mises à jour automatiques et clé privée (`docs/volt/UPDATES.md`, `UPDATES_KEYS.md`) | Brouillon (fa2292de) ; option clé privée K1 + rotation validée par Guillaume le 19/12 sous réserve de l'essai émulateur |
| 71 | `claude/project-thread-q35t5s` | main | Site officiel | Brouillon ; mise en ligne VPS en cours (c351feed) |
| 72 | `claude/project-thread-tq7v16` | 69 | Confidentialité | Intégrée dans la 4.5.1 (76e98df2) |
| 70 | `claude/project-thread-ewlifn` | integration/alpha-3 | Cartes et routage | **Fil Maps indépendant** |
| 59 | `claude/project-thread-0rzviz` | integration/alpha-3 | Alpha 4 | Brouillon, base de la 69 |
| 68 | `claude/project-thread-9kuf8b` | 59 | Télémétrie (image) | Brouillon, déjà déployé sur le VPS |
| 50 | `claude/project-thread-ex02pm` | integration/alpha-3 | Trafic (licences Bison Futé) | En attente de licences |

## 4. Bugs connus et priorités

1. **Signature** : toutes les APK livrées sont signées avec la clé debug publique héritée de MAPS.ME (audit PR 74). Bloquant pour toute diffusion hors proches ; une clé privée est à créer hors dépôt.
2. **Cartes** servies par Organic Maps (licence) : traité par le fil Maps.
3. **Planificateur**, défauts non codés (audit `docs/volt/reviews/PLANNER_AUDIT.md`) : D3 marges relevées globalement, D5 appoint final contradictoire (10 % contre 15 %), D4 une borne injoignable abandonne le trajet (5 échecs restants), D1 aires du sens opposé, D7 plan fait sur un autre chemin que le contrôle.
4. **OBD2** : causes du désappairage forcé non tranchées (H1-H5 de `docs/volt/reviews/OBD2_BLUETOOTH_AUDIT.md`) ; recalcul du plan au retour des mesures non fait.
5. **Guidage** : en paysage sur un écran de 320 dp de haut à 200 %, la ligne batterie cède au bandeau (choix assumé).

## 5. Tests réalisés et validations terrain restantes

- Tests automatiques : 1413 (libs/ev, app Robolectric, libs/car) verts sur b3cc9295 ; ktlint et detekt verts.
- Captures Robolectric : `docs/design/alpha45/review-final/` (1048 + 278 paires avant/après 4.5.1 + stabilisation).
- Émulateur : campagne unique avec carte réelle **à faire** (PC), protocole `campagne-pc/CAMPAGNE_GROUPEE_RECONNEXION.md` ; rotation de clé TEST ; capture réseau PR 72.
- Téléphone S26 et voiture : **essai terrain unique** sur la 4.5.2 (`docs/volt/TERRAIN_ALPHA452.md`) : Bluetooth OBD2 (reprend les 9 étapes de `OBD2_RECONNECT_TEST_S26.md`), Android Auto, navigation, recharge (Hesdin, réserve), précision énergétique (labo « Prévision au départ et arrivée réelle »), télémétrie. Kona : pas de voiture à l'essai.

## 6. Décisions en attente de Guillaume

- D3 (réserve par tronçon au lieu du relèvement global) et D5 (seuil de l'appoint final, touche Hesdin) : changements d'algorithme.
- Clé privée : Guillaume tape lui-même les commandes de `UPDATES_KEYS.md` §4 sur son PC (jamais dans le cloud), après l'essai de rotation ; accord de principe pour héberger les mises à jour sur le VPS (`/srv/voltnav-updates`).
- Site : Kbis / RNE et entité IONOS (retirer « brouillon »), DPO, adresse contact@volt.hexoria.fr, empreintes de signature pour `assetlinks.json`.
- Play : formulaire Sécurité des données après la capture réseau ; bascule du partage vers les liens VoltNav après mise en ligne de `/l/`.
- Licences Bison Futé Action B/C (trafic).

## 7. Feuille de route

1. Alpha 4.5.2 : APK de référence, puis campagne émulateur unique (carte réelle) et essais S26 / voiture.
2. Site en ligne (c351feed) avec les captures 4.5.1, puis démonstrateur régénéré avec D2.
3. Capture réseau et dossier Play interne (proches).
4. Planificateur : D4 puis D3 / D5 selon arbitrage ; intégration des correctifs moteur éprouvés transmis par le fil Maps.
5. Mises à jour automatiques et signature privée.
6. Alpha 5 : stratégies de recharge et optimisation énergétique.
