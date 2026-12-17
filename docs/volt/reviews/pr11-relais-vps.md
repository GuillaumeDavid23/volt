# Relais trafic mutualisé sur le VPS IONOS : conception

Rédigé le 16/12/2026 après l'accord de principe de Guillaume. **Rien n'est déployé, rien n'est commandé, aucune dépense n'est engagée.** Ce document décrit ce qu'il faudrait construire. Il remplace le §5 de [pr11-acces-bison-fute.md](pr11-acces-bison-fute.md).

## 1. Exigences de Guillaume et réponse

| Exigence | Réponse de la conception |
|---|---|
| Cache partagé entre tous les utilisateurs | Le relais télécharge chaque flux **une fois** et sert le même fichier à tous (§3) |
| Collecte centralisée des flux DATEX II | Un seul collecteur sur le VPS, une tâche par fournisseur (§3) |
| Compression et mises à jour différentielles si pertinentes | gzip toujours ; différentiel seulement en v2, car le paquet national pèse moins de 100 Ko (§4) |
| Fraîcheur et expiration | Heures d'origine conservées, jamais rajeunies ; état de chaque fournisseur publié (§5) |
| Limitation des requêtes | Vers les fournisseurs : requêtes conditionnelles, cadence minimale. Vers les téléphones : fichiers statiques, limite par adresse, `Retry-After` (§6) |
| Surveillance des fournisseurs | Page d'état par fournisseur, alerte si un flux est périmé ou invalide (§7) |
| Aucune position GPS individuelle envoyée en fonctionnement nominal | Le téléphone télécharge le **paquet national entier**. Il n'envoie ni position, ni itinéraire, ni identifiant (§8) |
| Aucune dépendance obligatoire au VPS pour naviguer | Relais → flux ouvert direct → cache local → « pas de données ». La navigation ne dépend jamais du trafic (§9) |
| Ajouter d'autres fournisseurs FR et UE sans toucher au moteur de navigation | Un fournisseur = un adaptateur côté relais + un `TrafficProvider` côté application. Le routage ne voit que `EdgeTraffic` (§10) |

## 2. Vue d'ensemble

```
 Bison Futé DIR (ouvert)  ─┐                ┌───────────── VPS IONOS ─────────────┐
 DiaLog (ouvert, 87 Mo)   ─┼─ HTTPS + ETag ─>│ collecteur (JVM, réutilise ev/traffic) │
 Action b/c (si accordé)  ─┤                │  - télécharge, valide, normalise      │
 futurs : autres pays     ─┘                │  - garde le dernier paquet valide     │
                                            │  - écrit des fichiers statiques       │
                                            │ nginx : sert les fichiers (gzip, ETag)│
                                            └──────────────┬──────────────────────┘
                                                           │ HTTPS, GET sans paramètre
                                                           ▼
                                  VoltNav : RelayTrafficProvider → TrafficSnapshot → TrafficOverlay
                                  (repli : BisonFuteDirProvider direct, puis cache local)
```

Choix technique : le collecteur est un petit programme Kotlin/JVM qui **réutilise le module `android/libs/ev` tel quel** (`Datex2Parser`, `DirSiteTable`, `BisonFuteDirProvider`, `FileTrafficStore`). Un seul code de lecture DATEX II pour le téléphone et le serveur, déjà couvert par 57 tests. Il est lancé par un service systemd. nginx sert les fichiers produits. Pas de base de données, pas d'API dynamique.

## 3. Collecte

- **Une tâche par fournisseur**, avec sa propre cadence : événements DIR toutes les 2 min, vitesses toutes les 2 min, référentiel des stations une fois par jour, DiaLog toutes les heures (fermetures planifiées, flux lourd sans ETag). Les cadences seront ajustées au rythme de publication **mesuré** sur une semaine, et jamais plus rapides.
- **Requêtes conditionnelles** (`If-None-Match`) quand le fournisseur les accepte. Pour DiaLog, qui n'a pas d'ETag, on compare l'empreinte du contenu.
- **Validation avant remplacement** (même logique que `BisonFuteDirProvider`) : flux tronqué, HTML à la place du XML, type de publication inattendu ou taille excessive ⇒ on garde le dernier paquet valide et on note l'erreur. Une réponse 304 ne rajeunit que l'heure de vérification, jamais l'heure des données.
- **Filtrage DiaLog** : on ne garde que les arrêtés temporaires en vigueur ou qui commencent dans les 7 jours, et qui ferment ou restreignent la route pour une voiture (environ 135 sur 6 847 le 16/12). Le reste (poids lourds, stationnement) n'est pas utile à VoltNav aujourd'hui.

## 4. Format servi au téléphone

**v1 : un paquet national par fournisseur**, en DATEX II d'origine pour Bison Futé et en DATEX II filtré pour DiaLog, compressé gzip, servi avec ETag. Ordres de grandeur mesurés le 16/12 : événements DIR 116 Ko, vitesses 27 Ko, DiaLog filtré estimé à moins de 100 Ko. Le téléphone réutilise donc ses lecteurs actuels et rien ne change dans le moteur.

Avec le fichier, un **manifeste** `manifest.json` (quelques centaines d'octets) indique pour chaque fournisseur :

```json
{
  "format": 1,
  "generatedAt": "2026-12-16T10:30:00Z",
  "providers": [{
    "id": "bison-fute-dir", "status": "OK",
    "attribution": "Bison Futé / DIR, Licence Ouverte 2.0",
    "files": [{"feed": "events", "path": "bison-fute-dir/events.xml.gz", "sha256": "…", "bytes": 118000,
               "publishedAt": "2026-12-16T10:24:00Z", "changedAt": "2026-12-16T10:24:10Z",
               "checkedAt": "2026-12-16T10:29:58Z"}]
  }]
}
```

Le téléphone lit d'abord le manifeste (304 la plupart du temps) et ne télécharge que les fichiers dont l'empreinte a changé.

**v2 (seulement si l'usage le justifie) : différentiel.** Un numéro de séquence par paquet et un fichier `delta-<n>.json.gz` (événements ajoutés, modifiés, retirés depuis la séquence n). On ne le fera que si le volume réel le justifie : à 60 Ko le paquet complet, le gain est faible face au risque d'un état incohérent.

**Intégrité, en option** : signer le manifeste (Ed25519), avec la clé publique dans l'APK. Un relais compromis ne pourrait alors pas injecter de fausses fermetures. La clé privée reste sur le VPS ; ce n'est pas un identifiant d'accès aux flux.

## 5. Fraîcheur et expiration

- Le relais **transmet les heures d'origine** (publication, mesure, changement) et y ajoute la sienne (`checkedAt`). Il ne réécrit jamais une heure d'origine.
- Côté relais : un événement disparu du flux source disparaît du paquet au cycle suivant (licences Bison Futé : durée des droits = durée de l'événement). Un fournisseur qui ne répond plus est marqué `STALE` puis `DOWN` dans le manifeste, et son dernier paquet valide reste servi avec son âge réel jusqu'à l'expiration (6 h pour les événements, 30 min pour les vitesses, comme `FreshnessPolicy`).
- Côté téléphone : `FreshnessPolicy` s'applique de toute façon. Le téléphone ne fait pas confiance au relais pour décider de la fraîcheur.

## 6. Limitation des requêtes

- **Vers les fournisseurs** : une requête par flux et par cycle, quel que soit le nombre d'utilisateurs. User-Agent identifiable (« VoltNav-relay »), respect de `Retry-After`, recul exponentiel en cas d'erreur.
- **Vers les téléphones** : fichiers statiques servis par nginx (coût quasi nul), `limit_req` par adresse IP (par exemple 6 requêtes par minute avec une petite rafale), réponses 304 la plupart du temps. Le téléphone interroge seulement **pendant une navigation avec le trafic activé**, toutes les 5 min, avec un décalage aléatoire, et recule en cas d'erreur.
- **Estimation de volume** (à vérifier avec l'offre IONOS) : environ 150 Ko par quart d'heure et par conducteur au pire, soit 600 Mo par heure pour 1 000 conducteurs simultanés. Beaucoup moins en pratique grâce aux 304.

## 7. Surveillance

- `status.json` public : pour chaque fournisseur, dernière réussite, dernière modification, dernière erreur, nombre d'événements, état `OK` / `STALE` / `DOWN` / `INVALID`.
- Alerte (courriel à Guillaume, ou supervision externe gratuite à choisir) si un fournisseur reste `DOWN` plus de 30 min, si un flux devient invalide (changement de format), ou si le nombre d'événements tombe brutalement à zéro.
- Indicateurs gardés 30 jours : disponibilité par fournisseur, délai entre publication et récupération, taille des flux. Ils serviront au rapport de fiabilité.

## 8. Vie privée

- Fonctionnement nominal : `GET /traffic/v1/manifest.json` puis les fichiers, **sans paramètre**. Aucune position, aucun itinéraire, aucun compte, aucun identifiant d'appareil.
- Journaux nginx : adresse IP tronquée (dernier octet en IPv4, /48 en IPv6), conservés 7 jours, seulement pour la limitation de débit et le diagnostic.
- Si un jour un découpage géographique devient nécessaire (couverture européenne), le téléphone choisirait lui-même des tuiles larges (pays ou région) le long de son itinéraire. Le serveur ne verrait qu'une liste de régions, jamais de point GPS.
- Aucune donnée ne remonte du téléphone. Si un jour VoltNav collecte des vitesses communautaires, ce sera un autre chantier, optionnel, avec ses propres règles (et l'obligation de publication que crée le règlement UE 2015/962 pour un producteur).

## 9. Fonctionnement sans le relais

Ordre de repli dans l'application :
1. Relais VoltNav (si l'utilisateur a activé le trafic).
2. Flux ouvert Bison Futé direct (`BisonFuteDirProvider`, déjà écrit), qui ne demande aucun identifiant.
3. Dernier paquet valide en cache (`FileTrafficStore`), avec son âge réel.
4. Rien : toutes les routes sont en « pas de données », et le routage utilise son modèle de vitesse hors ligne.

La navigation, le calcul d'itinéraire et l'ETA fonctionnent dans les quatre cas. Le trafic reste désactivé par défaut tant que son intégration n'est pas validée.

## 10. Ajouter un fournisseur

| Où | Quoi |
|---|---|
| Relais | Un adaptateur : URL, cadence, lecteur, filtre, attribution. Il produit un fichier et une entrée du manifeste |
| Application | Rien si le format est déjà lu (DATEX II 2.0). Sinon, un lecteur dans `ev/traffic` qui produit des `TrafficEvent` / `SpeedObservation` |
| Appariement | Inchangé : `TrafficMatcher` travaille sur des `TrafficLocation` (points, numéro de route, sens), quel que soit le fournisseur |
| Routage | **Inchangé** : il ne lit que `TrafficOverlay.edgeTraffic(EdgeKey, …)` |
| Arbitrage | `providerPriority` et les règles de conflit de `TrafficOverlay` (confiance d'appariement, puis donnée la plus récente, puis priorité) |

Pour DiaLog, il manque un lecteur DATEX II 3 (`TrafficRegulationPublication`) avec ses géométries GeoJSON. C'est la prochaine étape technique côté application, après validation de l'appariement sur graphe réel.

## 11. Exploitation sur le VPS (quand Guillaume le décidera)

- Utilisateur système dédié, sans shell ; identifiants d'accès aux flux restreints dans un fichier hors dépôt, lisible par ce seul utilisateur.
- TLS Let's Encrypt, sous-domaine dédié (par exemple `traffic.hexoria…`, à choisir).
- Mises à jour par paquet signé depuis la CI GitHub, pas de compilation sur le VPS.
- Ressources estimées : moins de 300 Mo de mémoire (un DOM DiaLog de 87 Mo par heure est le pic, à remplacer par une lecture en flux si besoin), quelques Mo de disque.
- Coût : aucun si le VPS existant suffit. **À confirmer avec l'offre IONOS de Guillaume (trafic sortant inclus, CPU) avant tout déploiement.**

## 12. Décisions qui restent à Guillaume

1. Feu vert pour le déploiement (plus tard), et le nom de sous-domaine.
2. Signature des paquets (recommandée) : oui ou non.
3. Supervision : simple courriel depuis le VPS, ou service externe gratuit.

## 13. Contraintes des licences Action B et C (ajout du 17/12/2026)

Analyse : [traffic-licences-action-bc.md](traffic-licences-action-bc.md). Rien n'est déployé.

- **Identifiants** : sur le serveur seulement, jamais dans l'APK ni le dépôt.
- **Aucune archive.** Le droit d'usage s'arrête à la fin de l'événement ou à un changement d'état. À chaque cycle, le paquet est reconstruit depuis le dernier instantané, et les événements terminés ou remplacés disparaissent (`TrafficPresentation.mayKeep`). Seul le dernier fichier valide est gardé, pour le repli. Pas de base historique, pas de trafic prédictif sans autorisation écrite.
- **Paquet** : chaque événement garde son producteur, son heure de mise à jour, sa catégorie de sécurité et son texte de déviation. Le téléphone affiche « Information fournie par <producteur> · mise à jour HH:MM ».
- **Redistribution** : les conditions de licence suivent la donnée. Les CGU de l'app doivent les reprendre avant toute diffusion publique. Il faut demander au fournisseur si un relais mutualisé est bien couvert (question 5).
- **Sécurité** : les alertes des 7 catégories sont servies à tous les utilisateurs, gratuitement, et en tête du paquet.
- **Production de données** : si le relais calculait un jour des vitesses à partir des téléphones ou recevait des signalements, VoltNav deviendrait producteur. Il devrait alors publier ces données sur le point d'accès national, avec une déclaration de conformité. D'ici là, le relais ne reçoit **aucune donnée** des téléphones.
- **Formats** : préavis de 90 jours en cas de changement. La surveillance des fournisseurs (§7) doit détecter un format inattendu et passer en repli.
