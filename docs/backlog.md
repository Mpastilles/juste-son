# Backlog produit

Format : « En tant que…, je veux…, afin de… », puis les critères d'acceptation (CA).
Priorité : **M** (indispensable pour la V1), **S** (souhaitable), **C** (plus tard).
Le sprint indiqué est prévisionnel ; il est confirmé au plan de chaque sprint.

## Mesure

**US-01 · Calcul de la réponse à partir d'un sweep** — M — Sprint 0 (livré)
En tant que développeur, je veux un moteur qui transforme un enregistrement de sweep en réponse en
fréquence, afin de construire l'app sur une base testée.
- CA1 : un système connu simulé est retrouvé à 0,5 dB près entre 30 Hz et 18 kHz.
- CA2 : le résultat ne dépend pas de la latence (testé à 100, 146 et 200 ms).
- CA3 : la distorsion harmonique ne fausse pas la réponse (moins de 0,5 dB d'écart).

**US-02 · Vérifier que le micro du téléphone mesure juste** — M — Sprint 1
En tant qu'utilisateur, je veux que l'app vérifie que le micro n'a pas de limiteur actif, afin de
ne pas obtenir une mesure fausse sans le savoir.
- CA1 : l'app joue 1 kHz à −24 puis −12 dBFS et affiche l'écart capté.
- CA2 : verdict « micro linéaire » si l'écart vaut 12 dB ± 0,5 dB, sinon un avertissement clair.
- CA3 : la capture utilise la source `UNPROCESSED` si le téléphone la propose, sinon
  `VOICE_RECOGNITION` avec un avertissement ; le choix est affiché.

**US-03 · Avertissement avant une mesure bruyante** — M — Sprint 1
En tant qu'utilisateur, je veux être prévenu que la mesure est bruyante, afin de protéger mon
entourage et mes animaux.
- CA1 : écran à valider avant la première mesure (texte de la spec).
- CA2 : rappel supplémentaire entre 22 h et 7 h.
- CA3 : bouton Arrêt visible pendant tout son de test, qui coupe immédiatement.
- CA4 : refus de jouer si la sortie active est un casque ou des écouteurs.

**US-04 · Mesurer un point** — M — Sprint 2
En tant qu'utilisateur, je veux lancer une mesure et voir la courbe de mon enceinte, afin de
comprendre comment elle sonne dans ma pièce.
- CA1 : bruit de fond 2 s, puis 2 sweeps, puis courbe lissée au 1/6 d'octave affichée.
- CA2 : contrôles automatiques : saturation (pic < −3 dBFS), signal sur bruit ≥ 40 dB, cohérence
  des 2 sweeps, variation du bruit de fond ; message clair et proposition de refaire si échec.
- CA3 : fonctionne avec une enceinte Bluetooth, quelle que soit sa latence.

**US-05 · Mesurer plusieurs points guidés** — M — Sprint 2
En tant qu'utilisateur, je veux être guidé pour mesurer 5 à 9 points autour de ma place, afin
d'obtenir une correction qui ne dépend pas d'une seule position.
- CA1 : schéma des positions, progression visible, point raté refaisable.
- CA2 : poids réglable par point.
- CA3 : courbe moyenne et zone d'écart entre points affichées.

**US-06 · Mesure en voiture** — S — Sprint 2
- CA1 : rappel des conditions de mesure en voiture (texte de la spec).
- CA2 : guidage conducteur et passager, 3 points chacun.

## Correction

**US-07 · Calculer l'EQ correctif** — M — Sprint 0 (moteur livré), Sprint 2 (écran)
En tant qu'utilisateur, je veux que l'app calcule un EQ vers une courbe cible, afin d'améliorer le
rendu sans connaissances techniques.
- CA1 : au plus 10 filtres en cloche et 2 en plateau ; coupures ≤ −12 dB ; boosts ≤ +6 dB (réglable).
- CA2 : pas de boost sur un creux étroit, sous la coupure basse, ni là où les points divergent
  de plus de 6 dB.
- CA3 : préampli négatif automatique ; correction limitée à 40 Hz–5 kHz sans calibration du micro.
- CA4 : choix de la cible : pièce, plate, voiture.
- CA5 : courbes avant, correction et résultat attendu affichées.

**US-08 · Appliquer l'EQ à tout le son du téléphone** — M — Spike au sprint 1, livré au sprint 3
En tant qu'utilisateur, je veux que la correction s'applique à toutes mes applis (musique,
vidéo), afin de ne rien avoir à régler ailleurs.
- CA1 : la correction s'entend dans au moins deux lecteurs différents.
- CA2 : aucune latence ajoutée perceptible (filtres à phase minimale).
- CA3 : si le téléphone ne le permet pas, l'app le dit clairement.

**US-09 · Régler et comparer** — M — Sprint 3
- CA1 : curseur d'intensité 0–100 %.
- CA2 : bouton avant / après.
- CA3 : édition manuelle des filtres avec courbe en direct.

**US-10 · Mesure de vérification** — S — Sprint 3
- CA1 : nouveau sweep avec la correction active, superposé à la mesure d'origine.

**US-11 · Exporter le profil** — S — Sprint 3
- CA1 : export texte Equalizer APO / AutoEq (moteur livré au sprint 0).

## Profils par appareil

**US-12 · Un profil par appareil Bluetooth** — M — Sprint 4
En tant qu'utilisateur, je veux que chaque enceinte, voiture ou casque ait son profil, afin de ne
jamais appliquer la mauvaise correction.
- CA1 : appareil identifié par son adresse, jamais par son nom seul.
- CA2 : catégories Enceinte, Voiture, Écouteurs, Casque.

**US-13 · Bascule automatique** — M — Sprint 4
- CA1 : le profil se charge en moins de 2 s après la connexion, sans action de l'utilisateur.
- CA2 : notification à la première connexion d'un appareil inconnu.
- CA3 : marche app fermée (service en arrière-plan si nécessaire).

## Import

**US-14 · Importer une mesure d'écouteurs ou de casque** — M — Sprint 5
- CA1 : formats CSV/TXT fréquence-dB, export REW, FRD.
- CA2 : cibles Harman casque 2018, Harman intra 2019, champ diffus, plate.

**US-15 · Importer un profil déjà calculé** — S — Sprint 5
- CA1 : fichier ParametricEQ.txt (Equalizer APO / AutoEq).

**US-16 · Importer la calibration d'un micro** — S — Sprint 5
- CA1 : fichiers .cal / .txt (micro USB type UMIK) ; la bande corrigée s'élargit à 20 Hz–20 kHz.

**US-17 · Calibration préintégrée par modèle de téléphone** — C — Après V1
- CA1 : chargement automatique selon fabricant et modèle ; création d'une calibration à partir
  d'un micro USB calibré.

## Publication

**US-18 · Publier la V1** — M — Sprint 6
- CA1 : APK signé, publié sur GitHub ; dossier prêt pour F-Droid.
- CA2 : aucune permission `INTERNET`, aucune dépendance non libre (vérifié).
- CA3 : essai par au moins 3 testeurs sur des marques différentes.
