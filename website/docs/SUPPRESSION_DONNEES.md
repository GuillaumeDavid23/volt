# Suppression des données : page du site et durées réelles

Page : `/suppression-donnees` (src/content/legal/suppression-donnees.md), en **brouillon**. À publier seulement quand :
1. ~~boîte de contact~~ : contact@hexoria.fr, qui existe déjà, est l'adresse officielle (décision de Guillaume, 22/12 19h14 Paris) ;
2. le relevé du VPS ci-dessous confirme les durées ;
3. Guillaume a donné son accord (c'est un changement de page juridique).

Adresse à déclarer dans Google Play Console (« URL de suppression ») : https://volt.hexoria.fr/suppression-donnees

## Durées lues dans le code (22/12, gm7j0x et PR 77)

| Donnée | Code | Durée réelle |
|---|---|---|
| Événements de télémétrie | `tools/volt/telemetry/store.py` `purge()`, boucle horaire `server.py` | 30 j après réception (`RETENTION_DAYS`, défaut 30) |
| Rapports de plantage (télémétrie) | même `purge()` | 30 j après réception |
| Sessions, trajets agrégés | supprimés quand plus aucun événement de la session | ≤ 30 j après le dernier événement |
| Identifiants d'appareil (`clients` : libellé, empreinte du jeton, dernière connexion) | aucune purge ; `manage.py revoke` ne supprime pas la ligne | jusqu'à suppression manuelle |
| Suppression par le testeur | `DELETE /v1/me/data` (app : `TelemetryHttp.kt`) | immédiate dans la base |
| Serveur testeurs (PR 77, non déployé) | `tools/volt/testers/store.py` `purge()` | rapports 1 an, captures 90 j après clôture, invitations mortes 90 j, audit 1 an |
| Sauvegardes testeurs (PR 77) | `deploy/backup.sh` | 14 j |

## Écarts à corriger ou vérifier avant publication

- **SQLite de la télémétrie sans `secure_delete`** ni `VACUUM` automatique : une ligne supprimée peut rester dans les pages libres du fichier. Le serveur testeurs l'active déjà (`PRAGMA secure_delete=ON`). À ajouter côté télémétrie (fil Application / testeurs).
- **Copies `backup-pre-crash-reports-20261218{,b}.db`** sur le VPS : elles contiennent des données de plus de 30 jours dès mi-janvier. Les supprimer, ou les mentionner.
- **Sauvegardes de la base de télémétrie** : y en a-t-il, et combien de temps sont-elles gardées ? La phrase « 14 jours » de la page n'est vraie que pour le serveur testeurs.
- **Journaux Docker** (`voltnav-telemetry`, `voltnav-site`) : sans `max-size`, donc sans limite de durée. Ils contiennent l'heure et le chemin, sans IP ni jeton. Poser une limite.
- **Journaux d'erreur Caddy** : « environ 30 jours » à confirmer sur la rotation réelle.
- **Ligne `clients`** : pour la suppression complète, `delete-device` puis suppression de la ligne client (commande à ajouter, ou `telemetry_link.py` `?erase=1` de la PR 77).
