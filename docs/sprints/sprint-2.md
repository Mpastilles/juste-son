# Sprint 2 · Mesurer une enceinte de bout en bout

**Statut : terminé, validé par Mathias le 19/12/2026.** (Lancé le 18/12/2026.)

## Objectif
Mesurer 5 à 9 points autour de la place d'écoute, voir la courbe moyenne et l'EQ calculé.

## Stories
- **US-04 · Mesurer un point** : bruit de fond 2 s, 2 sweeps, contrôles (saturation, signal sur
  bruit, cohérence des sweeps, variation du bruit), point à refaire avec la raison.
  Révisé sur les premières mesures réelles : le « 40 dB en large bande » de la spec était mal posé
  (la déconvolution élimine l'essentiel du bruit). Critère retenu : RSB par fréquence ≥ 20 dB après
  déconvolution sur 100 Hz–5 kHz ; cohérence des sweeps à 1 dB sur la même bande.
- **US-05 · Mesure guidée en plusieurs points** : schéma des positions, progression, poids par
  point, courbe moyenne et zone d'écart.
- **US-06 · Mode voiture** : conditions de mesure, conducteur et passager, 3 points chacun.
- **US-07 · Écran du résultat** : courbes avant, cible, correction et résultat attendu ; liste des
  filtres ; choix de la cible (pièce, plate, voiture).

## Apports de la revue du sprint 1
- Sweep joué à −18 dBFS crête par défaut (la Bose compresse de 0,6 dB à −12 dBFS), réglable.
- Contrôle de niveau avant la première mesure : le micro doit capter le son entre environ −30 et
  −15 dBFS, et la chaîne doit être linéaire au niveau du sweep.
- Dérive d'horloge Bluetooth mesurée (risque R4).

## Organisation
- Contrat partagé : `app/.../measure/MeasureContract.kt`.
- Moteur acoustique (sous-agent Opus) : analyse d'un point, contrôles, dérive d'horloge, analyse
  multipoint et EQ, mesure audio sur le téléphone, test d'intégration sur enregistrement rejoué.
- Interface (sous-agent Sonnet) : parcours guidé, schéma des positions, écran des courbes.

## Validation
Tu mesures ta Bose dans ta pièce ; deux mesures au même endroit donnent des courbes à moins de
1 dB l'une de l'autre (de 100 Hz à 5 kHz, lissées au 1/6 d'octave).

## Revue (19/12/2026)

### Livré
- Parcours guidé complet : préparation (pièce ou voiture, cible, 5 à 9 points), contrôle de niveau,
  mesure point par point sur un schéma des positions avec poids, écran du résultat (courbes avant,
  cible, correction, résultat attendu ; liste des filtres ; choix de la cible).
- Moteur de mesure : bruit de fond, 2 sweeps exponentiels à −18 dBFS, déconvolution régularisée,
  RSB par fréquence, cohérence des sweeps tenant compte du bruit (D23), saturation, variation du
  bruit ; moyenne spatiale pondérée, écart entre points, calcul de l'EQ.
- Consigne « téléphone posé sur un support, pas en main » à la préparation et à chaque point (D24).
- 88 tests verts (58 `dsp`, 30 `app`), dont le rejeu de 15 enregistrements réels du téléphone.
  APK release : 205 Ko.

### Vérifié sur le téléphone (Ulefone Armor X31 Pro, Bose Solo en A2DP)
- Répétabilité sur support, deux mesures au même point sans toucher le téléphone : rms 0,31 dB,
  au pire 1,05 dB à 446 Hz (1/6 d'octave, 100 Hz–5 kHz). Critère jugé atteint par Mathias.
- Téléphone tenu en main : rms 1,9 dB, au pire 6,3 dB, points refusés → consigne D24.
- Analyse d'un point en 0,5 à 0,7 s ; horloges de capture stables (< 10 ppm).
- Le lien Bluetooth joue à une cadence apparente de +2 200 à +3 000 ppm (tampon de l'enceinte) ;
  sans effet mesurable sur la réponse, donc pas de compensation (risque R4 suivi).

### Restes et points ouverts
- Le mode voiture n'a pas été essayé en voiture.
- `measure/MeasureAudio` duplique une partie de `audio/` : à fusionner.
- Le commentaire de `sweepMismatchDb` dans le contrat est à aligner sur D23.
- L'EQ calculé n'est pas encore appliqué ni enregistré par enceinte (sprints suivants).
