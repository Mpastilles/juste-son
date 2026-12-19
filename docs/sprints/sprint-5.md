# Sprint 5 · Écouteurs et casques

**Statut : lancé par Mathias le 19/12/2026 (« passe au sprint 5 »).**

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
