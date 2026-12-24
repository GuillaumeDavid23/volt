# Test interne Google Play pour les proches : procédure préparée (rien n'est envoyé)

État au 18/12/2026, exigences Google relues le jour même. Aucune commande de cette page n'a été lancée sur un bundle signé : il n'en existe pas encore. Les commandes marquées « vérifiée » l'ont été sur l'APK candidate 3.

## Avant tout : ce qui bloque

1. **Licence des données cartographiques** (DATA_LICENSE d'Organic Maps) : une app rebaptisée qui embarque ou télécharge leurs `.mwm`/`.bin` doit avoir **leur accord écrit**, et afficher « © OpenStreetMap and Organic Maps » avec liens sur la carte, dans À propos et le menu. Cela vaut aussi pour 5 proches. Deux voies : demander l'accord (legal@organicmaps.app, brouillon à valider par Guillaume, rien d'envoyé) ou générer nos propres cartes (étude PR #36).
2. Défauts de fonctionnement Alpha 4 (trajet perdu après une 2ᵉ reprise de recharge, préparation bloquée si les bornes arrivent après l'itinéraire, variante sans effet) : fil Alpha 4.
3. Variante des proches sans outils de développement (laboratoires OBD2/énergie, simulateur, démonstration) et sans les identifiants OSM d'Organic Maps.
4. Compte Play Console, fiche, notice de confidentialité, clé d'importation : chez Guillaume.

## Choix proposés

- **Identifiant** : `fr.hexoria.volt`, buildType `release`. Pas `.beta` ni `.debug` : l'identifiant d'une fiche Play est définitif, et le même bundle doit pouvoir passer du test interne au fermé puis à la production.
- **Signature** : Play App Signing. Guillaume crée la clé d'importation sur son PC ; `android/app/secure.properties` reste hors dépôt. Jamais de clé debug sur Play.
- **Télémétrie** : désactivée (elle l'est déjà hors debug). Aucun envoi automatique de plantage. Retour volontaire seulement.
- **versionCode** : celui du registre (`tools/unix/version.sh`, toujours croissant) ; inscrire chaque bundle dans `docs/volt/releases/RELEASES.json`.

## Construire (sur le PC, après validation)

```
cd android
./gradlew :app:bundleGoogleRelease -Parm64        # bundle signé avec la clé d'importation
bundletool dump config --bundle=app/build/outputs/bundle/googleRelease/*.aab | grep -i alignment   # attendu : PAGE_ALIGNMENT_16K
```
Conserver avec le SHA : `app/build/outputs/mapping/googleRelease/mapping.txt`, les `.so` non strippés et leur BuildId (`readelf -n`).
Vérifiée sur la candidate 3 : alignement ELF 16 Ko des trois bibliothèques arm64 (lecture des en-têtes `LOAD`).

## Dans la Play Console (Guillaume)

1. Créer l'application « VoltNav », langue par défaut français, gratuite.
2. Tests > Tests internes > Testeurs : créer une liste d'adresses (5 à 10 proches, 100 au maximum). Enregistrer, copier le lien de participation.
3. Créer une version, importer le `.aab`, notes de version (ci-dessous), publier sur le canal interne. Disponible en quelques minutes ; nom et fiche provisoires jusqu'à 48 h la première fois.
4. Envoyer le lien aux proches avec la fiche d'essai. Chacun accepte l'invitation puis installe depuis Play.
5. Android Auto : rien à cocher, l'opt-in se fait au premier envoi. Pas de revue en interne ; le test fermé produit seulement un avis, l'ouvert et la production bloquent.

Compte personnel créé après le 13/11/2023 : la production exige ensuite un test **fermé** de 12 testeurs pendant 14 jours d'affilée. Le test interne n'y compte pas. Un proche inscrit au test interne ne reçoit pas le fermé : le faire sortir du test interne avant de l'inscrire au fermé.

## Notes de version (proposition, 500 caractères max)

> Première version d'essai de VoltNav, GPS pour voiture électrique. Cherchez une adresse, indiquez votre voiture et sa batterie : VoltNav calcule le trajet avec les recharges et le niveau prévu à chaque étape. Les niveaux sont des estimations. La disponibilité des bornes n'est jamais garantie. À utiliser à l'arrêt pour préparer, puis en guidage comme un GPS habituel.

## Mise à jour

Nouveau bundle, versionCode supérieur, même canal : les proches reçoivent la mise à jour par Play, données conservées. Garder l'installation Play séparée des APK d'essai de Guillaume (signatures différentes : désinstaller l'APK debug avant).

## Limites connues à annoncer

Estimations de batterie sans OBD2 ; disponibilité des bornes incertaine ; pas de trafic en temps réel ; lieux absents d'OpenStreetMap introuvables ; Android Auto non validé en voiture.
