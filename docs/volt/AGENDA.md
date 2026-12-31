# Rendez-vous de l'agenda comme destinations

Demande de Guillaume du 31/12/2026 : lire l'agenda du téléphone et, quand un rendez-vous a un lieu noté, y aller directement.

**État : codé, tests automatiques sur ordinateur. Essai sur émulateur écrit (`tools/volt-e2e/scenarios/agenda.sh`, agenda inventé), résultat dans `VALIDATION_6.3.md`. Jamais essayé sur téléphone, avec un vrai agenda.**

## Ce que voit le conducteur

- Volet d'accueil, rubrique « Rendez-vous » : les 3 prochains événements qui ont un lieu, sur 14 jours. Avant l'autorisation, une seule ligne la demande, avec « Masquer » pour ne plus la voir.
- Barre de la carte : un raccourci vers le prochain rendez-vous, 12 heures avant et jusqu'à sa fin.
- Un appui prépare le trajet. Avec le planificateur 6.3 allumé, l'arrivée demandée est l'heure du rendez-vous ; un événement commencé ou d'une journée entière part de maintenant.
- Réglages, Données et confidentialité, « Rendez-vous de l'agenda » : éteint, l'agenda n'est plus lu.

## Trouver le lieu

`AppointmentPlace.parse` lit le champ « lieu » (jamais le titre ni la description) :

| Lieu noté | Suite |
|---|---|
| Coordonnées (`50.2910, 2.7775`) | trajet direct |
| Adresse avec un numéro (`25 rue du Marechal Leclerc 62000 Arras`) | cherchée dans les cartes et les adresses du téléphone |
| Nom seul (`Mairie d'Arras`) | la recherche s'ouvre avec ce texte |
| Visioconférence, lien, numéro de téléphone, vide | rendez-vous non proposé |

Le trajet ne s'ouvre directement que si un résultat a **le même numéro, la même rue et la même commune** (`AppointmentMatch.sure` : « 12 » n'est pas « 12 bis », « rue » n'est pas « avenue »). Sinon la recherche s'ouvre avec l'adresse et le conducteur choisit : jamais de trajet sur une supposition.

## Confidentialité

- `READ_CALENDAR`, lecture seule, demandée seulement par l'appui sur la ligne du volet. Après deux refus, la ligne ouvre les réglages Android de l'application.
- Rien n'est enregistré, écrit au journal ni ajouté à la télémétrie. Un trajet préparé suit les règles de tout trajet : son nom (le titre du rendez-vous) reste sur le téléphone, comme dans « Mes trajets ».
- La recherche automatique de l'adresse reste sur le téléphone. Si elle ne suffit pas et que la recherche s'ouvre, le texte de l'adresse part au service en ligne **seulement si** le conducteur a allumé « Recherche sur Internet ».
- Google Play : autorisation « dangereuse » ordinaire, sans formulaire de déclaration ([règle Google](https://support.google.com/googleplay/android-developer/answer/16558241?hl=en), lue le 31/12/2026). À faire **avant** de publier une version qui la contient : la dire dans la politique de confidentialité et dans la fiche.

## Limites

- Seuls les agendas affichés sur le téléphone sont lus.
- Une adresse sans type de voie (« 12 Grand-Place ») ou sans commune ouvre la recherche.
- Rien dans Android Auto ni sur iPhone. Les règles sont dans `libs/ev` (`fr.hexoria.volt.ev.agenda`), sans dépendance Android.
