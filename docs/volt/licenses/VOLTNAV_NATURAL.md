# Licences VoltNav Natural : inventaire, release, échanges avec Kyutai

Référence des droits pour la voix intégrée VoltNav Natural. L'audit détaillé est dans `../reviews/GLOBAL_REVIEW_NATURAL.md` (section « Audit avant publication »).

## Qui distribue quoi

| Élément | Distribué par VoltNav ? | Où l'utilisateur l'obtient | Licence |
|---|---|---|---|
| Graphes ONNX int8 + `model.json` | **oui**, pré-release GitHub `voltnav-natural-fr6-1` (16/12/2026) | release VoltNav | CC BY 4.0 (œuvre dérivée des poids Kyutai), `model.json` Apache 2.0 |
| `tokenizer.json` | non | Hugging Face, dépôt Kyutai, révision `8843db76` | CC BY 4.0 |
| Voix « Estelle » (`estelle.safetensors`) | **non** : ni dans la release, ni dans l'APK, ni dans le dépôt | Hugging Face, dépôt Kyutai, révision `0fc18535` | CC0 selon le README de `kyutai/tts-voices` |
| ONNX Runtime 1.28.0 | oui, dans l'APK | APK | MIT |
| Portage Kotlin de `pocket-tts` | oui, dans l'APK | APK | MIT (© Kyutai) |

## Conformité de la pré-release `voltnav-natural-fr6-1` (vérifiée le 16/12/2026)

- Contenu servi par GitHub : `model.json`, `text_embed.int8.onnx`, `lm_step.int8.onnx`, `flow.int8.onnx`, `mimi_decoder.int8.onnx`, `SHA256SUMS`, `ATTRIBUTION.txt`. Pas de voix ni d'audio.
- Les 5 fichiers retéléchargés depuis GitHub passent `sha256sum -c SHA256SUMS` (et correspondent à `NaturalPacks.kt`).
- Les notes et `ATTRIBUTION.txt` remplissent les conditions de CC BY 4.0 : auteur (Kyutai), lien vers la licence, mention des modifications (conversion ONNX, int8), révision source.
- Conclusion : la release ne redistribue que des fichiers sous CC BY 4.0 correctement crédités. **Elle ne dépend pas de la réponse de Kyutai sur Estelle** et peut rester en ligne.

Ce que la question Estelle touche : l'app télécharge la voix chez Kyutai puis l'utilise pour parler. CC0 couvre le droit d'auteur ; reste à confirmer l'accord de la locutrice pour un usage dans une app gratuite ou payante (droits de la personnalité). En cas de réponse négative ou réservée : désactiver le téléchargement d'Estelle dans l'app (une seule ligne dans `NaturalPacks.kt`), garder la release, choisir une autre voix sous licence claire.

## Demande à Kyutai (brouillon, NON envoyé)

- **À** : contact@kyutai.org (adresse générale indiquée sur kyutai.org)
- **Objet** : Pocket TTS, voix « estelle » : confirmation des droits pour une application de navigation (gratuite puis payante)

> Bonjour,
>
> Je développe VoltNav, une application de navigation pour véhicules électriques (Android, fork d'Organic Maps, code sous licence Apache 2.0 : https://github.com/GuillaumeDavid23/volt). Nous intégrons Pocket TTS en français pour les consignes vocales, entièrement hors ligne et sans clonage vocal :
>
> - poids `kyutai/pocket-tts-without-voice-cloning`, `languages/french` (CC BY 4.0), convertis par nos soins en ONNX et quantifiés en int8, publiés avec attribution : https://github.com/GuillaumeDavid23/volt/releases/tag/voltnav-natural-fr6-1 ;
> - voix « estelle » : l'application télécharge `languages/french/embeddings/estelle.safetensors` depuis votre dépôt Hugging Face (révision 0fc18535) ; nous ne la redistribuons pas. Le README de `kyutai/tts-voices` indique que les enregistrements de `unmute-prod-website` (dont `developpeuse-3.wav`, source d'Estelle) sont vos propres enregistrements utilisables en CC0.
>
> Avant de diffuser l'application plus largement, pourriez-vous nous confirmer que :
>
> 1. la voix « estelle » peut être utilisée pour générer les consignes vocales d'une application gratuite, puis d'une version payante (abonnement ou achat) ;
> 2. la personne enregistrée a donné son accord pour cette réutilisation, y compris commerciale ;
> 3. nous pourrions, si nécessaire, redistribuer nous-mêmes `estelle.safetensors` (avec notre paquet de modèles) plutôt que de la télécharger depuis votre dépôt ;
> 4. la conversion ONNX + int8 des poids et sa publication sur GitHub avec le crédit « Pocket TTS par Kyutai, CC BY 4.0, converti par VoltNav » vous conviennent, ou s'il existe une formulation d'attribution que vous préférez.
>
> L'application respecte votre politique d'usage : pas de clonage, pas d'imitation d'une personne, audio présenté comme voix de synthèse.
>
> Merci pour Pocket TTS et pour la publication ouverte de ces modèles.
>
> Bien cordialement,
> Guillaume David — VoltNav

## Trace des échanges

| Date | Sens | Canal | Résumé | Décision |
|---|---|---|---|---|
| 16/12/2026 | — | — | Brouillon préparé, **non envoyé** (en attente de Guillaume) | Release maintenue (CC BY 4.0 seulement) |

À l'arrivée de la réponse : ajouter une ligne ici (date, auteur côté Kyutai, résumé fidèle, citation des passages qui accordent ou refusent), archiver le courriel complet dans les fichiers privés du projet (`voltnav-natural/kyutai/`), et reporter la décision dans `../reviews/GLOBAL_REVIEW_NATURAL.md`.
