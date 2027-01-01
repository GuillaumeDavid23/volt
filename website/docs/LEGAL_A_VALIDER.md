# Points à valider ou à fournir avant publication

> État au 18/12 soir : voir SYNTHESE_JURIDIQUE.md (réglé, technique, décision de Guillaume). La liste ci-dessous est la liste d'origine.

Date : 18/12/2026. Concerne les brouillons `website/src/content/legal/confidentialite.md`, `cgu.md`, `mentions-legales.md` et les données `website/src/content/data/*.json`. Chaque point est aussi signalé dans le texte par `<mark data-validate>`. Rien ici n'est un avis juridique : une relecture par un juriste reste recommandée avant une diffusion publique ou une offre payante.

## A. Bloquant pour Google Play (même en test interne ou fermé)

1. **Licence des cartes Organic Maps.** Les fichiers de cartes viennent de leurs serveurs, sous leur licence de données : pour une application rebaptisée, il faut leur accord écrit et la mention « © OpenStreetMap and Organic Maps » sur la carte, dans À propos et le menu. La mention n'est pas encore sur la carte ni dans le menu Plus. Source : `docs/volt/PLAY_INTERNAL_TEST_PREP.md` §2. Décision : demander l'accord ou produire ses propres cartes.
2. **Éditeur OpenStreetMap (P1).** Il utilise les identifiants OAuth de l'application Organic Maps et signe « created_by = Organic Maps » : usurpation d'identité au sens de Google Play, mot de passe tiers saisi dans l'app, et question de la suppression de compte. Recommandation de l'audit : le retirer. Selon la décision, supprimer ou garder la sous-section « Éditeur OpenStreetMap » de la politique et adapter le formulaire Sécurité des données.
3. **URL publique de la politique de confidentialité et contact.** Google Play exige un lien actif, public, non géorestreint (pas un PDF), saisi dans la Play Console **et** accessible dans l'application, avec un contact de confidentialité et le nom de l'entité de la fiche (Hexoria). Choisir l'URL définitive et ajouter le lien dans l'application (À propos ou Réglages).
4. **Adresse de contact VoltNav.** Aucune n'existe (`SUPPORT_MAIL` vide). Créer une adresse (confidentialité et support) ou confirmer l'usage de contact (arobase) hexoria.fr. Les brouillons gardent la forme protégée.
5. **Formulaire Sécurité des données.** Dispensé tant que l'app n'est que sur le canal de test interne, obligatoire dès le test fermé. À déclarer : position approximative, collectée et **partagée** (MET Norway), non éphémère ; obligatoire tant que P4 n'est pas fait. Si l'éditeur OSM reste : e-mail, identifiant, contenu généré, partagés. Base : audit Play §7.
6. **Météo optionnelle (P4).** Ajouter ou non un interrupteur « Météo en ligne ». La politique (sections 6 et 7) et le formulaire en dépendent.
7. **HTTPS intégral (P2).** Le HTTP est autorisé dans `network_security_config.xml`. Tant que ce n'est pas corrigé, ne pas écrire « tout est chiffré » ; la politique dit seulement que toutes les connexions utilisées sont en HTTPS.
8. **Configuration à distance d'Organic Maps (P3).** Leur serveur peut modifier des réglages et afficher un encart de dons dans la fiche d'un lieu. À couper ou à mentionner (c'est mentionné dans la politique, section 6).
9. **Liens de partage `omaps.app`** et commandes de débogage cachées dans la recherche (`?emulateJavaCrash`, `?map-download-server:`…) actives en release : à retirer ou à assumer (`PLAY_INTERNAL_TEST_PREP.md` §3, audit P2).
10. **Capture réseau** de l'APK googleRelease sur le téléphone avant soumission, pour confirmer l'inventaire des flux sur lequel repose la politique (audit §9.5).
11. **Divulgation Google Play services (localisation).** Confirmer ce que déclare Google pour `play-services-location` (politique section 4).

## B. Mentions légales

12. **Identité de l'éditeur** à confirmer par un extrait Kbis ou RNE récent : dénomination, forme, capital (100 €), siège, RCS Amiens 989 103 247, SIRET 989 103 247 00015, TVA FR19989103247, téléphone 03 22 29 00 38, directeur de la publication Guillaume David. Ces données viennent des mentions publiées sur hexoria.fr, non vérifiées au registre.
13. **Hébergeur.** Entité contractante (IONOS SE, Montabaur, ou IONOS Cloud S.L.U., Espagne) à lire sur le contrat ou la facture ; **ajouter le numéro de téléphone de l'hébergeur**, exigé par la loi.
14. **Référence légale.** Depuis la loi SREN (loi n° 2024-449 du 21 mai 2024), les mentions d'identification de l'éditeur sont à l'article 1-1 de la LCEN et les sanctions à l'article 1-2 (l'ancien « article 6 III » cité dans la demande n'est plus le bon numéro). Ne pas citer d'article dans la page tant que ce n'est pas vérifié sur Légifrance.
15. **Marque VoltNav** : déposée ou non ? Adapter la phrase de propriété intellectuelle des CGU.

## C. Politique de confidentialité

16. **Délégué à la protection des données** : confirmer qu'aucun n'est désigné.
17. **Base légale de la météo** : intérêt légitime (recommandé si un interrupteur existe) ou exécution du service.
18. **Durée de conservation des journaux Caddy** du serveur du site (proposition : 30 jours au plus) : vérifier la configuration réelle (rotation des journaux) et l'inscrire.
19. **Durée de conservation des rapports et messages** envoyés volontairement à Hexoria (proposition : 12 mois au plus ou jusqu'à la correction).
20. **Transferts hors UE** : GitHub et Hugging Face (États-Unis) reçoivent l'IP lors du téléchargement de la voix Natural ; vérifier leur certification au Data Privacy Framework UE–États-Unis. Vérifier aussi la localisation des serveurs de cartes Organic Maps (Pays-Bas, Royaume-Uni d'après le code).
21. **Télémétrie de test** : la décrire dans la politique publique (choix actuel, par transparence) ou dans un document remis aux seuls testeurs. Dans les deux cas, rédiger la notice remise aux testeurs avant activation.
22. **Mineurs** : l'application n'étant pas destinée aux enfants, choisir la tranche d'âge cible dans la Play Console en cohérence.

## D. CGU

23. **Clause de responsabilité** (section 10) : faire relire au regard des clauses abusives (Code de la consommation, L212-1 et R212-1) ; elle n'exclut pas la faute lourde ni les dommages corporels.
24. **Médiation de la consommation** : obligatoire pour un professionnel qui vend à des consommateurs (Code de la consommation, L612-1 et suivants). À apprécier tant que l'app est gratuite ; obligatoire avant toute offre payante (adhésion à un médiateur, coordonnées dans les CGU). Des conditions de vente distinctes seront alors nécessaires.
25. **Juridiction** pour les utilisateurs professionnels (tribunaux d'Amiens ou non).
26. **Licences à compléter** : licence exacte des données Bison Futé ; version CC BY-SA d'OBDb ; lien vers les textes de licence.
27. **OBDb** demande à être prévenu avant une diffusion publique : le faire avant la publication de l'app ou d'un site qui cite ses données.
28. **Voix « Estelle » (Kyutai)** : confirmation des droits de la locutrice, y compris pour une version payante (courriel préparé, non envoyé ; `docs/volt/licenses/VOLTNAV_NATURAL.md`).
29. **Tarifs de péage** : jeu de données extrait par un particulier, non officiel ; décider si on le garde pour une diffusion publique.
30. **Liens internes** `/legal/confidentialite` et `/legal/cgu` dans les brouillons : à aligner sur les routes réelles du site.

## E. Contenus du site (données)

31. **Alpha 1** : la demande la date du 16/12 ; le dépôt montre une préversion le 15/12 (`v0.1.0-alpha.1`) puis l'APK « Alpha privée » du 16/12. `versions.json` retient le 16/12 et mentionne la préversion du 15/12 : à confirmer.
32. **Mode d'accès au test privé** : la FAQ dit qu'il n'y a pas d'inscription ouverte. À changer si un formulaire externe ou une adresse est prévu (le site, lui, n'a pas de formulaire).
33. **Statuts `teste-reel`** de `features.json` : relire chaque ligne (ils reposent sur les premiers comptes rendus d'essai) et les mettre à jour après le prochain essai.

## Sources réglementaires consultées (18/12/2026)

- Google Play, Sécurité des données (exemption du test interne, obligation dès le test fermé, traitement éphémère, transferts initiés par l'utilisateur, adresse IP) : <https://support.google.com/googleplay/android-developer/answer/10787469?hl=en>
- Google Play, règlement Données utilisateur (contenu de la politique, emplacement Console et application, divulgation visible, suppression de compte) : <https://support.google.com/googleplay/android-developer/answer/10144311>
- Google, divulgations des services Google Play (cité par l'audit) : <https://developers.google.com/android/guides/play-data-disclosure>
- Service-public, mentions obligatoires sur le site internet d'une entreprise (LCEN art. 1-1, 1-2, 6 et 19 ; hébergeur : nom, adresse, téléphone) : <https://entreprendre.service-public.gouv.fr/vosdroits/F37351>
- Service-public, cookies et traceurs (loi Informatique et Libertés, art. 82) : <https://entreprendre.service-public.gouv.fr/vosdroits/F31228>
- CNIL, plaintes en ligne : <https://www.cnil.fr/fr/plaintes>
- Médiation de la consommation, obligations des professionnels : <https://www.economie.gouv.fr/mediation-conso/vous-etes-un-professionnel/vos-principales-obligations> et <https://entreprendre.service-public.gouv.fr/vosdroits/F33338> (trouvées par recherche, non lues en entier)
- RGPD, articles 6 (bases légales), 12 (délai d'un mois), 13 (information), 15 à 21 (droits), 77 (réclamation) : texte officiel sur EUR-Lex, règlement (UE) 2016/679, à citer depuis <https://eur-lex.europa.eu/eli/reg/2016/679/oj> (non relu pour ce brouillon).
- Audit interne : `/mnt/project-files/audit-play/AUDIT_CONFIDENTIALITE_PLAY.md` (googleRelease, commit `89449aa6`).
