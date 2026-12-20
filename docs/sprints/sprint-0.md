# Sprint 0 · Moteur de calcul

**Statut : livré, en attente de validation par Mathias.**

Ce sprint a été réalisé avant la mise en place de la méthode agile : son plan n'a pas été validé à
l'avance. Les choix faits sont listés dans le journal (D8 à D15) pour validation.

## Objectif
Disposer du calcul complet de la mesure et de la correction, testé sans téléphone.

## Livré
- Module `dsp` en Kotlin pur ([README](../../README.fr.md) pour le détail des fichiers).
- 27 tests automatiques, tous verts.
- CI GitHub Actions qui lance les tests à chaque push et chaque PR.

## Critères d'acceptation
| Story | Critère | Résultat |
| --- | --- | --- |
| US-01 | CA1 : système connu retrouvé à 0,5 dB près (30 Hz–18 kHz) | OK, test `retrouveLaReponseDUnSystemeConnu` |
| US-01 | CA2 : indépendant de la latence | OK, latences de 100 à 200 ms testées |
| US-01 | CA3 : distorsion harmonique écartée | OK, test `ignoreLaDistorsionHarmonique` |
| US-07 | CA1 : bornes des filtres et des gains | OK, vérifié dans chaque test de calcul |
| US-07 | CA2 : pas de boost sur creux étroit, sous la coupure, ni où les points divergent | OK, 3 tests dédiés |
| US-07 | CA3 : préampli ; bande 40 Hz–5 kHz sans calibration | OK |
| US-07 | CA4 : cibles pièce, plate, voiture | OK, valeurs à valider (D13) |
| US-07 | CA5 : affichage des courbes | Non, prévu au sprint 2 (écran) |

## Définition de « terminé »
- Essai sur téléphone : sans objet, calcul pur.
- Sans traceur : aucune dépendance externe.
- Journal : à jour (D8 à D15).
- Écart : le code a été poussé directement sur `main` (dépôt vide), sans PR ni revue préalable.

## Comment vérifier
- CI : onglet Actions du dépôt, workflow « CI ».
- En local : `./gradlew :dsp:test` (JDK 17+).

## Rétrospective
- À changer : valider le plan avant de coder, une PR par fonctionnalité. Mis en place à partir du sprint 1.
- À garder : tester le calcul par simulation d'une enceinte et d'une pièce connues.
