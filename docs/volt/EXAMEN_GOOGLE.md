# Examen Google Play : prêt / pas prêt

État au 01/01/2027, pour la 6.3 (`78a0b2c3`, versionCode 30524922). Ce bundle est construit et **non signé, non publié, jamais essayé sur téléphone, Android Auto ou en voiture**. La dernière version connue en test interne est la 30520596.

**En bref**

| Étape chez Google | VoltNav est prête ? | Ce qui manque |
|---|---|---|
| Test interne | Oui, déjà utilisé | Rien. Google n'y examine pas la partie voiture |
| **Test fermé** | **Presque** | Les liens des 2 vidéos, la fiche relue et déposée, l'accès pour l'examinateur, un essai sur téléphone |
| Test ouvert, production | Non | En plus : Android Auto validé en voiture, accord écrit pour les prix de péage, et selon le compte 12 testeurs pendant 14 jours |

L'examen de la partie voiture ne bloque pas un test fermé ; il bloque un test ouvert et la production ([règle](https://developer.android.com/training/cars/distribute)). Le test fermé est donc la bonne première étape.

Statuts : **Prêt** (preuve citée), **En cours** (travail possible sans Guillaume), **Guillaume** (geste ou décision qui lui revient), **Pas prêt**.

## 1. Pour un test fermé

| Point | Statut | Preuve ou reste à faire |
|---|---|---|
| Nom, signature Play, `targetSdk` 36 | Prêt | Bundles précédents acceptés en test interne |
| Politique de confidentialité | Prêt | [En ligne](https://volt.hexoria.fr/confidentialite), version du 31/12/2026, agenda compris ; lien dans Réglages, Données et confidentialité |
| Page de suppression des données | Prêt | [En ligne](https://volt.hexoria.fr/suppression-donnees) |
| Suppression demandée depuis l'application | Prêt | Prouvée le 01/01/2027 sur émulateur avec le vrai serveur, avec réseau puis en mode avion ([essai](https://github.com/GuillaumeDavid23/volt/actions/runs/53133281214)). Le serveur a confirmé et libéré le pseudo ; ses fichiers n'ont pas été relus |
| Formulaire « Sécurité des données » | Guillaume | Rempli dans la Console le 28/12. Toujours juste pour la 6.3 : l'agenda n'est ni enregistré ni envoyé, la recherche en ligne est fermée sur le serveur. Peut être envoyé avec l'examen, sur accord de Guillaume. Détail : [GOOGLE_PLAY_DATA_SAFETY.md](GOOGLE_PLAY_DATA_SAFETY.md) |
| Services de premier plan | Guillaume | Réponses au §3. Les 2 vidéos sont faites : les mettre sur YouTube en « Non répertoriée » et coller les liens |
| Notification pendant le téléchargement d'une carte | Corrigé, à livrer | VoltNav demande maintenant l'autorisation au premier téléchargement. Testé sur ordinateur, **absent de la 30524922** |
| Localisation précise | Guillaume | Déclaration obligatoire à partir du 27/01/2027 ([règle](https://support.google.com/googleplay/android-developer/answer/17033915?hl=en)). Texte au §4 |
| Accès pour l'examinateur | Guillaume | Texte au §5. L'espace testeur demande une invitation : en créer une pour Google demande son accord |
| Publicité, public visé, classification | Guillaume | Aucune publicité. La politique vise les conducteurs, le programme de testeurs les 15 ans et plus : choisir un public adulte. Questionnaire à remplir dans la Console |
| Fiche : textes, icône, image | Guillaume | [Textes proposés](PLAY_STORE_LISTING.md) à relire ; icône et image prêtes |
| Fiche : captures d'écran | Guillaume | 7 captures de la vraie 6.3 sur émulateur, trajet inventé, prêtes à déposer (4 conseillées par Google, 8 au plus). Hors du dépôt, à relire |
| Essai de la version déposée sur un vrai téléphone | Guillaume | La 6.3 n'a été vue que sur émulateur |

## 2. En plus, pour un test ouvert ou la production

| Point | Statut | Preuve ou reste à faire |
|---|---|---|
| Règles Android Auto | En cours | Tous les critères obligatoires sont codés, aucun n'est entièrement prouvé à l'écran : [ANDROID_AUTO_CONFORMITE.md](ANDROID_AUTO_CONFORMITE.md) |
| Carte claire ou sombre selon la voiture (MR-1) | Corrigé, à livrer | La carte pouvait redevenir claire la nuit. Corrigé dans la PR 423, testé sur ordinateur, **absent de la 30524922** |
| Essai complet en voiture, version installée par Google Play | Guillaume | Jamais fait avec la 6.3 |
| Conditions Android Auto dans la Console | Guillaume | À accepter, catégorie navigation |
| Examinateur hors de France | Pas prêt | L'examen peut se faire avec une position simulée, peut-être aux États-Unis. Les cartes et les recharges y sont à essayer |
| Prix des péages Sanef, SAPN, ASF, Escota, Cofiroute | Pas prêt | Aucune licence de réutilisation publiée. Il faut un accord écrit, sinon retirer ces grilles : l'application affichera « prix inconnu » |
| 12 testeurs pendant 14 jours d'affilée | Guillaume | Seulement pour un compte **personnel** créé après le 13/11/2023 ([règle](https://support.google.com/googleplay/android-developer/answer/14151465?hl=en)). Type de compte à confirmer |
| Recherche en ligne | Sans objet | Fermée. Avant de l'ouvrir : ajouter « Historique des recherches » au formulaire |

## 3. Services de premier plan : réponses prêtes

La 6.3 n'en déclare que deux. Ne cocher rien d'autre, en particulier rien sous « Autres tâches ».

| Case dans la Console | Service | Vidéo |
|---|---|---|
| Traitement en réseau (`dataSync`) | `DownloaderService` | Téléchargement d'une carte |
| Emplacement, Navigation (`location`) | `NavigationService` | Guidage |

**Téléchargement des cartes**

```text
VoltNav is an offline navigation app. When the user taps "Download" for a map region, the app downloads that map from our server. Maps can weigh several hundred megabytes, so the download continues if the user leaves the app or turns the screen off. A notification shows the progress and lets the user cancel. The service runs only for downloads requested by the user and stops as soon as they finish. If it were deferred or interrupted, the map would be missing and the route could not be calculated or followed without a network.
```

**Guidage**

```text
When the user taps "Start" on a route, VoltNav gives turn-by-turn navigation with voice instructions, on the phone or on Android Auto. Location is needed continuously to announce turns on time, including when the screen is off or another app is displayed. A persistent notification shows the next turn. The service stops on arrival or when the user ends guidance. If it were deferred or interrupted, the driver would miss turns and instructions.
```

Les vidéos ont été filmées le 01/01/2027 par `tools/volt-e2e/play_videos.sh`, sur un émulateur avec une position simulée. On y voit chaque service continuer quand l'application est quittée, puis s'arrêter avec sa notification.

## 4. Localisation précise : réponse prête

Choisir « Navigation ».

```text
VoltNav is a turn-by-turn car navigation app. Precise location is required to place the car on the right road and lane, announce each turn at the right distance and detect a missed turn. Approximate location covers several square kilometres and cannot tell which road the car is on. A one-time location button is not enough, because guidance needs continuous updates during the whole trip. Location is used only while the app is in use or during guidance started by the user. VoltNav does not request background location.
```

## 5. Accès pour l'examinateur : réponse prête

```text
No account is needed. Skip the invitation step: navigation, search, maps, route planning and Android Auto work without signing in. Download the map offered on first launch, search for a city inside that map, tap "Route", then "Start". A mock location can be used.
An optional profile (Settings, "My profile") can be created and deleted without an invitation.
An optional tester programme, reached only with a personal invitation, adds traffic, fuel prices, feedback reports and voluntary diagnostics.
```

La dernière phrase dit à Google qu'une zone est réservée. Il peut demander à y entrer : il faudra alors une invitation dédiée.

## 6. Ordre conseillé

1. Joindre les vidéos et enregistrer la page des services de premier plan.
2. Essayer la 6.3 sur téléphone, puis livrer un bundle qui contient la demande de notification.
3. Envoyer « Sécurité des données » avec l'examen.
4. Relire la fiche et déposer les captures.
5. Ouvrir un **test fermé**.
6. Pendant ce test : Android Auto en voiture, prix de péage, puis test ouvert.

Règles lues sur les pages de Google le 01/01/2027. Aucune étape n'est envoyée à Google sans l'accord de Guillaume.
