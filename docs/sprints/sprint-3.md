# Sprint 3 · Appliquer et régler la correction

**Statut : terminé le 19/12/2026, en attente de validation par Mathias.**

## Objectif
La correction s'applique à tout le son du téléphone et se règle.

## Stories
- **US-08 · Appliquer la correction** : depuis l'écran du résultat, « Appliquer » enregistre la
  correction et l'active sur tout le son (DynamicsProcessing, session 0), via le service au premier
  plan. Elle reste active après fermeture de l'app. La mesure d'étalonnage se fait toujours
  correction contournée.
- **US-09 · Régler** : curseur d'intensité 0–100 %, bouton avant / après (contournement immédiat),
  activer / désactiver.
- **US-10 · Éditer les filtres** : liste modifiable (type, fréquence, gain, Q), ajout, suppression,
  courbe mise à jour en direct, retour au calcul d'origine.
- **US-11 · Mesure de vérification** : nouvelle mesure multipoint correction active, courbes avant /
  cible / après et écart à la cible.
- **US-12 · Export Equalizer APO** : fichier `ParametricEQ.txt` enregistré via le sélecteur de
  fichiers Android (aucune permission Internet).

## Point technique (moteur acoustique)
DynamicsProcessing ne connaît que des bandes (coupure haute + gain), pas des filtres paramétriques.
Il faut traduire le profil en bandes, modéliser la réponse réellement obtenue et garder une marge
contre l'écrêtage (gain d'entrée).

## Organisation
- Contrats : `dsp/.../AndroidEq.kt`, `app/.../correction/CorrectionContract.kt`.
- Moteur (sous-agent Opus) : traduction en bandes, `EqEngine` réel, analyse de vérification.
- Interface (sous-agent Sonnet) : écran de correction, édition, enregistrement, export, parcours de
  vérification, service.

## Validation
La mesure de vérification montre une courbe plus proche de la cible qu'avant correction.
Autres essais : écoute dans plusieurs applis, latence non perçue, aucun écrêtage à volume maximal.

## Essais sur le téléphone (19/12/2026)
- Bouton avant / après : changement immédiat, sans clic (Mathias).
- Latence ≈ 186 ms : léger décalage visible en vidéo, accepté (D26).
- Mesure 7 points à 15 h 06, correction appliquée, vérification à 15 h 13 : écart à la cible
  7,7 dB avant → 5,5 dB mesuré (5,8 attendu). DynamicsProcessing réalise fidèlement le calcul.
- Écoute de Mathias : « c'est moins muddy, on a plus de détails, on sent mieux la basse ».
- Le calcul de l'EQ, revu sur cette mesure réelle, a été recalculé à partir des enregistrements de
  15 h 06 et chargé sur le téléphone. Changements : écart évalué sur la bande utile [coupure, 5 kHz],
  aucune amplification sous la coupure de l'enceinte, amplifications larges seulement, plus de
  filtres contradictoires. 9 filtres, préampli −1,9 dB.
- Vérification à 15 h 48 : écart à la cible **4,9 dB avant → 2,6 dB mesuré (2,7 attendu)**.
  Bosses de la pièce : +16 → +3 dB à 130 Hz, +15 → +2 dB à 175 Hz.

## Revue (19/12/2026)

### Livré
- Correction appliquée à tout le son (DynamicsProcessing, session 0) par le service au premier plan,
  enregistrée, relancée à l'ouverture de l'app ; contournée pendant les mesures d'étalonnage.
- Traduction des filtres en 64 bandes DynamicsProcessing à la fréquence réelle de la sortie
  (44,1 kHz en Bluetooth), modèle conforme au code AOSP (écart < 0,015 dB), erreur 0,1–0,3 dB.
- Écran « Ma correction » : activer, intensité (mise à jour en continu, calcul hors du thread
  principal), avant / après, courbes, édition des filtres, export Equalizer APO, suppression.
- Mesure de vérification (sweep compensé du gain d'entrée) et écran de résultat.
- Calcul de l'EQ revu sur données réelles (voir plus haut), test de régression sur la mesure réelle.
- 112 tests verts (72 `dsp`, 40 `app`). APK release ≈ 260 Ko.

### Validation
Critère atteint : la mesure de vérification est plus proche de la cible qu'avant correction
(4,9 → 2,6 dB, conforme à l'attendu de 2,7 dB). Écoute de Mathias : plus net, plus de détails.

### Restes et points ouverts
- Vérification : 4 points sur 11 refusés pour RSB juste sous 20 dB vers 100 Hz (18–21 dB).
  À surveiller ; seuil ou durée du sweep à revoir si ça se répète.
- Pas de relance après redémarrage du téléphone (prévu au sprint 4 avec les profils par appareil).
- Changement de sortie audio (Bluetooth ↔ haut-parleur) : la correction n'est pas recalculée pour
  la nouvelle fréquence d'échantillonnage (sprint 4).
- Outil de développement `app/src/test/.../tools/ReanalyseTool.kt` : recalcule une correction à partir
  d'enregistrements (désactivé par défaut).
