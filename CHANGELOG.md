# Journal des modifications

## 1.0.0 (versionCode 110, à venir)

Première version publique. Pré-versions de test publiées sur GitHub avant elle : `1.0.0-rc1` (versionCode
101, 21/12/2026), `1.0.0-rc2` (versionCode 102, 22/12/2026),
`1.0.0-rc3` (versionCode 103, 25/12/2026), `1.0.0-rc4` (versionCode 104, 25/12/2026), `1.0.0-rc5` à `1.0.0-rc7` (versionCode 105 à 107, essais non publiés), `1.0.0-rc8` (versionCode 108, 26/12/2026)… (D60).

- Mesure d'une enceinte, d'une chaîne ou d'une voiture avec le micro du téléphone (sweep, 5 à 9 points
  guidés, compte à rebours avant chaque son et mélodie de fin, contrôles du niveau, du bruit et de la
  saturation).
- Calcul d'un égaliseur correctif (cible pièce, plate ou voiture) et application à tout le son du téléphone.
- Intensité réglable, comparaison avant / après, édition manuelle des filtres, mesure de vérification.
- Mes appareils : un ou plusieurs profils par appareil, bascule automatique à la connexion Bluetooth.
- Import de mesures d'écouteurs et de casques (cibles Harman d'AutoEq), de profils AutoEq / Equalizer APO,
  de calibrations de micro. Export au format Equalizer APO.
- Modes Normal (l'essentiel, textes courts) et Expert (filtres, chiffres de chaque point, export, outils) ;
  introduction illustrée au premier lancement et page animée par écran, revisible par l'icône « ? ».
- Tuile des réglages rapides (pause de la correction), raccourcis depuis l'icône, « Annuler » après la
  suppression d'un profil ou l'oubli d'un appareil, retour prédictif, vibrations légères.
- Accueil guidé : une carte montre l'appareil connecté et propose l'étape suivante (type, mesure ou import, écoute) (D76).
- Préparation et import sans questions en double : le type de l'appareil donne le lieu de mesure (D77).
- Fiche d'appareil et profil rangés dans l'ordre du parcours (D78) ; outils du mode Expert sur l'accueil (D80).
- Égaliseur en 32 bandes au lieu de 64, car un Pixel 8 Pro n'appliquait la correction qu'en partie ; l'app relit l'égaliseur
  et avertit si le téléphone n'a pas gardé les réglages (D79).
- Téléphones dont l'égaliseur refuse le réglage précis, comme le Pixel 8 Pro : le grave est corrigé par larges zones avec
  l'égaliseur classique d'Android, et l'app le signale (D82).
- Mode Expert, Réglages : test de l'égaliseur du téléphone, sans son, enregistré avec le journal de mesure (D81).
- Le profil enregistre le nombre de points réellement mesurés, repris par la vérification.
- Nouvel appareil : son type se confirme ou se change sur l'accueil ; un récepteur Bluetooth qui se déclare casque peut
  être réglé comme enceinte et mesuré (D73).
- L'app ne reste en arrière-plan que si un appareil corrigé est connecté ; une connexion Bluetooth la relance (D74).
- Journal de mesure à enregistrer dans un fichier, sans son, nom d'appareil ni adresse, pour comprendre un problème (D75).
- Bouton « Retour à l'accueil » sur les écrans de fin de mesure (résultat, profil, vérification).
- Mesure au micro refusée sur le haut-parleur du téléphone (D56) et sur les casques et écouteurs.
- Nouvelle charte : afficheur de niveau menthe → violet selon le mode, fond noir en thème sombre, nouveau logo.
- Thèmes clair et sombre, français et anglais.
- Version publiée allégée : aucun enregistrement brut conservé, pas d'écrans de test technique.
- Aucune permission Internet, aucun traceur.

---

## 1.0.0 (English summary)

First public release: measure a speaker, hi-fi or car with the phone mic, compute a corrective EQ applied
system-wide, per-device profiles with automatic Bluetooth switching, headphone import (AutoEq/Harman),
Equalizer APO export, Normal and Expert modes, animated help pages, Quick Settings tile and shortcuts,
"Undo" after deleting, no Internet permission, no trackers.
