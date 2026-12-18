# Journal des décisions

Chaque décision qui engage le projet est notée ici : ce qui a été choisi, pourquoi, les autres
options et qui a tranché. Statuts : **Validée** (Mathias a tranché), **À valider** (proposée par
Claude, en attente de Mathias), **Remplacée**.

## Décisions prises pendant la spécification

| # | Décision | Statut |
| --- | --- | --- |
| D1 | Android seul en V1 (iOS interdit l'EQ global aux applis tierces) | Validée |
| D2 | Kotlin natif | Validée |
| D3 | Licence GPL v3, open source, aucun traceur ni SDK Google ou tiers | Validée |
| D4 | Pondération Z pour toute la mesure et la correction (A ou C seulement pour un sonomètre) | Validée |
| D5 | Filtres à phase minimale (biquads IIR, zéro latence), pas de FIR à phase linéaire | Validée |
| D6 | Micro interne comme cas nominal (pas de micro calibré), limiteur du micro à neutraliser | Validée |
| D7 | Nom du dépôt et de l'app : `juste-son`, privé au départ | Validée |

## Décisions prises par Claude pendant le premier lot de code (à revoir)

Ces choix ont été faits avant que les règles de travail soient fixées. Ils sont réversibles.

### D8. Structure du code : un module `dsp` en Kotlin pur — À valider
- **Choix** : le calcul (sweep, déconvolution, analyse, EQ) vit dans un module Gradle `dsp` sans
  aucune dépendance Android. L'appli Android sera un second module `app` qui l'utilise.
- **Pourquoi** : tout le calcul se teste en quelques secondes sur un PC ou dans la CI, sans
  téléphone ni émulateur.
- **Autre option** : tout dans le module Android. Plus simple au début, mais tests plus lents et
  calcul mêlé à l'interface.

### D9. Aucune bibliothèque externe pour le calcul — À valider
- **Choix** : FFT et optimisation écrites dans le projet (environ 100 lignes chacune).
- **Pourquoi** : zéro dépendance à auditer pour la règle « aucun traceur », pas de question de
  licence, poids minimal.
- **Autre option** : JTransforms (FFT, licence BSD), plus rapide sur de très grands signaux.
  Inutile aux tailles actuelles (une mesure se calcule en moins d'une seconde).

### D10. Licence : « GPL v3 ou ultérieure » — À valider
- **Choix** : en-tête `GPL-3.0-or-later` dans chaque fichier.
- **Autre option** : `GPL-3.0-only`, qui interdit de passer automatiquement à une future GPL v4.
- **Conséquence** : « ou ultérieure » est le choix le plus courant et le plus compatible avec
  d'autres projets libres ; « only » garde le contrôle total sur la licence.

### D11. Méthode de déconvolution — À valider
- **Choix** : division spectrale régularisée (enregistrement ÷ sweep en fréquence), puis limitation
  de bande à phase minimale, plutôt que la convolution par le filtre inverse de Farina classique.
- **Pourquoi** : niveau exact sans constante de calibrage, et pas de pré-oscillation avant le pic.
  Un premier essai sans phase minimale donnait jusqu'à 0,6 dB d'erreur sous 30 Hz ; corrigé, l'erreur
  est sous 0,1 dB de 25 Hz à 19 kHz. La distorsion harmonique reste séparée comme avec Farina.

### D12. Algorithme de calcul de l'EQ — À valider
- **Choix** : 2 filtres en plateau (grave et aigu) puis jusqu'à 10 filtres en cloche, placés un par
  un sur le plus grand écart restant, chaque ajout suivi d'une optimisation globale par moindres
  carrés (Levenberg–Marquardt).
- **Règle « pas de boost sur un creux étroit »** : un boost ne peut pas dépasser la tendance de
  l'écart lissée sur une octave. Un creux étroit (annulation de pièce) n'est donc presque pas
  remonté.
- **Préampli** : égal au plus grand boost, arrondi à 0,1 dB vers le bas.

### D13. Valeurs des courbes cibles — À valider
La spec décrit les formes, pas les chiffres. Valeurs provisoires :
- **Pièce** : pente de −0,8 dB par octave autour de 1 kHz (+4,3 dB à 20 Hz, −3,5 dB à 20 kHz).
- **Voiture** : +6 dB sous 100 Hz, puis −1 dB par octave au-dessus de 2 kHz.
- **Plate** : 0 dB partout.

### D14. Intégration continue — À valider
- GitHub Actions, uniquement avec les actions officielles de GitHub (`checkout`, `setup-java`,
  `upload-artifact`), JDK 17. Lance les tests du module `dsp` à chaque push et PR.

### D15. Premier envoi directement sur `main` — Pour information
Le dépôt était vide : il fallait une première branche avant de pouvoir ouvrir une PR. Le premier
lot (cœur DSP + CI) a donc été poussé directement sur `main`. À partir de maintenant, tout passe
par une PR, sans fusion sans l'accord de Mathias.
