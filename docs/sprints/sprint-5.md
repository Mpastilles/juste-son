# Sprint 5 · Écouteurs et casques

**Statut : terminé, validé par Mathias le 19/12/2026.**

## Objectif
Rendre des écouteurs neutres à partir d'une mesure importée.

## Stories
- **US-14 · Importer une mesure d'écouteurs ou de casque** : CSV/TXT fréquence-dB, export REW,
  FRD ; rééchantillonnage sur la grille 1/48 d'octave, normalisation à 0 dB à 1 kHz ; cibles Harman
  intra 2019 (défaut écouteurs), Harman casque 2018 (défaut casques), champ diffus, plate.
- **US-15 · Importer un profil déjà calculé** : ParametricEQ.txt (Equalizer APO / AutoEq).
- **US-16 · Importer la calibration d'un micro** : .cal / .txt (type UMIK) appliqué aux mesures ;
  la bande corrigée s'élargit à 20 Hz–20 kHz.
- Le profil importé s'enregistre sur un appareil choisi dans « Mes appareils » (pas forcément
  connecté).

## Données de référence
- Courbes cibles : dépôt AutoEq (licence MIT, Jaakko Pasanen), avec attribution (D28).
- Mesures d'écouteurs AutoEq (oratory1990, etc.) : licence non précisée, donc **jamais embarquées
  ni versionnées** ; utilisées seulement en local pour la validation (`build/autoeq/`).

## Organisation
- Contrat : `dsp/.../ImportContract.kt` ; `MeasureMode.IMPORT` et cibles casque dans `TargetKind`.
- Moteur (sous-agent Opus) : lecteurs de fichiers, cibles, calcul de l'EQ casque, calibration micro
  dans la chaîne de mesure.
- Interface (sous-agent Sonnet) : écran d'import, choix de la cible et de l'appareil, gestion de la
  calibration, mentions AutoEq.

## Validation
La mesure AutoEq (oratory1990) des Sony WF-1000XM5 donne un profil proche de celui publié par
AutoEq, puis à l'écoute sur les écouteurs.

## Tests sur le téléphone (19/12/2026)
- Import de la mesure oratory1990 des WF-1000XM5 depuis le gestionnaire de fichiers : format
  détecté, Harman intra 2019 proposé, courbes et filtres affichés.
- Écoute en direct (ajoutée en cours de sprint à la demande de Mathias) : la différence entre
  Harman et plate s'entend tout de suite ; retour à l'état précédent si on quitte sans enregistrer.
- Cible retenue par Mathias : **Harman intra 2019**, enregistrée comme profil actif des WF-1000XM5
  (catégorie Écouteurs).
- Import du ParametricEQ.txt d'AutoEq en second profil : les deux profils sonnent pareil.

## Revue (19/12/2026)

### Livré
- Lecteur de fichiers : CSV/TXT fréquence-dB, REW, FRD, ParametricEQ.txt, calibration micro
  (UMIK, .cal) ; rééchantillonnage 1/48 d'octave, normalisation à 1 kHz, erreurs claires.
- Cibles AutoEq (MIT, attribuées) : Harman intra 2019, Harman casque 2018, variantes sans renfort
  de grave, champ diffus (GRAS KEMAR), plate.
- EQ casque à la manière d'AutoEq (plateaux 105 Hz / 10 kHz, 8 cloches, boost ≤ 6 dB).
- Écrans « Importer un profil » (avec écoute en direct) et « Réglages » (calibration, À propos).
- Calibration micro appliquée aux mesures ; correction 20 Hz–20 kHz si tous les points sont
  calibrés.
- 163 tests verts (91 `dsp`, 72 `app`). APK release ≈ 386 Ko, sans permission Internet.

### Validation
Mesure oratory1990 des WF-1000XM5 : notre profil s'écarte de celui publié par AutoEq de
0,19 dB rms sur 20 Hz–10 kHz (max 1,1 dB) et 0,26 dB rms sur 10–20 kHz. Confirmé à l'écoute.

### Points ouverts
- `ImportLogic.correctionOf` (interface) et `ImportedCorrection` (moteur) font la même chose :
  n'en garder qu'un.
- Calibration micro non testée sur le téléphone (pas de micro de mesure USB).
- La cible utilisée par AutoEq pour ce résultat n'est pas exactement Harman intra 2019
  (0,6 dB rms d'écart) : sans conséquence, la nôtre est la cible publiée.
