# Spécification : application de correction EQ par mesure acoustique

Dec 18, 2026 · @Mathias

## Résumé et objectifs

L’application mesure la réponse en fréquence d’un système audio Bluetooth dans sa pièce, calcule un EQ correctif et l’applique sur le smartphone, avec un profil distinct par appareil Bluetooth qui s’active tout seul à la connexion.

Objectifs produit :

1. Mesurer une enceinte Bluetooth dans une pièce par sine sweep 20 Hz à 20 kHz, en plusieurs points d’écoute.
2. Calculer une réponse moyenne pondérée Z (non pondérée) et en déduire un EQ paramétrique qui ramène le système vers une courbe cible.
3. Importer des mesures externes (écouteurs, casques, autoradio) et générer leur profil inverse pour obtenir un rendu neutre.
4. Associer chaque correctif à un appareil Bluetooth (enceinte, voiture, écouteurs) et le charger automatiquement quand cet appareil se connecte.

Le choix de plateforme est structurant : Android permet un EQ appliqué à tout le son du téléphone, iOS ne le permet pas aux applications tierces (voir Contraintes plateforme). La recommandation est donc de démarrer sur Android.

## Périmètre et cas d’usage

La V1 couvre trois cas d’usage, tous sur un seul smartphone, sans serveur obligatoire.

| Cas d’usage | Source de la mesure | Résultat |
| --- | --- | --- |
| Corriger une enceinte Bluetooth dans une pièce | Sweep joué par l’enceinte, capté par le micro du téléphone ou un micro USB calibré | Profil EQ lié à l’enceinte |
| Corriger l’autoradio de la voiture | Même procédure, points de mesure aux places conducteur et passager | Profil EQ lié à la voiture |
| Rendre des écouteurs ou un casque neutres | Fichier de mesure importé (ex. base AutoEq, REW, mesure personnelle) | Profil inverse lié aux écouteurs |

Hors périmètre en V1 :

- Mesurer soi-même des écouteurs (il faut un coupleur ou une tête artificielle).
- Corriger la phase ou le temps (FIR, alignement des voies) : la V1 corrige l’amplitude seulement.
- Piloter le DSP interne d’une enceinte ou d’un autoradio : la correction est appliquée par le téléphone, avant l’envoi en Bluetooth.

Persona principal : un passionné de son ou un producteur qui veut un rendu fiable sur ses différents systèmes, sans posséder de matériel de mesure pro.

## Module mesure

La mesure repose sur un sweep sinusoïdal exponentiel (méthode de Farina) de 20 Hz à 20 kHz, joué par l’enceinte Bluetooth et enregistré par le micro, puis converti en réponse impulsionnelle par déconvolution.

### Signal de test

- Sweep exponentiel 20 Hz à 20 kHz, 48 kHz, durée réglable de 3 à 10 s (défaut 6 s), fondus de 50 ms en entrée et sortie.
- Niveau numérique par défaut : crête à −12 dBFS, soit −15 dBFS RMS (un sinus a 3 dB d’écart entre crête et RMS), réglable. Niveau acoustique visé au point d’écoute : 75 à 80 dB SPL, ou à défaut de micro calibré un sweep au moins 40 dB au-dessus du bruit de fond, sans saturation de l’enceinte ni du micro.
- 2 sweeps par point, moyennés, pour améliorer le rapport signal sur bruit et détecter un bruit parasite (écart entre les deux).
- Enregistrement lancé avant la lecture et prolongé d’au moins 1 s après : la latence Bluetooth (souvent 100 à 300 ms, variable) n’a pas besoin d’être connue, car la déconvolution place le pic de la réponse impulsionnelle là où il arrive.

### Micro

Le micro d’un smartphone n’est pas plat : la norme Android n’exige qu’une tolérance de ±10 dB entre 100 Hz et 7 kHz et ±30 dB au-dessus ([CDD Android, capture non traitée](https://android.googlesource.com/platform/compatibility/cdd/+/refs/tags/android-9.0.0_r9/5_multimedia/5_11_unprocessed-audio.md)). La spec prévoit donc trois niveaux de fiabilité :

| Niveau | Micro | Fiabilité attendue |
| --- | --- | --- |
| Recommandé | Micro de mesure USB-C calibré (type UMIK) avec son fichier de calibration importé | ±1 dB sur 20 Hz à 20 kHz |
| Correct | Micro interne avec un fichier de calibration du modèle de téléphone (base communautaire) | Bonne au-dessous de 5 kHz, incertaine au-dessus |
| Dégradé | Micro interne sans calibration | Correction limitée de 40 Hz à 5 kHz, l’app l’indique clairement |

**Calibration préintégrée par modèle.** L’app lit le fabricant et le modèle du téléphone (`Build.MANUFACTURER`, `Build.MODEL`) et charge la calibration correspondante si elle existe dans sa base embarquée. Elle choisit aussi le micro utilisé (`AudioManager.getMicrophones`, puis `setPreferredDevice`), pour que la calibration corresponde au bon micro. Si le constructeur déclare la réponse du micro (`MicrophoneInfo.getFrequencyResponse`, Android 9+), elle sert de calibration de secours. La base est alimentée par la communauté : un utilisateur qui possède un micro USB calibré mesure la même enceinte avec les deux micros, l’app en déduit la correction du micro interne et l’exporte dans un fichier, proposé au dépôt. La précision attendue est d’environ ±1 dB sous 5 kHz et ±3 dB au-dessus, car deux exemplaires d’un même modèle diffèrent légèrement.

Capture sans traitement obligatoire : source `UNPROCESSED` sur Android si `PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED` est déclarée (sinon `VOICE_RECOGNITION`, avec avertissement), mode `measurement` d’AVAudioSession sur iOS. Aucun contrôle automatique de gain ni réduction de bruit.

### Limiteur et contrôle automatique de gain du micro

Beaucoup de téléphones baissent le gain du micro dès que le son devient fort, puis le remontent. Pendant un sweep, cela fausse le niveau d’une fréquence à l’autre. L’app doit donc écarter ce limiteur, puis vérifier qu’il est bien inactif.

1. **Désactivation** : source `UNPROCESSED` sur Android, ou mode `measurement` sur iOS. Sur Android, si les effets `AutomaticGainControl` et `NoiseSuppressor` existent sur la session de capture, l’app les désactive explicitement.
2. **Test de linéarité** avant la première mesure : l’app joue un son de 1 kHz à −24 dBFS, puis à −12 dBFS. L’écart capté doit être de 12 dB, à ±0,5 dB près. Sinon, un limiteur est actif.
3. **Contrôle pendant chaque sweep** : le bruit de fond est comparé avant et après le sweep. S’il a baissé de plus de 1 dB, le gain a bougé et le point est refait.
4. **Marge de capture** : le pic enregistré doit rester sous −3 dBFS. Sinon, l’app demande de baisser le volume de l’enceinte.
5. **Si le limiteur ne peut pas être coupé** sur ce téléphone, l’app le signale. Elle impose alors un micro USB, dont le gain est fixe, ou limite la mesure à un volume modéré, avec un avertissement.

### Mesure en plusieurs points

1. L’utilisateur place le téléphone au point d’écoute principal, micro vers le plafond, à hauteur d’oreille.
2. L’app mesure le bruit de fond pendant 2 s, puis joue les sweeps.
3. Contrôles automatiques : saturation, rapport signal sur bruit d’au moins 40 dB, cohérence des deux sweeps. Un point raté est refait.
4. L’app guide 5 à 9 points dans un rayon d’environ 50 cm autour de la tête (gauche, droite, avant, arrière, plus haut, plus bas). En voiture : places conducteur et passager, 3 points chacune.
5. L’utilisateur peut donner un poids à chaque point (par exemple 2 pour la place principale).

**Conditions de mesure en voiture**, rappelées par l’app avant de commencer : véhicule à l’arrêt, dans un endroit calme, moteur coupé et contact mis (mode accessoires). Portes et vitres fermées, ventilation coupée. Sur l’autoradio : EQ à plat, loudness et effets d’ambiance désactivés, balance et fader au centre, volume asservi à la vitesse coupé. Si l’autoradio s’éteint moteur coupé, mesurer moteur au ralenti, en acceptant une mesure moins fiable sous 60 Hz.

### Avertissement sur le bruit

Avant la première mesure, et à chaque mesure tant que l’utilisateur ne l’a pas masqué, l’app affiche un écran d’avertissement qu’il doit valider :

- La mesure joue un son fort qui monte du grave à l’aigu, pendant environ 15 s par point, soit 1 à 3 minutes en tout.
- Prévenez les personnes autour de vous et vos voisins. Les animaux, surtout chiens et chats, peuvent être gênés par les aigus : éloignez-les.
- Ne collez pas l’oreille à l’enceinte pendant le sweep.
- Entre 22 h et 7 h (heure du téléphone), un rappel supplémentaire signale le risque de nuisance pour le voisinage.

Sécurité associée : un bouton Arrêt reste visible pendant toute la mesure et coupe le son immédiatement. Si la sortie active est un casque ou des écouteurs, filaires ou Bluetooth, l’app refuse de jouer le sweep.

## Module analyse et pondération

La pondération recommandée est Z (aucune pondération) pour toute la chaîne d’analyse et de correction ; A et C servent uniquement à l’affichage d’un sonomètre.

### Pourquoi Z et pas A, B ou C

Les pondérations A, B et C sont des filtres conçus pour imiter la sensibilité de l’oreille à un niveau donné et produire un seul chiffre de niveau sonore. Appliquées à une réponse en fréquence, elles la déforment volontairement : l’EQ calculé compenserait le filtre de pondération au lieu du système audio. Avec A, l’app croirait le grave effondré et le pousserait d’environ +19 dB à 100 Hz et +50 dB à 20 Hz, ce qui détruirait l’enceinte. La pondération B est en outre retirée des normes actuelles.

| Fréquence | Pondération A | Pondération C | Pondération Z |
| --- | --- | --- | --- |
| 20 Hz | −50,5 dB | −6,2 dB | 0 dB |
| 100 Hz | −19,1 dB | −0,3 dB | 0 dB |
| 1 kHz | 0 dB | 0 dB | 0 dB |
| 10 kHz | −2,5 dB | −4,4 dB | 0 dB |
| 20 kHz | −9,3 dB | −11,2 dB | 0 dB |

Valeurs normalisées IEC 61672 (approximatives, de mémoire). Usages retenus : Z pour la mesure et la correction ; A ou C (au choix) pour le sonomètre qui aide à régler le volume avant le sweep, avec une cible d’environ 75 dB(C) si le micro est calibré.

### Chaîne de calcul

1. Déconvolution de chaque enregistrement par le filtre inverse du sweep, puis extraction de la réponse impulsionnelle (repérage du pic, fenêtre de 500 ms).
2. FFT et conversion en dB sur une grille logarithmique de 1/48 d’octave, de 20 Hz à 20 kHz.
3. Application du fichier de calibration du micro, s’il existe.
4. Moyenne spatiale des points en énergie (moyenne des puissances, pas des dB), avec les poids choisis.
5. Lissage : 1/6 d’octave pour l’affichage, 1/3 d’octave pour le calcul de la correction au-dessus de 300 Hz, 1/12 en dessous pour bien voir les modes de la pièce.
6. Calcul de l’écart-type entre points à chaque fréquence. Là où il dépasse 6 dB (creux qui dépendent de la position), la correction est désactivée.
7. Normalisation à 0 dB sur la moyenne 500 Hz à 2 kHz.

La notion de “peak par fréquence” de la demande correspond ici au niveau de la réponse en fréquence à chaque fréquence, en dB : c’est la donnée utile pour un EQ. Le niveau crête global est seulement contrôlé pour détecter la saturation.

## Module correction EQ

La correction est un EQ paramétrique d’au plus 10 filtres plus deux filtres en plateau, calculé pour rapprocher la réponse moyenne d’une courbe cible, en coupant les bosses plutôt qu’en remplissant les creux.

### Courbes cibles

| Cible | Usage | Forme |
| --- | --- | --- |
| Pièce (défaut) | Enceinte dans une pièce | Pente douce, grave un peu au-dessus de l’aigu |
| Plate | Contrôle, studio | 0 dB partout |
| Voiture | Habitacle | Grave renforcé sous 100 Hz, aigu adouci |
| Personnalisée | Goût de l’utilisateur | Dessinée à la main ou importée |

Une enceinte écoutée dans une pièce et rendue mathématiquement plate sonne trop brillante : la cible par défaut n’est donc pas plate.

### Règles de calcul

- Coupures jusqu’à −12 dB, boosts limités à +6 dB (réglable).
- Aucun boost sur un creux étroit ni là où l’écart entre points dépasse 6 dB : ces creux viennent de la pièce et ne se comblent pas avec de l’énergie.
- Pas de boost sous la fréquence de coupure basse de l’enceinte (point −10 dB détecté automatiquement).
- En pièce, au-dessus de 500 Hz, seulement des corrections larges (Q au plus 2), car l’aigu dépend surtout de l’enceinte et de l’axe d’écoute.
- Ajustement des filtres : placement initial sur les plus grands écarts, puis optimisation par moindres carrés sur la grille logarithmique (fréquence, gain, Q entre 0,5 et 10).
- Préampli négatif automatique égal au plus grand boost, pour éviter l’écrêtage numérique.

Les filtres sont en phase minimale (mode “zéro latence”, filtres IIR biquad), pas en phase linéaire. Ce choix n’ajoute aucune latence ni pré-écho. Dans le grave, il corrige aussi en partie la phase, puisque les résonances de pièce sont elles-mêmes à phase minimale. Une phase linéaire (FIR) ajouterait des dizaines de millisecondes à la latence Bluetooth et décalerait le son de la vidéo, pour un gain inaudible sur ce type de correction.

### Contrôle par l’utilisateur

- Curseur d’intensité de 0 à 100 % et bouton de comparaison avant / après.
- Édition manuelle des filtres, avec la courbe résultante en direct.
- Mesure de vérification : nouveau sweep avec la correction active, superposé à la mesure d’origine.
- Export au format texte Equalizer APO / AutoEq (`Preamp: -6.2 dB` puis une ligne `Filter 1: ON PK Fc 105 Hz Gain -3.4 dB Q 0.70` par filtre), pour réutiliser le profil sur un PC.

## Import de profils mesurés

L’utilisateur importe la réponse en fréquence d’un système qu’il ne peut pas mesurer lui-même (écouteurs, casque) et l’app calcule l’EQ inverse avec le même moteur que pour une enceinte.

### Formats acceptés

| Format | Contenu | Traitement |
| --- | --- | --- |
| CSV ou TXT fréquence / dB | Réponse brute (AutoEq, Squiglink, mesure perso) | Calcul de l’inverse vers une cible |
| Export texte REW | Fréquence, niveau, phase | Calcul de l’inverse, phase ignorée |
| FRD | Fréquence, niveau, phase | Calcul de l’inverse, phase ignorée |
| ParametricEQ.txt (Equalizer APO / AutoEq) | Filtres déjà calculés | Import direct des filtres |
| Fichier de calibration micro (.cal, .txt) | Écart du micro par fréquence | Appliqué aux mesures, pas un profil |

Chaque fichier est rééchantillonné sur la grille de 1/48 d’octave, puis normalisé à 0 dB à 1 kHz. Les données hors 20 Hz à 20 kHz sont ignorées.

### Cibles pour écouteurs et casques

“Plat” ne veut pas dire la même chose au casque : un casque dont la mesure sur coupleur est plate sonne creux et agressif, parce que la mesure inclut la résonance du conduit auditif. Le profil inverse vise donc une cible adaptée, au choix :

- Harman casque circum-aural (2018), par défaut pour les casques.
- Harman intra-auriculaire (2019), par défaut pour les écouteurs.
- Champ diffus, pour les amateurs de neutralité stricte.
- Plate, pour un usage expert ou un fichier déjà compensé.

### Base de profils intégrée

Le dépôt open source AutoEq (code sous licence MIT) rassemble des milliers de mesures de casques et d’écouteurs ([AutoEq sur GitHub](https://github.com/jaakkopasanen/AutoEq)). Une recherche par modèle dans l’app permettrait de créer un profil en deux gestes. La licence des données de mesure n’y est pas précisée (elles viennent de plusieurs mesureurs) : l’autorisation est à obtenir avant de les embarquer. À défaut, l’app propose seulement d’importer un fichier téléchargé par l’utilisateur.

## Bascule automatique selon l’appareil Bluetooth

Chaque appareil audio est reconnu par son adresse matérielle et reçoit son propre profil, chargé sans action de l’utilisateur dès que le son part vers lui.

### Détection

- Android : `AudioManager.registerAudioDeviceCallback`, qui donne le type de sortie (A2DP, LE Audio casque ou enceinte, filaire, haut-parleur interne), le nom et l’adresse. Permission `BLUETOOTH_CONNECT` à partir d’Android 12.
- iOS : notification de changement de route d’AVAudioSession, avec le type de port (Bluetooth A2DP, Bluetooth LE, CarPlay ou audio voiture), le nom et un identifiant.
- Clé d’un appareil : l’adresse ou l’identifiant, jamais le nom seul (deux enceintes du même modèle ont le même nom).

### Comportement

1. À la première connexion d’un appareil inconnu, une notification propose : “Nouvel appareil : JBL Flip 6. Choisir sa catégorie et son profil.”
2. Catégories : Enceinte, Voiture, Écouteurs, Casque, Autre. La catégorie choisit la cible par défaut et l’icône.
3. À chaque connexion suivante, le profil lié est appliqué avec un fondu de 200 ms pour éviter les clics.
4. Appareil sans profil : pas de correction (contournement), jamais le profil d’un autre appareil.
5. Haut-parleur interne et sortie filaire ont aussi leur propre entrée, désactivée par défaut.
6. Une notification permanente affiche le profil actif, avec un bouton pour le désactiver ou en changer.

### Plusieurs profils par appareil

Une même enceinte sonne différemment dans le salon et dans la chambre. Chaque appareil peut donc porter plusieurs profils (“Salon”, “Chambre”), dont un par défaut. Le changement de pièce reste manuel en V1, d’un geste depuis la notification.

## Contraintes plateforme

Android permet de corriger tout le son du téléphone, iOS seulement le son lu par l’app elle-même : la V1 vise Android, iOS vient ensuite avec un périmètre réduit.

| Point | Android | iOS |
| --- | --- | --- |
| EQ sur toutes les apps (Spotify, YouTube…) | Possible : effet `DynamicsProcessing` (Android 9+) attaché aux sessions audio annoncées par les lecteurs, ou à la sortie globale là où le constructeur l’autorise | Impossible : une app ne modifie que son propre flux audio |
| Lecteurs qui n’annoncent pas leur session | Non corrigés, sauf mode avancé avec permission `DUMP` accordée par ADB (comme l’app Wavelet) | Sans objet |
| Service en arrière-plan | Service au premier plan obligatoire (notification permanente) | Limité à la lecture par l’app |
| Capture micro sans traitement | Source `UNPROCESSED` si déclarée par le téléphone | Mode `measurement` |
| Micro USB-C externe | Oui (USB Audio Class) | Oui (iPhone USB-C) |
| Détection de l’appareil Bluetooth | Oui, avec adresse | Oui, avec identifiant de port |

Sources : [Esper, sur le fonctionnement des EQ Android](https://www.esper.io/blog/android-equalizer-apps-inconsistent), [documentation DynamicsProcessing](https://developer.android.com/reference/android/media/audiofx/DynamicsProcessing), [SimplyMac, absence d’EQ système sur iPhone](https://www.simplymac.com/ios/there-is-no-system-wide-equalizer-app-for-iphone).

Conséquence pour iOS : l’app y serait un outil de mesure et d’export (profil vers Equalizer APO, vers l’EQ d’un autoradio ou d’une app d’enceinte), plus un lecteur de fichiers locaux corrigé. La correction automatique de Spotify ou YouTube n’y est pas faisable.

## Architecture technique

L’app Android est écrite en Kotlin, avec un cœur de traitement du signal en C++ réutilisable tel quel sur iOS plus tard, et uniquement des bibliothèques libres.

*Diagram: Le cœur DSP calcule, le moteur EQ applique le profil de l'appareil connecté (architecture Android · 8 composants)*

La mesure et l’import alimentent le cœur DSP, qui produit les filtres ; les profils les conservent, la détection Bluetooth choisit lequel charger, et le moteur EQ les applique avant l’envoi vers l’appareil.

Bibliothèques envisagées, toutes open source : Oboe (audio basse latence, Apache 2.0), PFFFT ou KissFFT (FFT), Room (base locale), Jetpack Compose (interface). Aucune dépendance aux services Google.

## Écrans et parcours utilisateur

Le parcours principal tient en cinq écrans, de la connexion de l’enceinte au profil actif.

1. **Accueil** : appareil audio actuellement connecté, profil actif, interrupteur de correction, liste des appareils connus.
2. **Nouvelle mesure** : choix de l’appareil, du micro (interne ou USB, calibration), de la cible ; réglage du volume avec le sonomètre.
3. **Prise de points** : schéma de la position à prendre, bouton de lancement, résultat de chaque point (valide, à refaire et pourquoi).
4. **Résultat** : courbe moyenne, zone d’écart entre points, cible, courbe corrigée prévue ; curseur d’intensité, comparaison avant / après, enregistrement du profil.
5. **Éditeur de profil** : liste des filtres modifiables, préampli, export.

Écrans secondaires : **Importer** (fichier ou recherche par modèle), **Appareils** (catégorie et profils de chaque appareil), **Réglages** (micro et calibration, mode avancé Android, langue, à propos et licence).

Interface en français et en anglais dès la V1, thèmes clair et sombre.

## Exigences non fonctionnelles

L’app est open source et ne contient aucun traceur : aucune donnée ne quitte le téléphone, et la V1 ne demande même pas l’accès à Internet.

### Open source et vie privée

- Licence GPL v3 recommandée : toute version dérivée distribuée doit rester open source. Elle est compatible avec du code repris sous MIT (par exemple d’AutoEq).
- Code public sur GitHub ou Codeberg, dépôt unique, contributions ouvertes.
- Aucune bibliothèque propriétaire ni SDK de suivi : pas de Google Play Services, Firebase, Crashlytics, publicité ou statistiques d’usage.
- Pas de permission `INTERNET` en V1. Les rapports de plantage sont un fichier que l’utilisateur exporte et envoie lui-même, s’il le souhaite.
- Mesures, enregistrements et profils stockés seulement sur le téléphone ; export et sauvegarde par fichier, à l’initiative de l’utilisateur.
- Distribution sur F-Droid, dont la politique d’inclusion exige un code entièrement libre et signale tout suivi ([politique d’inclusion F-Droid](https://f-droid.org/fr/docs/Inclusion_Policy)), plus les versions signées sur la page du dépôt. Le Play Store reste optionnel.
- Contrôle automatique à chaque version : analyse de l’APK par Exodus Privacy (zéro traceur attendu) et liste des permissions vérifiée.

### Performance et qualité

- Analyse d’un point en moins de 3 s sur un téléphone de milieu de gamme de 2022.
- EQ actif : moins de 2 % de CPU, aucune latence ajoutée perceptible, aucun clic au changement de profil.
- Précision : sur un même enregistrement, la réponse calculée ne s’écarte pas de plus de 0,5 dB de celle de REW entre 20 Hz et 20 kHz (test de référence automatisé).
- Android 9 minimum (API 28), à cause de `DynamicsProcessing`.
- Sécurité auditive et matérielle : volume du sweep plafonné, avertissement avant tout boost de plus de 6 dB.

## Risques, questions ouvertes et feuille de route

Le principal risque est la qualité du micro interne ; le second, les lecteurs Android qui ne laissent pas l’EQ s’appliquer.

### Risques

| Risque | Effet | Parade |
| --- | --- | --- |
| Micro interne non calibré | Correction fausse dans l’aigu | Plage de correction réduite, micro USB recommandé, base de calibrations par modèle |
| Lecteur qui n’annonce pas sa session audio | Morceau non corrigé | Sortie globale quand le téléphone l’autorise, mode avancé ADB, liste de compatibilité publique |
| Traitement interne de l’enceinte (loudness, limiteur) | Mesure différente selon le volume | Mesurer au volume d’écoute habituel, le noter dans le profil |
| Grave poussé sur une petite enceinte | Distorsion, voire dégâts | Pas de boost sous la coupure basse, plafond de +6 dB |
| Licence des données AutoEq | Base intégrée impossible | Import de fichiers seulement en attendant l’accord |

### Questions ouvertes

- [ ] iOS en V2 avec un périmètre réduit (mesure, export, lecteur local), ou Android seulement ?
- [ ] Technologie d’interface : Kotlin natif (recommandé pour Android seul) ou Flutter / Kotlin Multiplatform si iOS est prévu ?
- [ ] Licence : GPL v3 (recommandée) ou MIT ?
- [ ] Choix automatique de la pièce pour une même enceinte (par réseau Wi-Fi par exemple), ou manuel ?

### Feuille de route

1. **Prototype mesure** : sweep, capture, déconvolution, courbe affichée. Validé quand l’écart avec REW est inférieur à 0,5 dB.
2. **Correction** : multi-points, moyenne, cibles, calcul des filtres, application dans l’app. Validé quand la mesure de vérification se rapproche de la cible.
3. **EQ système et Bluetooth** : service Android, bascule automatique des profils. Validé sur 3 appareils (enceinte, voiture, écouteurs).
4. **Import et publication** : formats d’import, cibles casque, export, publication F-Droid en version bêta.
5. **Suite** : base de profils intégrée, calibrations par modèle de téléphone, iOS.
