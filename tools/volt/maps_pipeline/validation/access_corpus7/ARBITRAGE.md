# Arbitrage du relevé du corpus 7

Relevé fait avant toute mesure, selon CONSIGNE_RELEVE.md. Orthophoto IGN au bureau, sans terrain.

- Première annotation : les 400 sites, en 4 lots de 100, chacun relevé par une session séparée
  (`annotations/annotation1_400.tsv`).
- Seconde annotation : les 200 sites complexes, en 2 lots, par des sessions distinctes sans accès à la première
  (`annotations/annotation2_complexes_200.tsv`).

## Accord entre annotateurs (200 sites complexes)

Statut (entrée, pin faux, non identifié, sans accueil) : même statut pour 185 sites sur 200, kappa de Cohen = 0,78.

| Annotation 1 \ Annotation 2 | entrée | pin faux | non identifié | sans accueil |
|---|---|---|---|---|
| entrée | 155 | 1 | 0 | 0 |
| pin faux | 1 | 18 | 1 | 0 |
| non identifié | 7 | 2 | 7 | 2 |
| sans accueil | 1 | 0 | 0 | 5 |

Accès : sur les 155 sites où les deux annotateurs voient une entrée, 150 partagent au moins un accès à moins de
30 m.

## Règles d'arbitrage (posées avant toute mesure)

1. Statut et accès communs : on garde la ligne de la première annotation.
2. Statut différent : décision écrite ci-dessous, avec confiance basse. Un établissement non identifié avec
   certitude par l'un des deux reste non identifié ; un pin à plus de 100 m de l'établissement est un pin faux ; une
   activité à domicile ou une entreprise sans accueil est notée sans accueil.
3. Les deux voient une entrée mais aucun accès commun à 30 m : on garde l'union des accès des deux annotateurs,
   avec confiance basse. Le critère devient ainsi un peu plus tolérant sur ces 5 sites, ce qui est publié.
4. Témoins : une seule annotation, comme prévu.

## Décisions

| Site | Désaccord | Annotation 1 | Annotation 2 | Décision | Motif |
|---|---|---|---|---|---|
| irve:FRLMSE1234637249 | statut | pin_faux | client?:D15 | pin_faux | site possible à 130 m du pin : pin hors site |
| irve:FRLDLPLFR3425EVCP | statut | non_identifie | client?:L12 | non_identifie | borne non localisable |
| irve:FRZP1PEAC57784 | statut | non_identifie | client?:L13 | non_identifie | hôtel non identifié |
| irve:Non concerné | statut | non_identifie | client?:K10 | non_identifie | borne de particulier, accès non déterminable |
| vn:FR-93:0016900 | statut | non_identifie | pin_faux | pin_faux | aucun grand magasin pour les deux annotateurs |
| vn:FR-31:0021012 | statut | non_identifie | pin_faux | pin_faux | aucun centre commercial pour les deux annotateurs |
| vn:FR-04:0001801 | statut | non_identifie | client?:K15;client?:M11 | non_identifie | magasin non identifié avec certitude |
| vn:FR-49:0004603 | statut | pas_client | client?:N11 | pas_client | entreprise classée hypermarché à tort, accueil public incertain |
| vn:FR-31:0025460 | statut | non_identifie | client?:L13 | non_identifie | entreprise non identifiée |
| vn:FR-49:0007567 | statut | non_identifie | client?:L11 | non_identifie | aucune station visible (chantier) |
| vn:FR-74:0016361 | statut | non_identifie | client?:Q8 | non_identifie | station Auchan non identifiée |
| vn:FR-74:0005661 | statut | pin_faux | non_identifie | pin_faux | maison et jardin, aucune station |
| vn:FR-2B:0005221 | statut | urbain:L12 | pin_faux | non_identifie | aucune pompe visible |
| vn:FR-56:0026326 | statut | non_identifie | pas_client | pas_client | activité à domicile |
| vn:FR-2B:0009045 | statut | non_identifie | pas_client | pas_client | activité à domicile |
| vn:FR-93:0011409 | accès | client?:V9 | client?:G15 | client?:V9;client?:G15 | union, confiance basse |
| vn:FR-93:0014805 | accès | client?:L12 | client?:Q17 | client?:L12;client?:Q17 | union, confiance basse |
| vn:FR-04:0003949 | accès | client?:G22 | client?:J10 | client?:G22;client?:J10 | union, confiance basse |
| vn:FR-93:0033224 | accès | client?:O10 | client?:L11 | client?:O10;client?:L11 | union, confiance basse |
| vn:FR-04:0003060 | accès | client:N12;client?:L10 | client?:N6 | client:N12;client?:L10;client?:N6 | union, confiance basse |

## Relevé final (corpus7_verified.tsv)

| Statut | Sites |
|---|---|
| Accès relevé | 316 |
| Non identifiable | 31 |
| Pin faux | 28 |
| Sans accueil client | 25 |

Confiance : haute 18, moyenne 254, basse 128.

Le relevé n'est plus modifié après ce commit.
