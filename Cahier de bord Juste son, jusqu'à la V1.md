# Cahier de bord : Juste son, jusqu’à la V1

Dec 18, 2026 · @Mathias

La V1 de Juste son se construit en 7 sprints (0 à 6), chacun validé par Mathias avant le code et à la livraison. Le sprint 0, le moteur de calcul, est déjà livré et attend sa validation. Aucun autre code n’est écrit avant la validation de ce cahier et du plan du sprint 1.

## Fonctionnement

- **Rôles** : Mathias décide (product owner) ; Claude planifie, code, teste et rend compte.
- **Début de sprint** : Claude propose l’objectif, les stories, le livrable et les tests ; Mathias valide.
- **Pendant le sprint** : une PR par story, avec le quoi et le pourquoi. Toute décision engageante est soumise avant d’être appliquée.
- **Fin de sprint** : revue du livrable sur le téléphone de Mathias, puis validation ou corrections. Courte rétrospective.
- **Traçabilité** : tout est dans le dépôt, dossier `docs/` (roadmap, backlog, risques, décisions, une fiche par sprint).

## Contraintes du projet

Ces contraintes s’appliquent à chaque sprint et sont vérifiées automatiquement quand c’est possible.

| Contrainte | Valeur | Vérification |
| --- | --- | --- |
| Taille de l’app | APK final de 5 Mo maximum (fixé par Mathias) | La CI mesure l’APK à chaque PR et échoue au-delà de 5 Mo |
| Vie privée | Aucun traceur, aucune télémétrie, ni Google Play Services ni Firebase, pas de permission Internet | Liste des dépendances et des permissions contrôlée à chaque PR ; analyse Exodus Privacy de chaque version publiée |
| Licence | GPL v3, code ouvert | En-tête de licence dans chaque fichier |
| Plateforme | Android seul, Android 9 minimum (proposé) | Essai sur le téléphone de Mathias à chaque sprint |
| Langage | Kotlin natif | — |
| Analyse | Pondération Z, filtres à phase minimale | Tests du moteur de calcul |

Avec 5 Mo, les trois options d’interface tiennent dans la limite, Jetpack Compose compris (2 à 4 Mo estimés). Les vues natives restent les plus légères (moins de 1 Mo).

## Vue d’ensemble

*Diagram: Sept sprints jusqu'à la V1, avec une décision clé après le sprint 1 (Roadmap · 7 sprints, 3 jalons)*

Le sprint 0 est livré. Le sprint 1 traite d’abord les deux risques qui peuvent changer le projet. Ensuite, chaque sprint ajoute une fonction utilisable, jusqu’à la V1.

## Détail des sprints

Chaque sprint précise son objectif, ce qui sera livré, comment Mathias le valide et les tests prévus. Les nombres de tests sont des prévisions, ajustées au plan de chaque sprint.

### Sprint 0 · Moteur de calcul (livré, à valider)

- **Objectif** : le calcul complet de la mesure et de la correction, testé sans téléphone.
- **Livré** : module de calcul en Kotlin pur, CI GitHub Actions.
- **Validation** : la CI est verte, et la revue du sprint montre chaque critère d’acceptation rempli.
- **Tests** : 27 tests unitaires, tous verts. Ils couvrent la FFT, le sweep, la déconvolution (système connu retrouvé à 0,5 dB près, latence de 100 à 200 ms, distorsion), le lissage, la moyenne spatiale, les filtres et le calcul de l’EQ (bornes, creux étroits, coupure basse). Une chaîne complète simulée va du sweep à la correction.

### Sprint 1 · Lever les deux risques majeurs

- **Objectif** : savoir sur ton téléphone si l’EQ global est possible et si le micro peut mesurer sans limiteur.
- **Livré** : une app de test avec 3 écrans : avertissement sur le bruit, test de l’EQ global, test du micro.
- **Validation** : tu entends l’EQ de test dans deux applis (ton lecteur de musique et YouTube, par exemple), et le test du micro affiche un verdict.
- **Tests unitaires** (environ 10) : génération des sons de test, calcul du verdict de linéarité, règle des 22 h à 7 h, refus de jouer sur casque.
- **Autres tests** : construction de l’APK en CI, taille sous 5 Mo, absence de permission Internet, essai sur ton téléphone.

### Sprint 2 · Mesurer une enceinte de bout en bout

- **Objectif** : mesurer 5 à 9 points, voir la courbe et l’EQ calculé.
- **Livré** : le parcours guidé de mesure, avec ses contrôles de qualité et l’écran des courbes (avant, correction, résultat attendu). Le mode voiture est inclus.
- **Validation** : tu mesures ton enceinte dans ta pièce, et deux mesures au même endroit donnent des courbes à moins de 1 dB l’une de l’autre.
- **Tests unitaires** (environ 15) : enchaînement des étapes de mesure, contrôles (saturation, bruit, cohérence), pondération des points, dessin de la courbe.
- **Tests d’intégration** : un enregistrement réel, rejoué depuis un fichier, traverse toute la chaîne de calcul.
- **Autres tests** : mesure de la dérive d’horloge Bluetooth, essai sur ton téléphone, taille et permissions.

### Sprint 3 · Appliquer et régler la correction

- **Objectif** : la correction s’applique à tout le son du téléphone et se règle.
- **Livré** : la correction active, le curseur d’intensité, le bouton avant / après, l’édition manuelle des filtres, la mesure de vérification et l’export Equalizer APO.
- **Validation** : la mesure de vérification montre une courbe plus proche de la cible qu’avant correction.
- **Tests unitaires** (environ 12) : conversion des filtres pour Android, intensité, export, édition des filtres.
- **Autres tests** : écoute dans plusieurs applis, latence non perçue, aucun écrêtage à volume maximal.

### Sprint 4 · Profils par appareil Bluetooth

- **Objectif** : chaque appareil a son profil, chargé tout seul.
- **Livré** : la liste des appareils et leurs catégories, la bascule automatique, la notification pour un nouvel appareil.
- **Validation** : en passant de ton enceinte à tes écouteurs, le bon profil se charge en moins de 2 secondes, app fermée.
- **Tests unitaires** (environ 10) : choix du profil selon l’appareil, appareil inconnu, deux appareils du même modèle.
- **Tests d’intégration** : enregistrement et relecture des profils.
- **Autres tests** : téléphone redémarré, mode économie de batterie, essai sur ton téléphone.

### Sprint 5 · Écouteurs et casques

- **Objectif** : rendre des écouteurs neutres à partir d’une mesure importée.
- **Livré** : l’import CSV, REW, FRD, ParametricEQ et calibration de micro, avec les cibles Harman et champ diffus.
- **Validation** : un fichier AutoEq de tes écouteurs donne un profil proche de celui publié par AutoEq.
- **Tests unitaires** (environ 15) : un jeu de fichiers d’exemple par format, fichiers mal formés, rééchantillonnage, cibles.
- **Autres tests** : import depuis le gestionnaire de fichiers du téléphone.

### Sprint 6 · V1 publiable

- **Objectif** : une version signée, testée et prête pour F-Droid.
- **Livré** : l’APK signé publié sur GitHub, le dossier F-Droid, la notice d’utilisation.
- **Validation** : au moins 3 testeurs sur des téléphones de marques différentes, et aucun traceur détecté par Exodus Privacy.
- **Tests** : la suite complète, construction reproductible, analyse Exodus Privacy, taille finale, essais multi-téléphones.

## Stratégie de test

Chaque PR passe automatiquement les contrôles des niveaux 1 à 3. Le niveau 4 se fait à chaque fin de sprint, et le niveau 5 à chaque version publiée.

| Niveau | Quoi | Quand | Qui |
| --- | --- | --- | --- |
| 1. Tests unitaires | Chaque calcul et chaque règle, avec des signaux simulés (une enceinte et une pièce connues) | À chaque PR, en CI | Claude |
| 2. Tests d’intégration | La chaîne complète sur de vrais enregistrements rejoués depuis des fichiers | À chaque PR à partir du sprint 2 | Claude |
| 3. Contrôles automatiques | Taille de l’APK (5 Mo max), liste des permissions (pas d’Internet), liste des dépendances | À chaque PR | CI |
| 4. Essai sur téléphone | Le livrable du sprint utilisé en vrai, avec une enceinte Bluetooth | En fin de sprint | Mathias, guidé par une check-list |
| 5. Vie privée | Analyse Exodus Privacy de l’APK | À chaque version publiée | Claude, résultat montré à Mathias |

Prévision : environ 90 tests automatiques à la V1, contre 27 aujourd’hui. Une règle de calcul sans test n’est pas considérée comme terminée.

## Risques et points de décision

Les deux risques qui peuvent changer le projet sont traités au sprint 1, pour adapter le plan tôt si besoin.

| Risque | Gravité | Traité au | Si ça échoue |
| --- | --- | --- | --- |
| L’EQ ne peut pas s’appliquer à tout le son du téléphone (pas d’API Android officielle) | Forte | Sprint 1 | Correction limitée aux lecteurs compatibles ; décision de Mathias sur la suite |
| Le limiteur du micro ne se coupe pas | Forte | Sprint 1 | Mesure à volume modéré avec avertissement, ou micro USB |
| Micro interne imprécis au-dessus de 5 kHz | Moyenne | Déjà traité (sprint 0) | Correction limitée de 40 Hz à 5 kHz |
| Dérive d’horloge entre le téléphone et l’enceinte | Moyenne | Sprint 2 | Compensation dans le calcul |
| Bascule automatique bloquée par les économies de batterie | Moyenne | Sprint 4 | Service au premier plan |
| Licence des données AutoEq non précisée | Forte | Sprint 5 | Import de fichier par l’utilisateur seulement |
| Diversité des téléphones Android | Forte | Sprint 6 | Appel à testeurs avant la V1 |

**Points de décision** : en fin de sprint 1, Mathias décide de la suite selon les résultats des deux tests. En fin de sprint 3, l’app est utilisable au quotidien pour une enceinte : c’est le premier jalon d’usage réel.

## Décisions en attente de Mathias

| N° | Question | Recommandation |
| --- | --- | --- |
| — | Valider le livrable du sprint 0 | Valider |
| — | Valider le plan du sprint 1 | Valider |
| D9 | Aucune bibliothèque externe pour le calcul | Oui |
| D10 | Licence « GPL v3 ou ultérieure » ou « GPL v3 seulement » | Ou ultérieure |
| D13 | Valeurs des courbes cibles (pièce −0,8 dB par octave, voiture +6 dB sous 100 Hz) | Garder pour l’instant, ajuster à l’écoute au sprint 3 |
| D16 | Interface : vues natives, AppCompat ou Compose | Vues natives (moins de 1 Mo) |
| D17 | Android 9 minimum | Oui |
| D18 | Seulement des bibliothèques AndroidX libres, sans Google Play Services | Oui |
| D19 | Aucune permission Internet | Oui |
| D20 | APK de 5 Mo maximum, contrôlé par la CI | Fixé par Mathias |

Infos nécessaires pour le sprint 1 : le modèle de ton téléphone et sa version d’Android, et une enceinte Bluetooth pour la démo.
