# Transition vers une signature APK privée (contre-expertise du 21/12, P2)

Consigne : préparer la transition **sans modifier les clés ni casser les mises à jour** sans décision de Guillaume.
Rien n'a été changé : l'APK candidate Alpha 5 sera signée comme toutes les précédentes, avec la clé debug publique
MAPS.ME (K0). Détail complet et commandes : [UPDATES_KEYS.md](../../UPDATES_KEYS.md).

| Étape | État | Preuve |
|---|---|---|
| Décision de principe K1 privée + rotation K0 → K1, signature locale sur le PC | Validée par Guillaume le 19/12 | UPDATES_KEYS.md, en-tête |
| Chaîne technique avec clé de **test** jetable | Faite : rotation en deux versions (pont puis stricte), émulateur Android 17 | UPDATES_KEYS §1 : la lignée stricte directe est refusée (`INSTALL_FAILED_DUPLICATE_PERMISSION`), le pont passe et garde les données |
| Outils | Prêts : `tools/volt/sign_private.sh` (`--pont`), `rotation_test.sh`, `data_backup.sh` | testés avec la clé de test |
| Création de la vraie clé K1 | **Pas faite** : sur le PC, par Guillaume, jamais dans le cloud ni dans une conversation | UPDATES_KEYS §4 |
| Sauvegarde chiffrée + restauration | Procédure écrite, pas exercée avec la vraie clé | UPDATES_KEYS §6 |
| Bascule (version pont sur le S26) | **Pas faite**, attend sa décision | UPDATES_KEYS §7 |

Non testé : téléphone Samsung, cartes téléchargées, associations OBD2 réelles après rotation.

Recommandation : ne pas mêler la bascule à l'APK Alpha 5 (une seule variable à la fois). Faire la version pont juste
après la validation de l'Alpha 5 sur le S26, avec un export de secours (`data_backup.sh export`) avant. Échéance à
garder en tête : la vérification des développeurs Android (début 2027) suppose une clé qui ne soit pas publique.
