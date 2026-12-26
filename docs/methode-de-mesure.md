# Méthode de mesure et de correction : description technique

Version anglaise : [measurement-method.md](measurement-method.md).

Document destiné aux ingénieurs du son et aux acousticiens qui veulent juger ce que mesure Juste son,
avec quelle fiabilité, et ce que la correction peut ou ne peut pas obtenir. Tous les chiffres viennent
du code de la version 1.0.0-rc8 ou de mesures relevées sur un appareil de test ; la
section « Sources dans le code » indique où les vérifier. Notation : virgule décimale, dBFS = niveau
numérique par rapport à la pleine échelle, « 1/N oct » = lissage par fenêtre de 1/N d'octave.

## 1. Résumé

- L'app mesure la **réponse en amplitude** d'une enceinte (ou d'un autoradio) dans sa pièce, au point
  d'écoute, par sweep sinusoïdal exponentiel 20 Hz–20 kHz joué par le téléphone et capté par son micro.
- Elle fait la moyenne en énergie de 5 à 9 points (6 en voiture), pondérés, autour de la place d'écoute.
- Elle calcule un EQ paramétrique (2 plateaux + 10 cloches au plus) qui rapproche cette moyenne d'une
  cible (pente de −0,8 dB/octave par défaut), en coupant les bosses plutôt qu'en remplissant les creux.
- Sans calibration du micro, la correction est limitée à **40 Hz–5 kHz** (relevée à la coupure basse de
  l'enceinte si celle-ci est plus haute). Avec un fichier de calibration, la bande va jusqu'à 20 Hz–20 kHz.
  Dans les deux cas, elle est réduite aux fréquences où **tous** les points ont un rapport signal/bruit
  d'au moins 20 dB (bande fiable, sections 3.2 et 5.3).
- La correction est appliquée à tout le son du téléphone par l'effet Android `DynamicsProcessing` sur la
  session 0 : 32 bandes à gain constant dans une FFT de 8192 points, environ 170 à 186 ms de latence.
  Certains téléphones refusent cette FFT : la correction y est moins précise sous 400 Hz (section 6.6).
- Elle ne corrige ni la phase, ni le temps, ni la réponse hors de l'axe ; elle ne comble pas les
  annulations de pièce ; elle ne connaît pas le niveau absolu (pas de dB SPL) ; elle ne mesure pas
  les casques ni les écouteurs (on importe alors une mesure faite sur coupleur).

## 2. Chaîne de mesure

### 2.1 Signal de test

| Paramètre | Valeur | Remarque |
| --- | --- | --- |
| Type | Sweep sinusoïdal exponentiel (Farina) | phase φ(t) = 2π·f₁·T/ln(f₂/f₁)·(e^(t·ln(f₂/f₁)/T) − 1) |
| Bande | 20 Hz → 20 kHz | soit 9,97 octaves, environ 0,60 s par octave |
| Fréquence d'échantillonnage | 48 kHz | lecture et capture demandées à 48 kHz |
| Durée d'un sweep | 6 s | fondus en cosinus surélevé de 50 ms en entrée et en sortie |
| Niveau | −18 dBFS crête (défaut) | soit −21 dBFS efficaces pour un sinus |
| Sweeps par point | 3, ou 4 après un point au RSB juste (D47) | séparés de 1,5 s de silence |
| Canal | mono | une enceinte stéréo reçoit le même signal sur ses deux voies |

Déroulé d'un point, dans le signal joué : 1 s de silence (réveil du lien Bluetooth A2DP), 2 s de
silence pour le bruit de fond, sweep 1, 1,5 s de silence, sweep 2, et ainsi de suite jusqu'au dernier
sweep, 0,5 s d'attente (queue de la pièce), 1,5 s de silence pour le bruit de fond après. Soit 26 s de
lecture avec 3 sweeps, 33,5 s avec 4 (18,5 s avec les 2 sweeps d'avant D47). L'enregistrement démarre
0,25 s avant la lecture et continue 2 s après sa fin (latence cherchée jusqu'à 2 s) : 28,25 s ou
35,75 s au total.

**Nombre de sweeps** (décision D47, `dsp/SweepCount.kt`) : 3 par défaut. Le point suivant en joue 4 si le
RSB d'**un** sweep du point précédent (minimum sur 100 Hz–5 kHz, champ `sweepSnrDb`) est à moins de 3 dB
de ce qu'exigent 3 sweeps (18,2 dB, voir 3.1), soit sous 21,2 dB ; il revient à 3 dès qu'un point a
assez de marge. Chaque nouvelle mesure repart à 3. Justification de la marge dans le code : sur les
mesures réelles d'une même séance (19/12, même pièce, même niveau), ce RSB varie de 19,7 à 29,4 dB
d'un point à l'autre. Le niveau du sweep n'est **jamais** monté pour gagner du RSB : la Bose de test
compresse déjà à −12 dBFS (section 10), et un sweep plus fort échangerait un point refusé contre un
point faux.

Le niveau de −18 dBFS (et non −12 dBFS comme dans la spécification initiale) a été retenu après le
test de linéarité du sprint 1, qui a montré une compression de l'enceinte de test à −12 dBFS
(voir section 10). En mesure de vérification, le sweep est joué plus fort d'autant que la correction
baisse le niveau (gain d'entrée négatif), avec un plafond de −6 dBFS, pour que l'enceinte reçoive le
même niveau qu'à l'étalonnage.

L'app ne modifie jamais le volume du système : le niveau acoustique dépend du volume réglé par
l'utilisateur (voir 9.6).

### 2.2 Lecture et capture

- **Lecture** : `AudioTrack` en flux, flottant 32 bits, mono, 48 kHz, usage `USAGE_MEDIA` /
  `CONTENT_TYPE_MUSIC`. Le son passe donc par le mélangeur de sortie musique, comme la musique, puis
  par l'éventuel encodage Bluetooth.
- **Source micro** : `UNPROCESSED` si le téléphone déclare `PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED`,
  sinon `VOICE_RECOGNITION`. La source réellement utilisée est journalisée.
- **Format** : flottant 32 bits si le téléphone l'accepte, sinon PCM 16 bits ; mono, 48 kHz.
- **Effets de capture** : si `AutomaticGainControl`, `NoiseSuppressor` ou `AcousticEchoCanceler` existent
  sur la session de capture, l'app les crée et les désactive ; la liste de ceux effectivement désactivés
  est journalisée. Un effet présent mais non désactivable est signalé dans le journal, sans blocage.
- **Choix du micro** : l'app ne sélectionne pas de périphérique d'entrée (pas d'appel à
  `setPreferredDevice`). Elle capte ce qu'Android route par défaut, c'est-à-dire en pratique le micro
  intégré ; elle ne vérifie ni ne journalise l'identité du micro utilisé.
- **Correction pendant la mesure** : pendant une mesure d'étalonnage, la correction en cours est
  contournée (toutes les bandes et le gain d'entrée à 0 dB, effet maintenu pour ne pas changer la
  latence) ; pendant une mesure de vérification, elle est active.

### 2.3 Déconvolution

Méthode (décision D11) : division spectrale régularisée plutôt que convolution par le filtre inverse
classique de Farina.

- H(f) = Y(f)·X*(f) / (|X(f)|² + ε), où X est le sweep émis et Y l'extrait enregistré.
- ε = 10⁻⁴ × puissance moyenne du sweep dans sa bande (régularisation relative, soit −40 dB).
- Le résultat est multiplié par un gabarit de bande à **phase minimale** (obtenu par cepstre) : gain 1
  de 20 Hz à 20 kHz, raccord en cosinus sur une demi-octave sous 20 Hz et jusqu'à Nyquist au-dessus,
  plancher à −120 dB. La phase minimale évite une pré-oscillation avant le pic, qui serait coupée par la
  fenêtre et fausserait le grave.
- Chaque extrait couvre 0,1 s avant la position prévue du sweep, toute la latence cherchée (2 s), le
  sweep (6 s) et 0,5 s de réponse : 8,6 s, soit une FFT de 2¹⁹ points. Les sweeps sont déconvolués
  deux par deux, chaque paire en une seule FFT (partie réelle et partie imaginaire) ; un sweep restant
  seul l'est à part. Les bords de l'extrait reçoivent un
  fondu de 10 ms.
- Le journal des décisions (D11) indique, en simulation, une erreur sous 0,1 dB de 25 Hz à 19 kHz
  avec la phase minimale, contre 0,6 dB sous 30 Hz sans.

Avec un sweep exponentiel, les produits de distorsion harmonique tombent avant le pic de la réponse
linéaire : environ 0,6 s avant pour l'harmonique 2 avec un sweep de 6 s. Ils restent hors de la fenêtre
d'extraction (40 ms avant le pic). La mesure rejette donc la distorsion harmonique mais ne la
quantifie pas.

### 2.4 Repérage du pic et fenêtrage

- Le pic de chaque sweep est d'abord cherché seul, de −50 ms à +2 s autour de sa position prévue sans
  latence. La **référence** est le sweep net (proéminence ≥ 20 dB) dont la position relative est partagée,
  à ±0,1 s, par le plus de sweeps ; à égalité, le plus net. Les pics des autres sont ensuite cherchés à
  ±0,1 s de cette position. Constat qui a motivé la règle (téléphone de test, 20/12) : une renégociation de
  la liaison Bluetooth pendant le sweep 3 sur 4 a retardé le son ; avant, tout le point était déclaré
  `NO_SIGNAL` (proéminence 12,9 dB) alors que les autres sweeps étaient propres.
- **Proéminence** : rapport (dB) entre le carré du pic et la puissance moyenne de la réponse avant lui
  (jusqu'à 5 ms avant le pic). Un sweep sous 20 dB est **illisible**. À partir de 3 sweeps, un seul
  sweep illisible compte comme le sweep écarté de D47 (3.3) : il sort de la moyenne et les autres doivent
  tous concorder. Sinon (aucun sweep net, un sweep illisible sur 2, ou plus d'un), le point est déclaré
  `NO_SIGNAL`. La latence et la cadence sont alors mesurées sur les sweeps lisibles.
  Justification du code : pour du bruit seul, le maximum de 10⁵ échantillons gaussiens se situe vers
  14 dB au-dessus de leur valeur efficace.
- **Fenêtre de la réponse impulsionnelle** : 500 ms au total, dont 40 ms avant le pic (fondu d'entrée sur
  les 10 premières ms, puis 30 ms à plat), fondu de sortie en cosinus sur les 20 % finaux (100 ms).
  Les 30 ms à plat avant le pic absorbent l'étalement de la réponse quand la cadence de lecture
  Bluetooth varie (voir 2.5).
- La fenêtre de 500 ms garde le son direct, les réflexions et le début de la réverbération : c'est une
  réponse de pièce, pas une mesure quasi anéchoïque. La résolution correspondante est de 2 Hz.

### 2.5 Latence et écart de cadence

- **Latence** : position du pic du sweep 1 moins sa position prévue, l'instant de référence étant
  l'index d'enregistrement où `play()` a été appelé. Cet instant est une borne basse : la latence
  journalisée inclut les tampons de sortie et d'entrée, le lien Bluetooth, l'éventuel bloc de l'effet
  de correction s'il tourne, et le trajet acoustique. Elle n'a pas besoin d'être connue à l'avance.
- **Cadence entre sweeps** (champ `cadence` du journal) : retard mesuré entre le pic du sweep 1 et ceux
  des suivants, comparé à leurs écarts nominaux (7,5 s par sweep, soit 360 000 échantillons) par moindres
  carrés, exprimé en ppm. Le retard est affiné
  à une fraction d'échantillon par la pente de phase de l'interspectre des deux réponses (fenêtre de
  Hann de 2048 points, 200 Hz–8 kHz). Signe : positif si l'enregistrement est plus long que prévu
  (lecture plus lente ou capture plus rapide).
- **Compensation** : le code sait déconvoluer par un sweep étiré du même facteur, mais cette
  compensation est **désactivée** par défaut (`compensateDrift = false`). Raison donnée dans le code :
  elle n'est juste que pour un écart de fréquence constant, alors que les mesures Bluetooth réelles
  montrent une cadence qui varie au cours de la mesure ; la fenêtre élargie avant le pic suffit à garder
  le module exact. Le champ `compensée=false` du journal le rappelle.
- **Déformation** (`déformation=… ms`) : pour chaque sweep après le premier, retard relatif dans l'aigu
  (4–10 kHz) moins retard relatif dans le médium (300 Hz–1 kHz). Proche de 0 si la cadence est restée
  constante pendant les sweeps ; différent de 0 si elle a varié.
- **Sonde d'horloges du téléphone** (diagnostic seulement) : la cadence de lecture et celle de capture
  sont estimées séparément à partir des horodatages Android (`AudioTrack.getTimestamp`,
  `AudioRecord.getTimestamp`) comparés à l'horloge monotone, par moindres carrés, et rapportées au débit
  standard le plus proche (la position de lecture peut être comptée à 44,1 kHz en A2DP). Si ces deux
  cadences sont de quelques ppm alors que l'écart entre sweeps vaut des milliers de ppm, l'écart vient
  d'après le téléphone (lien ou enceinte Bluetooth). Les sous-alimentations de la lecture sont aussi
  relevées : celles qui tombent entre le début du premier sweep et la fin du dernier donnent une ligne
  `AVERTISSEMENT` dans le journal, avec leur nombre et le sweep touché (`UnderrunWatch`). Elles ne refusent pas
  le point par elles-mêmes ; l'écart entre sweeps (3.3) reste le contrôle.

### 2.6 Calcul de la réponse

1. FFT de chaque réponse fenêtrée (complétée par des zéros jusqu'à 65 536 points au moins), puissance
   par raie, ramenée sur une grille logarithmique de **1/48 d'octave de 20 Hz à 20 kHz** (479 points) :
   chaque point reçoit la **moyenne des puissances de toute sa case** (±1/96 d'octave), si bien que toutes
   les raies comptent dans les lissages qui suivent (D64). Là où la case est plus étroite qu'une raie
   (0,73 Hz, donc sous 50 Hz environ), cela revient à une interpolation, sans marche entre les deux cas.
   Aucune pondération (Z).
2. Moyenne **en énergie** des sweeps gardés (moyenne des puissances, pas des dB) : tous, ou tous sauf
   un sweep perturbé (section 3.3).
3. Normalisation : la courbe est décalée pour que la moyenne des dB sur **500 Hz–2 kHz** soit 0 dB.
   La distance à l'enceinte et le volume n'interviennent donc pas.
4. Si une calibration du micro est enregistrée, elle est retranchée à chaque fréquence, puis la courbe
   est renormalisée sur 500 Hz–2 kHz (section 7).

La courbe d'un point est conservée non lissée ; les lissages sont appliqués ensuite selon l'usage
(section 5).

## 3. Contrôles de validité d'un point

Un point est accepté s'il ne présente aucun des problèmes ci-dessous. Tout problème rend le point
« à refaire » ; seuls les points acceptés entrent dans la moyenne.

| Problème | Critère | Bande | Bloquant |
| --- | --- | --- | --- |
| `NO_SIGNAL` | proéminence du pic < 20 dB | — | oui |
| `CLIPPING` | pic d'échantillon capté > −3 dBFS (de 0,2 s avant le sweep 1 à 0,5 s après la fin du dernier) | large bande | oui |
| `LOW_SNR` | RSB par fréquence (1/6 oct) de la moyenne, ramené à 2 sweeps (3.1), < 20 dB en un point quelconque | 100 Hz–5 kHz | oui |
| `SWEEPS_MISMATCH` | écart entre deux sweeps gardés > tolérance (voir 3.3) | bande corrigée | oui |
| `GAIN_MOVED` | bruit de fond avant et après les sweeps différant de plus de 1 dB, dans un sens ou dans l'autre | 500 Hz–8 kHz | oui |

### 3.1 RSB par fréquence

Le RSB n'est pas calculé en large bande sur le signal brut (l'ancien critère de 40 dB de la
spécification a été abandonné, décision D23) mais **après déconvolution, fréquence par fréquence** :

- La densité spectrale du bruit est estimée par Welch (segments de 8192 points, Hann, recouvrement de
  moitié) sur 2 s avant le sweep 1 et sur 1,5 s après le dernier sweep ; on garde le plus fort des deux
  à chaque fréquence.
- Ce bruit est passé dans le même filtre inverse et la même fenêtre que la réponse : puissance attendue
  Σw² · S(f) · |G(f)|². On compare donc la réponse au bruit qu'elle contient réellement.
- Réponse et bruit sont lissés au 1/6 d'octave avant la différence.
- Le RSB rapporté est le **minimum** sur 100 Hz–5 kHz, et sa fréquence. Le code justifie le minimum
  plutôt que la médiane : la correction a besoin de toutes les fréquences de la bande.
- Ordre de grandeur donné par le code : à 20 dB, le bruit vaut 0,1 fois la réponse en amplitude, soit au
  pire 0,8 dB d'erreur sur une raie isolée, et moins de 0,4 dB après lissage 1/6 d'octave et moyenne de
  deux sweeps.
- **Crédit de la moyenne** (D47) : moyenner N sweeps divise par N la puissance du bruit dans
  l'estimation ; son RSB est celui d'un sweep + 10·log10(N). Le seuil de 20 dB ayant été posé pour la
  moyenne de 2 sweeps, le RSB contrôlé (et journalisé `rsbMin`) est celui d'un sweep + 10·log10(N/2),
  N étant le nombre de sweeps **gardés** : +1,8 dB avec 3, +3,0 dB avec 4, 0 avec 2. La précision
  garantie est la même qu'avant D47 ; il faut 18,2 dB par sweep avec 3 sweeps, 17,0 dB avec 4. Le
  biais de puissance du bruit (+0,04 dB à 20 dB, 3.2) ne diminue pas avec la moyenne mais reste sous
  0,1 dB à 17 dB. Le même RSB sert à la bande fiable (3.2). La tolérance entre sweeps (3.3) compare deux
  sweeps isolés : elle garde le RSB d'un seul sweep.

Limite : ce RSB suppose un bruit stationnaire. Un bruit bref pendant un sweep (porte, voix) n'apparaît
pas dans l'estimation du bruit de fond ; il est détecté, s'il est assez fort, par l'écart entre sweeps.

### 3.2 Bande fiable

La « bande fiable » d'un point est la bande autour de 1 kHz où le RSB (1/6 oct) atteint 20 dB, sur la
grille 1/48 d'octave, en enjambant les creux étroits du son décrits ci-dessous. Elle est journalisée
(`bandeFiable=`, `creux=`) et transmise avec le résultat du point. Entre 40 et 100 Hz, et au-dessus de
5 kHz, un RSB inférieur à 20 dB ne refuse pas le point : il **réduit la bande corrigée** (section 5.3).
Le contrôle `LOW_SNR` garantit 20 dB sur 100 Hz–5 kHz, creux enjambés exceptés, pour tout point
accepté ; la restriction ne porte donc en pratique que sur le grave sous 100 Hz et, avec une calibration,
sur l'aigu au-dessus de 5 kHz.

**Creux du son enjambés (D54).** En partant de 1 kHz, quand le RSB passe sous 20 dB, la bande continue au-delà
si les trois conditions suivantes sont réunies (`ReliableBand.pointBand`) : le trou fait au plus 5/12 d'octave (1/3 avant D65)
entre les fréquences fiables de part et d'autre ; le bruit, lissé au 1/3 d'octave (plus large que le creux, pour
que le lissage n'invente pas de montée), n'y dépasse pas de plus de 3 dB son niveau aux deux bords ; au plus
deux creux de chaque côté de 1 kHz. Le RSB baisse alors parce que **le son** creuse (annulation de la pièce à
cette place), pas parce que le bruit monte : refaire le point n'y changerait rien. Le creux est enregistré
(`PointAnalysis.reliableGapsHz`), ne compte pas pour `LOW_SNR`, et n'est jamais corrigé (5.3). Avant D54, la
bande s'arrêtait au premier creux : sur les mesures de la Bose du 19 et du 21/12, une annulation vers 90 Hz à
une seule place coupait tout le grave sous 100 Hz pour la mesure entière, alors que les points étaient fiables
de 45 à 80 Hz, et faisait refuser ce point à plusieurs reprises pour « bruit trop fort ». Prototype et chiffres :
`MethodPrototypeTest` ; tests `SoundDipTest`.

Si le RSB n'atteint pas 20 dB à 1 kHz même, la bande est indéfinie dans l'analyse ; le résultat
transmis vaut alors 100 Hz–5 kHz (seule bande que le contrôle `LOW_SNR` vise). Un tel point est de toute
façon refusé par `LOW_SNR`.

Biais corrigé par cette règle : là où le bruit n'est pas au moins 20 dB sous la réponse, il s'ajoute
à elle en puissance et le niveau mesuré est **surestimé** (+0,04 dB à 20 dB de RSB, +0,4 dB à 10 dB,
+3 dB à 0 dB). Sans restriction, l'EQ prendrait ce surplus pour une bosse et couperait à tort.

**Affichage (D51).** Le RSB par fréquence de chaque point (`PointResult.snrByFreqDb`) est conservé ; son minimum
sur les points utilisés (`BandExplanation.worstMargin`) est enregistré avec le profil, arrondi vers le bas à
0,1 dB pour qu'une marge sous 20 dB le reste. Comme la bande retenue est l'intersection des bandes fiables
(5.3), elle est exactement la bande autour de 1 kHz où ce minimum atteint 20 dB, creux enjambés exceptés (D54) : les écrans Résultat
et Profil tracent le son mesuré, le bruit placé sous lui par cette marge (`BandChartView`), et nomment la cause
de chaque limite (`BandExplanation.lowCause`, `highCause`) : coupure de l'enceinte, bruit, ou micro (bande de
base sans calibration, ou plage du fichier de calibration). Ce tracé n'intervient jamais dans le calcul.
La marge de chaque point est aussi enregistrée (D53, `Correction.pointMarginsDb`) : la fenêtre « Détails » la
trace en traits fins, et la carte nomme le point qui fixe une limite par son bruit, avec la limite que le
bruit des autres points donnerait sans lui (`BandExplanation.lowLimiter`, `highLimiter`). La règle reste la
marge la plus faible : le bruit ajoute de l'énergie à chaque point (biais que la moyenne ne retire pas), gonfle
l'écart-type entre points et peut ne toucher qu'un point (bruit passager).

### 3.3 Écart entre sweeps

Les sweeps d'un même point ne doivent différer que par le bruit. Leur écart est contrôlé **paire par
paire**, **à la
résolution utilisée par le calcul de la correction** (1/12 d'octave sous 300 Hz, 1/3 au-dessus) et
**dans la bande corrigée seulement** (40 Hz–5 kHz sans calibration, 20 Hz–20 kHz avec).

Tolérance à la fréquence f, pour des courbes lissées au 1/N d'octave et un RSB local R (à la même
résolution) :

  tolérance = base + 2 × 20·log10(1 + k·10^(−R/20)), avec k = 3/√(2·L)

où L est le nombre de raies indépendantes dans la fenêtre de lissage (largeur de bande × 0,5 s, au
moins 1 ; toutes sont bien moyennées depuis D64). La base vaut 1 dB jusqu'à 5 kHz et 3 dB au-dessus. Le terme de bruit couvre 99,7 % des cas
(3 écarts-types). En pratique, d'après le code et D23 : environ 1 dB au-dessus de 300 Hz, de 1,8 à
2,1 dB vers 100–160 Hz pour un RSB de 23 à 27 dB.

Au-dessus de la bande corrigée (jusqu'à 16 kHz), l'écart est calculé au 1/3 d'octave et seulement
journalisé, avec un avertissement s'il dépasse la tolérance des aigus. Le code cite des écarts réels
jusqu'à 3,7 dB au 1/6 d'octave vers 13–16 kHz avec un RSB ≥ 40 dB, alors que le cœur restait sous
0,9 dB : longueurs d'onde de 2 à 7 cm, qu'un mouvement millimétrique modifie.

**Sweep écarté** (D47, `PointAnalyzer.keptSweeps`) : à partir de 3 sweeps, si une paire dépasse sa
tolérance mais qu'en retirant **un** sweep toutes les paires restantes la respectent, ce sweep est
écarté et le point est gardé avec la moyenne des autres (le meilleur retrait si plusieurs conviennent).
Un bruit bref (porte, voix) ne touche qu'un sweep ; les autres, qui concordent, désignent lequel. Un
seul sweep au plus est écarté : les sweeps gardés restent majoritaires. Sinon le point est refusé,
comme avec 2 sweeps, où rien ne dit lequel est juste. Les tolérances sont prises sur le RSB de la
moyenne de **tous** les sweeps lisibles : un sweep perturbé ne fait que monter un peu cette moyenne, ce qui
resserre légèrement la tolérance, jamais l'inverse. Le journal donne les sweeps gardés
(`sweepsGardés=1,3/3`) ; l'écart rapporté (`écartSweeps`) est le pire entre sweeps gardés.

### 3.4 Contrôle du gain du micro

Le niveau du bruit de fond avant et après les sweeps est comparé dans la bande 500 Hz–8 kHz (au-dessus
du grondement, là où domine le bruit propre du micro, qui suit son gain). Un écart de plus de 1 dB, dans
un sens ou dans l'autre, signale un gain qui a bougé ou un bruit extérieur apparu : point refusé.

### 3.5 Contrôle de niveau préalable (test de linéarité)

Avant la mesure, un écran joue 1 kHz à −24 dBFS puis à −12 dBFS (2 s chacun, après 1,5 s de silence).
Le niveau capté est lu par projection sur 1 kHz (blocs de 40 ms, Hann), ce qui rejette le bruit hors
d'environ 38 Hz autour de 1 kHz.

| Verdict | Condition principale |
| --- | --- |
| Linéaire | écart capté de 12 dB ± 0,5 dB |
| Limiteur détecté | écart hors tolérance, ou dérive du niveau de plus de 0,5 dB pendant une tonalité |
| Trop faible | tonalité basse à moins de 20 dB au-dessus du bruit (ou 1 kHz non détecté) |
| Saturation | pic capté au-dessus de −3 dBFS |
| Non concluant | 1 kHz qui ne s'arrête pas entre les tonalités, écart incohérent, niveau irrégulier (> 1,5 dB) |

Conseils dérivés : « montez le volume » si la tonalité forte est captée sous −36 dBFS, « baissez » au-
dessus de −12 dBFS. Un limiteur détecté avec un écart d'au moins 11 dB est jugé léger et non bloquant :
la mesure se fait alors avec le sweep à −18 dBFS. En dessous de 11 dB, il faut baisser le volume et
refaire. Ce test ne distingue pas un limiteur du micro d'une compression de l'enceinte : il voit la
chaîne entière.

### 3.6 Contrôle de volume entre points (non bloquant)

La normalisation (2.6) efface le niveau absolu de chaque point : un volume changé entre deux points ne
fausse pas le niveau de la moyenne, mais peut en changer la forme (traitements de l'enceinte qui
dépendent du volume, RSB différent). Pour le repérer, l'app garde le **niveau brut** de chaque point :
la moyenne des dB de la réponse (moyenne des sweeps) sur 500 Hz–2 kHz **avant** normalisation, soit la
valeur que la normalisation retranche. Il est pris avant la calibration du micro. Il ne dépend pas du
niveau du sweep joué (le filtre inverse est calculé sur le sweep joué) ; il suit le volume en aval et,
un peu, la distance.

- **Règle** : écart = niveau brut du point − niveau de référence des points valides de la session
  (acceptés, poids > 0, niveau connu). Avertissement si |écart| > **3 dB**. Référence : à partir de 3 points
  (le point compris), la **médiane de tous**, qu'un point fautif ne peut pas déplacer ; avec 2 points,
  l'autre point (la médiane des deux diviserait l'écart par deux) ; un seul point, pas de contrôle.
  Validé sur le téléphone de test : deux points au même volume (−16,5 et −17,1 dB), un troisième monté
  de 6,9 dB → seul ce dernier avertit (avec la médiane des seuls autres points, les deux points normaux
  avertissaient aussi).
- **Seuil** : 3 dB, au-delà de la variation due au seul déplacement du téléphone (de l'ordre de 1 à
  2 dB). Sur le téléphone de test : ±1 dB d'un point à l'autre au même volume, saut de 12 dB quand le
  volume avait changé (10.1).
- **Affichage** : sous le statut du point mesuré ou sélectionné (« Ce point est x dB plus fort / plus
  faible que les autres… ») ; sur l'écran de résultat, une ligne si au moins un point utilisé dépasse
  le seuil (même règle, sur les points utilisés).
- **Effet** : aucun. Le point reste accepté, le calcul de la correction est inchangé ; l'utilisateur
  décide de refaire les points au même volume. Le niveau brut et l'écart figurent dans les journaux.
- **« Le volume n'a pas changé »** : un point plus près ou plus loin de l'enceinte peut dépasser 3 dB
  sans changement de volume. Ce bouton, sous l'avertissement du point ou du résultat, le masque pour les
  points concernés (`PointEntry.volumeConfirmed`, `MeasureSession.confirmVolume`) ; refaire un point efface sa
  confirmation. Il ne change rien au calcul.
- **Points refusés** (saturation, RSB insuffisant) : le message ne conseille jamais de changer le volume
  pour ce seul point. Il faut faire le silence et refaire le point ; si le volume est vraiment à revoir,
  on le change et on recommence toute la mesure, contrôle de niveau compris.

## 4. Plusieurs points de mesure

| Mode | Points | Place principale | Minimum pour voir le résultat |
| --- | --- | --- | --- |
| Pièce | 5 à 9 (7 par défaut) : centre, gauche, droite, avant, arrière, plus haut, plus bas, puis deux diagonales | centre, poids 2 | 3 points valides |
| Voiture | 6 : 3 au conducteur, 3 au passager | centre de chaque place, poids 2 | 2 points valides |

- **Poids fixes** (D52) : 2 pour la place principale, 1 pour les autres points, pour que deux mesures du même
  endroit se calculent de la même façon. En mode Expert, une option de l'écran de préparation de la mesure (`ExpertSettings`, `AppMode`, D55) permet de choisir 0,5,
  1 ou 2 par point. Les poids utilisés sont enregistrés dans le profil (`Correction.pointWeights`) et la mesure
  de vérification les reprend (`MeasureSession.restoreWeights`) : « avant » et « après » sont moyennés pareil.
- Chaque point est d'abord normalisé (500 Hz–2 kHz), puis les points sont moyennés **en énergie**,
  pondérés : 10·log10(Σwₖ·10^(Lₖ/10) / Σwₖ).
- **Écart-type entre points** : calculé sur les dB des courbes lissées au 1/6 d'octave, pondéré. Il est
  affiché comme une zone autour de la moyenne. Là où il dépasse **6 dB**, la correction visée est mise à
  0 dB à cette fréquence (avec un poids réduit à 0,3) : un écart si grand signale un phénomène qui
  dépend de la position (creux d'interférence) et qu'une EQ unique ne peut pas corriger partout.
- Les décisions du projet (D24) imposent de poser le téléphone sur un support stable, à hauteur
  d'oreille : sur support, deux mesures au même point ont concordé à 0,31 dB rms ; tenu en main, à
  1,9 dB rms avec jusqu'à 6,3 dB d'écart.

## 5. De la mesure à la correction

### 5.1 Courbes intermédiaires

| Courbe | Lissage | Usage |
| --- | --- | --- |
| Moyenne affichée | 1/6 d'octave, renormalisée | graphe, vérification, écart avant/après de la vérification |
| Moyenne pour le calcul | 1/12 d'octave sous 300 Hz, 1/3 au-dessus, renormalisée | seule entrée du calcul de l'EQ |
| Écart-type | sur courbes 1/6 d'octave | zone d'écart, désactivation au-delà de 6 dB |

Le lissage est une moyenne de puissance sur une fenêtre rectangulaire de 1/N d'octave centrée.

### 5.2 Courbes cibles

Toutes sont normalisées sur 500 Hz–2 kHz comme la mesure.

| Cible | Forme | Usage |
| --- | --- | --- |
| Pièce (défaut) | −0,8 dB par octave autour de 1 kHz (+4,5 dB à 20 Hz, −3,5 dB à 20 kHz) | enceinte dans une pièce |
| Voiture | +6 dB sous 100 Hz (6/(1+(f/100)⁴)), puis −1 dB par octave au-dessus de 2 kHz | habitacle |
| Plate | 0 dB | contrôle |

Le choix de la pente pièce découle du principe de fidélité (D30) : viser le rendu d'enceintes neutres
dans une bonne pièce. Ces valeurs sont marquées « provisoires » dans le journal des décisions (D13).
Les cibles Harman (intra 2019, casque 2018, avec ou sans renfort de grave) et champ diffus, issues
d'AutoEq, ne concernent que les profils importés d'écouteurs et de casques.

### 5.3 Bande corrigée et coupure basse

- Bande nominale : **40 Hz–5 kHz** sans calibration, **20 Hz–20 kHz** avec (tous les points doivent être
  calibrés ; un seul point non calibré ramène à 40 Hz–5 kHz).
- **Coupure basse de l'enceinte** : sur la moyenne normalisée, si le bas de la bande corrigée est à plus
  de 10 dB sous la référence 500 Hz–2 kHz, on remonte la grille jusqu'à la première
  fréquence qui repasse au-dessus de −10 dB ; la coupure est la fréquence précédente. La recherche
  s'arrête à 200 Hz. Remonter depuis le bas évite de prendre un creux de pièce du haut grave pour une
  coupure. La recherche part du bas de la bande, pas de 20 Hz (D46) : en dessous, la courbe n'est que du
  bruit, qui pourrait inventer une coupure ou en cacher une. Une exception (D66) : si le bas de la bande est
  encore au-dessus de −10 dB, la coupure est cherchée jusqu'à une octave plus bas, à condition que la courbe
  reste ensuite sous −10 dB sur une demi-octave. Le bruit ne peut pas l'inventer (il ne fait que remonter la
  courbe), et un creux de pièce est plus étroit. La rampe de boost (5.4) part alors de cette coupure ; la
  correction reste à plat sous la bande (5.7).
- **Bande fiable** : la bande nominale est d'abord réduite à l'intersection des bandes fiables (3.2) de
  tous les points utilisés (poids > 0) : bas = maximum des bas, haut = minimum des hauts. Il suffit
  qu'un point soit bruité dans le grave pour que la correction s'y arrête, puisque la moyenne en
  énergie hérite de sa surestimation. Si l'intersection fait moins d'une octave (haut ≤ 2 × bas), l'app
  se replie sur 100 Hz–5 kHz bornée à la bande nominale et l'affiche ; ce cas ne peut pas se produire
  avec des points acceptés (3.2). Quand la bande est réduite, l'écran de résultat l'indique.
- **Creux enjambés (D54)** : les creux de tous les points (3.2) sont réunis, bornés à la bande retenue
  (`ReliableBand.intersect`, `Result.gaps`), puis transmis à l'EQ (`EqDesignConfig.excludedHz`). Dans un creux,
  l'EQ est tenu à plat comme hors des données d'un fichier importé : écart visé 0 à plein poids, aucune cloche
  placée, et le creux est exclu de la tendance large et des écarts avant/après, au calcul comme à la mesure de
  vérification (`DefaultVerificationAnalyzer.rmsToTarget`). Un creux d'un seul point est
  en partie comblé dans la moyenne par les autres points ; le laisser sans correction évite de corriger une
  fréquence où un point est peu fiable, et un EQ ne doit de toute façon pas remonter une annulation. Les creux
  sont enregistrés avec le profil (`gap=`, `pointGap=` par point) et repris au changement de cible ; les
  écrans Résultat et Profil les grisent et nomment la place concernée. La courbe affichée étant la moyenne des points, elle
  peut ne pas creuser à cet endroit, et même y monter ; le texte de l'écran le précise.
- Bande utile = [max(bas de la bande retenue, coupure), haut de la bande retenue]. C'est là que la
  correction est visée, que l'écart avant/après est évalué, et c'est la zone non grisée des graphiques
  (résultat, profil, vérification).
- La bande retenue (avant coupure) et le fait que le micro était calibré sont enregistrés avec le
  profil : un changement de cible après coup (D35) refait le calcul dans la même bande. Les profils
  enregistrés avant cette règle n'ont pas ces informations et sont recalculés sur la bande nominale,
  comme à leur création.
- Journal (`JusteSon/Measure`) : `bandeBase`, `bandesFiables` par point, `bandeRetenue`, `coupureBasse`
  et `bandeCorrigée` à chaque calcul.

### 5.4 Correction visée

À chaque fréquence, écart e = cible − mesure, puis :

| Zone | Correction visée | Poids |
| --- | --- | --- |
| hors bande corrigée (bande fiable, plage de la calibration) | 0 dB | 1 (D46) |
| dans la bande, sous la coupure basse | 0 dB, sans amplification | 0,05 |
| écart-type entre points > 6 dB | 0 dB | 0,3 |
| bosse (e < 0) | max(e, −12 dB) | 1 |
| creux (e > 0) | min(e, tendance de e lissée sur une octave, plafond de boost local) | 1 |

- La **tendance sur une octave** (moyenne des dB de l'écart, calculée dans la bande utile seulement)
  empêche de remplir un creux étroit : seul un déficit large est compensé.
- **Plafond de boost local** : 0 dB à la coupure basse, croissant linéairement en octaves jusqu'à
  +6 dB une octave au-dessus (rampe), puis +6 dB.
- Sous la coupure basse, la correction n'a pas le droit d'amplifier : toute amplification y est
  pénalisée avec un poids 30, et une vérification finale garantit au plus 0,05 dB d'amplification
  (pose d'un plateau grave en coupure, puis réduction des boosts en dernier recours).

### 5.5 Filtres et optimisation

- Filtres biquad RBJ (Audio EQ Cookbook) à phase minimale, à 48 kHz : un plateau grave (départ à la
  coupure, ou 105 Hz sans coupure ; Q entre 0,5 et 1 ; en coupure seulement si une coupure est
  détectée), un plateau aigu (départ 8 kHz, ramené dans la bande : il se place donc vers 5 kHz au plus
  sans calibration ; seulement si la bande monte au-dessus de 2 kHz), puis jusqu'à **10 cloches**.
- Placement glouton : chaque cloche est posée sur le plus grand écart restant (si cet écart dépasse la
  **tolérance de 1 dB**), puis tous les filtres sont réoptimisés par Levenberg–Marquardt (paramètres :
  ln f, gain, ln Q) sur la grille 1/48 d'octave. Une cloche qui n'améliore pas le coût d'au moins 1 %
  n'est pas gardée ; un élagage final retire celles devenues inutiles.
- Bornes : coupure jusqu'à **−12 dB**, boost jusqu'à **+6 dB** (y compris en cumul, pénalisé au-delà) ;
  Q de 0,5 à 10 ; au-dessus de 500 Hz, **Q ≤ 2** (corrections larges seulement) ; une cloche qui amplifie a
  **Q ≤ 1,5** et son centre est au-dessus de la rampe de coupure.
- Régularisation (coût ajouté au résidu) : environ 3 × |gain| par coupure, 10 × |gain| par boost (les
  boosts coûtent plus), et un coût de **30** par dB pour deux filtres de signes opposés proches (moins
  d'une demi-octave environ) qui se combattraient. Chaque filtre garde le signe choisi à sa pose.
- Le plafond de boost de 6 dB est une valeur par défaut du calcul ; il n'est pas réglable dans
  l'interface de la V1.

### 5.6 Préampli, intensité et écart affiché

- **Préampli** : opposé du maximum de la réponse cumulée des filtres sur toute la grille 20 Hz–20 kHz,
  arrondi au dixième de dB supérieur en valeur absolue (par exemple −1,9 dB pour un maximum de
  1,83 dB). Aucun gain net n'est donc appliqué à aucune fréquence ; la correction réduit le niveau
  moyen.
- **Intensité** (curseur 0–100 %) : gains des filtres et préampli multipliés par l'intensité.
- **Écart avant/après du calcul** : valeur efficace de (cible − mesure) et de (cible − mesure −
  correction) sur la bande utile, hors fréquences à écart-type > 6 dB, **après retrait de l'écart
  moyen** (un décalage de niveau n'est pas une erreur), sur la courbe lissée pour le calcul. C'est une
  prédiction sur la courbe des filtres biquad, pas encore sur ce que fait Android (section 6).

### 5.7 Résidu en dehors de la bande

Hors de la bande corrigée (bande fiable, plage de la calibration), la correction visée est nulle **avec
un poids plein** (D46) : le calcul y tient la courbe à plat au même titre qu'il suit la cible dans la
bande, aucune cloche n'y est posée et les écarts affichés ne la comptent pas (`EqDesigner.kt`, `covered`).
Avant D46 ce poids était de 0,05 : une cloche posée au bord de la bande débordait librement (exemple :
bande 99 Hz–5 kHz, grave à −4 dB, +2,8 dB à 80 Hz et −1,5 dB jusqu'à 20 kHz).

Un filtre a une pente : une correction posée juste au bord de la bande déborde encore un peu au-delà
(dans l'exemple : +1,4 dB à 80 Hz, +0,4 dB à 60 Hz, −0,1 dB à 10 kHz ; écart dans la bande 0,77 dB au
lieu de 0,57). C'est le prix de ne pas corriger là où rien de fiable n'a été mesuré. Sur les mesures
réelles de l'enceinte de test (bande 50 Hz–5 kHz), le grave est inchangé et le plateau aigu, qui
débordait de ±1 dB au-dessus de 5 kHz, y reste sous 0,2 dB (comparaison faite le 20/12/2026 sur les
enregistrements de développement, non versionnés ; l'exemple ci-dessus est le test `EqDesignerTest`).

## 6. Application dans Android

### 6.1 Effet utilisé

- `DynamicsProcessing` sur la **session 0** (mélange de sortie) : la correction s'applique à tout le son
  musique du téléphone, avant l'envoi vers l'appareil (donc avant l'encodage Bluetooth).
- Configuration : variante `VARIANT_FAVOR_FREQUENCY_RESOLUTION`, 2 canaux, pré-EQ seul (compresseur
  multibande, post-EQ et limiteur désactivés), **même EQ sur les deux canaux** (pas de correction
  gauche/droite séparée).
- **32 bandes** (nombre fixe, pour mettre l'effet à jour en place sans le recréer). Il y en avait 64 jusqu'à la
  1.0.0-rc4 ; un Pixel 8 Pro (Android 17) n'en gardait que 32, avec la durée de bloc par défaut (D79).
- Après sa création, l'app **relit l'effet** (durée de bloc et bandes du premier canal) et avertit si le téléphone
  n'a pas gardé les réglages demandés (`EffectReadback.problem`, `EqEngine.checkApplied`).
- Durée de bloc imposée : 153,6 ms, d'où une FFT de **8192 points à 44,1 et 48 kHz**, et de 16 384
  points à 88,2 et 96 kHz. La durée par défaut de l'API (10 ms) donnerait 512 points, soit 94 Hz par
  case à 48 kHz, inutilisable dans le grave.
- Latence ajoutée ≈ une taille de FFT : environ 186 ms à 44,1 kHz, 171 ms à 48 kHz (décision D26 :
  précision privilégiée sur la latence ; un léger décalage image/son en vidéo est accepté).

### 6.2 Fonctionnement d'AOSP modélisé par l'app

D'après la lecture du code AOSP consignée dans le code (`DynamicsProcessingMapper`) : traitement par
FFT avec recouvrement de moitié, fenêtres d'analyse et de synthèse en racine de Hann ; chaque bande
applique un **facteur réel constant** (gain de bande × gain d'entrée) à toutes les cases FFT jusqu'à sa
fréquence de coupure haute, sans interpolation entre bandes. Les cases au-delà de la dernière bande ne
reçoivent pas le gain d'entrée, d'où une dernière bande qui monte jusqu'à fs/2.

Conséquence : la réponse réalisée est un escalier de gains, adouci sur environ une case par le noyau
de la fenêtre (±1,5 case), avec une case de 5,86 Hz à 48 kHz et 5,38 Hz à 44,1 kHz. Le facteur étant
réel, la phase appliquée est nulle par bloc : **sur le téléphone, la correction n'est pas à phase
minimale**, contrairement aux biquads calculés (section 9.4).

### 6.3 Conversion des filtres vers les bandes

1. Partition fine : une case par segment jusqu'à 500 Hz, puis des segments de 1/48 d'octave.
2. Fusion des segments voisins qui coûtent le moins à réunir (critère de Ward, pondéré par la largeur
   logarithmique et par l'importance : 1 sur 35 Hz–6 kHz, 0,05 ailleurs), jusqu'à 32 bandes. Les bandes
   se concentrent là où la correction varie.
3. Optimisation des gains de bandes (Levenberg–Marquardt, en dB, bornes −40 / +24 dB, 25 itérations
   au plus) pour que la réponse modélisée colle à celle des filtres sur une grille 1/48 d'octave de
   10 Hz à 20 kHz (poids 1 sur 35 Hz–6 kHz, 0,2 ailleurs).
4. **Gain d'entrée** = min(0, préampli, −(maximum réalisé + 0,05 dB) arrondi au dixième) : le maximum
   de la réponse réalisée est cherché à chaque case et demi-case jusqu'à 20 kHz, pour qu'aucune
   fréquence ne dépasse 0 dB.

### 6.4 Erreur résiduelle de conversion

La conversion n'est pas exacte : une cloche étroite dans le grave (par exemple Q 10 à 50 Hz, soit 5 Hz
de bande passante) est plus fine que la résolution de l'effet. Le journal des décisions (D26) donne,
pour un profil de pièce exigeant à 44,1 kHz, l'erreur efficace du modèle sur 40–300 Hz selon la taille
de bloc :

| Durée de bloc | Erreur rms 40–300 Hz |
| --- | --- |
| 12 ms | 1,73 dB |
| 23 ms | 1,52 dB |
| 46 ms | 0,97 dB |
| 93 ms | 0,61 dB |
| 186 ms (retenu) | 0,46 dB |

Ce tableau a été calculé avec 64 bandes. Sur deux pièces mesurées le 26/12/2026, 32 bandes au lieu de 64 font passer
l'erreur sur 40 Hz–5 kHz de 0,16–0,17 à 0,31 dB, et sur 40–300 Hz de 0,21–0,23 à 0,33–0,34 dB (D79).

Ce modèle ignore les composantes parasites (repliement temporel, modulation au rythme des blocs),
supposées faibles tant que les gains varient doucement d'une case à l'autre. Il suppose aussi que le
constructeur n'a pas remplacé l'implémentation AOSP de l'effet.

### 6.5 Fréquence du mélangeur et bascule par appareil

- La conversion dépend de la fréquence réelle du mélangeur de sortie, lue par
  `AudioTrack.getNativeOutputSampleRate(STREAM_MUSIC)` (48 kHz si inconnue). Sur le téléphone de test :
  44,1 kHz en A2DP, 48 kHz sur le haut-parleur. Une erreur de 44,1 contre 48 kHz décalerait tous les
  bords de bandes d'environ 9 %.
- Chaque sortie (appareil Bluetooth, haut-parleur, filaire) a son propre profil, ou aucun. À chaque
  changement de sortie, la sortie et sa fréquence sont relues plusieurs fois dans les 3 s ; les bandes
  sont recalculées pour la fréquence trouvée, et l'effet passe au nouveau réglage par un fondu d'environ
  200 ms (un palier par demi-bloc de FFT de l'effet, soit 3 paliers espacés d'environ 90 ms, interpolation
  linéaire en dB ; D63). Un appareil sans profil ne reçoit jamais le
  profil d'un autre, ni aucun effet (D48) : l'effet n'existe que tant que la sortie actuelle a une
  correction à appliquer. Il est retiré dès qu'on passe sur une sortie sans correction, et recréé à plat
  puis amené au réglage par le fondu quand on revient sur une sortie corrigée (`eq/EqEngine.kt`,
  `GlobalEffectPolicy`).
- Juste après une connexion, la fréquence lue peut encore être celle de l'ancienne sortie ; les
  relectures différées corrigent ce cas. Un changement de codec sans reconnexion n'est vu qu'au
  prochain événement (incertitude documentée dans `OutputWatcher`).

### 6.6 Téléphones limités à un bloc court (D82)

Un Pixel 8 Pro (Android 17) ramène toute durée de bloc à 10 ms, soit 94 Hz par case à 48 kHz. Des gains différents d'une case à
l'autre n'y corrigent presque pas le grave et créent des fréquences parasites. L'app interroge le téléphone à son démarrage
(`EffectLimits`), sans liste de modèles. Si le bloc long est refusé, la correction est partagée (`SplitEqMapper`) :

- **Grave** : l'égaliseur classique d'Android, 5 bandes fixes (60, 230, 910, 3600 et 14 000 Hz, Q 0,96, niveaux au dB). Seules celles
  de 60 et 230 Hz servent, et uniquement pour baisser : une bande montée ferait baisser tout le volume.
- **Sous 400 Hz environ**, `DynamicsProcessing` n'applique qu'un seul gain. Il rejoint la correction fine en une octave, puis la suit.
- **Résultat simulé** sur deux pièces mesurées (41 Hz–5 kHz) : 3,45 → 2,1 dB (1,2 avec le bloc long) et 6,0 → 4,1 dB (2,8 avec le
  bloc long). Les bosses étroites du grave restent. Le volume perd environ 2 dB de plus.
- Le résultat attendu affiché dans le profil, l'édition des filtres et la vérification tient compte de ces limites. Celui de
  l'écran de résultat et de l'import reste celui du calcul, avec un avertissement. Sans égaliseur classique utilisable, seul le niveau
  d'ensemble du grave est corrigé. L'app l'indique dans les deux cas.

## 7. Calibration du micro

### 7.1 Format accepté

- Fichier texte `.cal` ou `.txt` de type UMIK : une ligne `"Sens Factor = … dB"` facultative, puis des
  paires fréquence (Hz) / écart (dB). Séparateurs espace, tabulation, `;` ou `,` ; virgule décimale
  reconnue ; lignes de commentaire (`*`, `#`, `;`, `//`, `"`) ignorées.
- Rejet si un écart dépasse ±30 dB en valeur absolue (« un micro de mesure s'écarte de quelques dB au
  plus »), ou s'il y a moins de 10 points entre 20 Hz et 20 kHz.
- La sensibilité (« Sens Factor ») est conservée pour information mais **n'est pas utilisée** : la mesure
  est relative (normalisée), sans niveau absolu.

### 7.2 Traitement

- Points hors 20 Hz–20 kHz ignorés ; ramenés sur la grille 1/48 d'octave : moyenne des points tombant
  à ±1/96 d'octave d'un point de grille s'il y en a au moins deux, sinon interpolation linéaire en
  log-fréquence. Au-delà des données, la dernière valeur est maintenue (pas d'extrapolation), avec un
  avertissement.
- Convention : la valeur du fichier est l'écart du micro, **retranché** de la mesure à chaque fréquence ;
  la courbe est ensuite renormalisée sur 500 Hz–2 kHz.
- La calibration est appliquée après l'analyse du point : les contrôles de validité (section 3) portent
  sur la réponse non calibrée, mais sur la bande élargie (voir 7.3) pour l'écart entre sweeps.

### 7.3 Ce qu'elle corrige, et la condition pour qu'elle ait un sens

La calibration corrige la réponse en fréquence du micro dans l'axe où elle a été établie, et rien
d'autre (ni la directivité dans un autre axe, ni le niveau absolu). Elle élargit la bande de correction
à 20 Hz–20 kHz, **dans la limite de la plage couverte par le fichier** : la valeur maintenue au-delà des
données ne dit rien du micro. Bande permise = 20 Hz–20 kHz ∩ plage du fichier, jamais plus étroite que la
bande sans calibration (40 Hz–5 kHz) : un fichier 100 Hz–5 kHz laisse 40 Hz–5 kHz, un fichier 30 Hz–12 kHz
donne 30 Hz–12 kHz (`MicCalibrationBand`). Cette bande borne la bande fiable de chaque point (section 3.2),
donc aussi la correction enregistrée et le changement de cible.

**En V1, la mesure se fait avec le micro qu'Android route par défaut, en pratique celui du téléphone :
l'app ne sait pas utiliser un micro USB de façon délibérée.** Une calibration n'a donc de sens que si
elle décrit **ce micro de ce téléphone**, dans l'orientation utilisée (micro vers le plafond). Le fichier
d'un micro de mesure USB (UMIK ou autre) appliqué au micro du téléphone ne corrige rien : il ajoute la
réponse inverse d'un autre micro et élargit la bande corrigée à des fréquences où la mesure n'est pas
fiable. L'app ne peut pas détecter cette erreur : elle applique la calibration enregistrée à toutes
les mesures suivantes, quel que soit le micro.

## 8. Vérification

- Mesure de contrôle avec la correction **active**, aux mêmes emplacements, avec les mêmes contrôles de
  validité. Le sweep est joué plus fort de la valeur du gain d'entrée négatif (plafond −6 dBFS), pour
  que l'enceinte reçoive le même niveau qu'à l'étalonnage.
- La moyenne est calculée exactement comme à l'étalonnage (normalisation, moyenne en énergie pondérée,
  lissage 1/6 d'octave, renormalisation).
- Trois écarts à la cible, tous en valeur efficace après retrait de l'écart moyen, sur la bande utile
  enregistrée avec le profil, sur des courbes lissées au 1/6 d'octave :

| Écart | Courbe comparée à la cible |
| --- | --- |
| Avant | moyenne d'origine (étalonnage) |
| Prédit | moyenne d'origine + réponse que DynamicsProcessing produit réellement, selon le modèle de 6.2 (bandes et gain d'entrée), à l'intensité du profil |
| Après | moyenne de la mesure de contrôle |

- Messages : « pas plus proche de la cible » si après ≥ avant ; « mais moins que prévu » si après dépasse
  le prédit de plus de 1 dB ; sinon « la correction fonctionne ».
- L'écart « avant » de la vérification est recalculé sur la courbe 1/6 d'octave ; il peut différer un
  peu de celui du calcul (5.6), fait sur la courbe lissée pour le calcul.
- **Contrôle de volume (non bloquant)** : la correction enregistre un niveau de référence, la médiane
  des niveaux bruts (3.6) des points de la mesure d'origine. Pendant la vérification, la correction
  active décale elle-même le niveau 500 Hz–2 kHz (gain d'entrée négatif, gains des filtres) ; le sweep
  joué plus fort n'y change rien (déconvolution par le sweep joué). L'app compare donc
  médiane(niveaux bruts de la vérification) à référence + C, où C est la moyenne des dB sur
  500 Hz–2 kHz de la réponse que DynamicsProcessing produit réellement (modèle de 6.2, gain d'entrée
  compris, à l'intensité du profil). Écart de plus de 3 dB : « Volume différent de la mesure
  d'origine… », sans effet sur les écarts calculés. Profil enregistré avant ce contrôle (sans
  référence) : pas de contrôle.

**Ce que la vérification prouve** : que la correction est bien appliquée au son (l'effet n'est pas
contourné par le téléphone), que le modèle de l'effet est cohérent avec ce qui sort, et que la réponse
**vue par le même micro, aux mêmes emplacements** s'est rapprochée de la cible.

**Ce qu'elle ne prouve pas** : que la réponse réelle s'est rapprochée de la cible. L'erreur du micro
(réponse, directivité) est la même dans les deux mesures et s'annule dans la comparaison ; une
correction qui compense un défaut du micro passe la vérification. Elle ne dit rien non plus des autres
places d'écoute, ni de la phase, ni du comportement à un autre volume.

## 9. Biais et limites

### 9.1 Micro du téléphone non calibré

- **Réponse en fréquence** : non connue. La spécification du projet cite la tolérance du CDD Android pour
  la capture non traitée (±10 dB de 100 Hz à 7 kHz, beaucoup plus large au-dessus). C'est la raison de
  la bande 40 Hz–5 kHz sans calibration. À l'intérieur de cette bande, l'app **suppose** le micro plat :
  toute pente ou résonance du micro entre 40 Hz et 5 kHz passe dans la correction avec le signe opposé.
- **Source VOICE_RECOGNITION** : utilisée quand `UNPROCESSED` n'est pas déclarée (cas du téléphone de
  test). Rien dans le code ne garantit l'absence d'un filtrage fixe du constructeur sur cette source
  (passe-haut par exemple) ; seuls les effets AGC, NS et AEC exposés par l'API sont désactivés.
- **Roll-off grave** : un micro de téléphone peut perdre du niveau dans le grave. L'app n'en sait rien.
  Effets possibles : une coupure basse détectée trop haut (le grave de l'enceinte paraît plus faible
  qu'il n'est), et un déficit grave que la correction voudrait compenser (limité par la règle « boost ≤
  tendance », la rampe au-dessus de la coupure et le plafond de 6 dB).
- **Directivité** : dans l'aigu, le micro et le boîtier du téléphone sont directifs et créent des
  réflexions et diffractions propres à l'objet. La consigne (micro vers le plafond) rend la mesure
  reproductible, pas exacte. C'est une des raisons de la limite à 5 kHz et des Q ≤ 2 au-dessus de 500 Hz.
- **Exemplaires** : deux téléphones du même modèle peuvent différer ; une calibration par modèle n'est
  pas proposée en V1.

### 9.2 Position et nombre de points

- La moyenne de 5 à 9 points dans un rayon de l'ordre de 50 cm autour de la tête (spécification)
  réduit le poids des interférences locales, mais ne caractérise que cette zone. Les autres places
  de la pièce ne sont pas corrigées pour elles-mêmes.
- La moyenne en énergie remplit partiellement les creux étroits qui se déplacent d'un point à l'autre
  et garde les bosses communes (modes) : c'est voulu, la correction porte sur ce qui est commun.
- Peu de points (3 au minimum en pièce) donnent un écart-type peu représentatif : la désactivation à
  6 dB devient alors peu fiable.
- Les emplacements ne sont pas vérifiés : l'app ne sait pas où le téléphone a été posé.

**Répétabilité constatée** (22/12/2026 ; 52 enregistrements, une seule enceinte Bose, un seul téléphone, une seule
pièce). Refaite de nombreuses fois, la courbe moyenne d'une séance resterait environ 95 fois sur 100 dans ces limites :

| Zone | Courbe moyenne d'une séance |
| --- | --- |
| 50–300 Hz | environ ±2 dB |
| 300 Hz–5 kHz | environ ±1 dB |

- Estimation par tirage au sort des points d'une même séance, puis par comparaison de séances entières. Contrôle sur les
  trois séances complètes de 7 points du 22/12 au soir, courbes affichées ramenées au même niveau moyen entre 300 Hz et
  5 kHz : écart-type d'une séance de 0,6 dB dans les deux zones ; deux séances diffèrent de moins de 1,8 dB à 95 % des
  fréquences, de 2,7 dB au plus.
- La source principale est la place du téléphone (environ 1 dB dans le grave, 0,5 dB au-dessus), loin devant les
  répétitions du sweep sur un même point (0,2 dB dans l'extrême grave, moins de 0,05 dB ailleurs).
- **C'est une répétabilité, pas une exactitude** : l'erreur du micro (9.1) est la même à chaque mesure, donc la répétition
  ne la révèle pas, et elle n'est pas comptée. Ces chiffres ne valent pas pour une autre enceinte, un autre téléphone ou
  une autre pièce, et l'app ne les affiche pas.

### 9.3 Modes de pièce et creux non comblables

Une annulation (interférence destructive entre le son direct et une réflexion, ou nœud de mode) ne se
comble pas avec de l'énergie : ajouter du niveau à cette fréquence augmente aussi le signal qui s'annule.
L'app en tient compte de trois façons : pas de boost au-delà de la tendance de l'écart lissée sur une
octave, boosts larges (Q ≤ 1,5) et coûteux, et désactivation là où l'écart-type entre points dépasse
6 dB. Conséquence assumée : l'écart après correction ne descend pas à zéro. Les bosses (modes
excités), elles, se réduisent bien par une coupure. Le temps de décroissance d'un mode n'est corrigé
qu'indirectement, par la réduction de son amplitude au point mesuré.

### 9.4 Amplitude seulement, pas de phase ni de temps

- Les filtres calculés sont des biquads IIR à phase minimale (export Equalizer APO identique). Une
  correction à phase minimale d'une résonance elle-même à phase minimale corrige aussi en partie sa
  phase : c'est un argument de la spécification.
- **Sur le téléphone, cet argument ne tient pas** : DynamicsProcessing applique des gains réels par case
  FFT (phase nulle par bloc), avec une latence d'environ 170 à 186 ms. Seul le module est reproduit, à
  l'erreur de conversion près (6.4). Le comportement temporel d'une correction appliquée par blocs FFT
  (repliement temporel, pré-écho éventuel sur des gains qui varient vite d'une case à l'autre) n'est pas
  modélisé par l'app ; le code le suppose faible pour des gains qui varient doucement.
- Aucun alignement temporel, aucune correction de la réponse impulsionnelle, aucune gestion séparée des
  voies ou des canaux.

### 9.5 Bluetooth et traitements de l'appareil

- **Traitements propres à l'enceinte ou à l'autoradio** (loudness, compression, renfort de grave
  dépendant du volume) : la mesure décrit la chaîne au volume utilisé pendant la mesure. À un autre
  volume, la réponse peut changer et la correction ne plus convenir (risque R5). L'app ne le détecte
  pas, sauf en partie par le test de linéarité à 1 kHz.
- **Volume variable entre points** : chaque point est normalisé, donc un volume changé entre deux
  points (par exemple un point refusé refait plus fort) ne décale pas la moyenne ; mais si l'enceinte
  traite le son selon le volume, la forme de ce point diffère et la moyenne mélange deux états de
  l'enceinte. L'app avertit au-delà de 3 dB d'écart de niveau brut (3.6), sans refuser le point ; sous
  3 dB, un changement de volume passe inaperçu.
- **Volume** : l'app ne lit ni ne modifie le volume. Avec le volume absolu Bluetooth, le réglage du
  téléphone peut être transmis à l'enceinte et agir sur son traitement interne ; cette interaction
  n'est pas mesurée.
- **Compression non linéaire** : un sweep à −18 dBFS crête a une valeur efficace constante, très
  différente de celle de la musique. Une enceinte qui compresse selon le niveau ou la fréquence peut se
  comporter autrement en musique qu'en mesure.
- **Codec** : le sweep et la musique traversent l'encodage Bluetooth (SBC, AAC, etc.). Le codec et son
  éventuelle coupure dans l'aigu font partie de la réponse mesurée ; ils ne sont pas identifiés.
- **Rééchantillonnage** : le sweep est généré à 48 kHz ; si le mélangeur tourne à 44,1 kHz (A2DP sur le
  téléphone de test), Android rééchantillonne. Son effet près de 20 kHz n'est pas caractérisé par l'app.
- **Cadence** : l'horloge de l'enceinte diffère de celle du téléphone et la cadence de lecture peut
  varier pendant un sweep (jusqu'à environ 3 000 ppm d'après les mesures du sprint 2 citées dans le code).
  Effet sur le module : un écart de cadence ε décale l'échelle des fréquences de la même proportion
  (0,3 % pour 3 000 ppm, environ 1/230 d'octave), et étale la réponse impulsionnelle de quelques ms, ce
  que la fenêtre de 30 ms à plat avant le pic absorbe (tolérance donnée par le code : ±5 000 ppm sur
  40 Hz–16 kHz).
- **Latence** : de 390 à 970 ms mesurés au sprint 1 selon le code ; la recherche s'arrête à 2 s.

### 9.6 Niveau absolu et sécurité

L'app ne mesure aucun niveau en dB SPL : tout est relatif (dBFS au micro, courbes normalisées). Elle ne
peut donc pas garantir le niveau acoustique visé par la spécification (75 à 80 dB SPL), seulement un
niveau suffisant au-dessus du bruit (RSB) et sans saturation du micro.

### 9.7 Linéarité du micro et de la chaîne

Le test à 1 kHz (−24 puis −12 dBFS, écart attendu 12 ± 0,5 dB) détecte un contrôle de gain ou un
limiteur dans la chaîne entière, à une seule fréquence et à deux niveaux. Il ne prouve pas la linéarité
à d'autres fréquences ni à d'autres niveaux. Au sprint 1, le micro du téléphone de test s'est montré
linéaire de −15 à −48 dBFS (risque R2). Pendant chaque mesure, seul le contrôle du bruit de fond
avant/après (± 1 dB, 500 Hz–8 kHz) surveille un gain qui bouge.

### 9.8 Bruit ambiant

Le RSB par fréquence garantit au moins 20 dB sur 100 Hz–5 kHz. En dehors (grave sous 100 Hz, où le
bruit de fond est souvent le plus fort ; aigu avec une calibration), la correction s'arrête là où un
point descend sous 20 dB (sections 3.2 et 5.3) : une pièce bruyante réduit donc la bande corrigée au
lieu de fausser la correction. Le seuil de 20 dB borne le biais à environ 0,04 dB sur la puissance
moyenne ; l'écart aléatoire d'une raie reste celui décrit en 3.1. Un bruit non
stationnaire n'est vu que par l'écart entre sweeps. Le bruit propre du micro limite le RSB dans les
pièces très calmes.

### 9.9 Écouteurs et casques

Le micro du téléphone ne peut pas mesurer un casque (il faut un coupleur ou une oreille artificielle) ;
l'app refuse de jouer le sweep si la sortie est un casque ou des écouteurs reconnus comme tels (types
filaires, USB, BLE casque, prothèse auditive ; classe Bluetooth casque ou écouteurs), ou si l'appareil
a été réglé comme casque ou écouteurs dans l'app. La classe « mains libres », que déclarent aussi beaucoup
d'autoradios, est laissée passer avec un avertissement (D45 ; `safety/OutputGuard.kt`).
Un appareil Bluetooth de classe casque ou écouteurs que l'utilisateur a réglé comme enceinte ou voiture, après
confirmation, est aussi laissé passer avec un avertissement (récepteur Bluetooth branché sur une enceinte, D73) :
l'app ne peut pas vérifier ce choix.
De même, l'app refuse de jouer le sweep sur le **haut-parleur du téléphone** (D56) : le micro est dans le même
boîtier, à quelques centimètres, et entend le son collé au téléphone plutôt que ce qui arrive à l'oreille ;
déplacer le téléphone d'un point à l'autre déplace les deux, et la réponse mesurée mélange celle du haut-parleur
et celle du micro non calibré. Ce refus évite aussi de mesurer le téléphone par erreur quand une enceinte
Bluetooth s'est déconnectée.
Une sortie Bluetooth A2DP dont la classe ne peut pas être lue (permission refusée) est laissée passer
avec un avertissement. Pour ces appareils, on importe une mesure faite ailleurs (AutoEq, REW, FRD, CSV),
normalisée à 0 dB à 1 kHz, et l'EQ inverse vise une cible Harman ou champ diffus (8 cloches au plus,
boost ≤ 6 dB, coupure ≥ −15 dB, Q de 0,18 à 6, poids réduit à 0,3 au-dessus de 10 kHz). Si le fichier ne
couvre qu'une partie du spectre, l'EQ reste à plat en dehors de sa plage (écart visé nul à plein poids,
aucune cloche, écarts rms calculés dans la plage seulement ; `dataLowHz`/`dataHighHz` de
`dsp/EqDesigner.kt`, plage lue par `dsp/TextFileImporter.kt`). La fiabilité
dépend alors entièrement de la mesure importée et de l'écart entre l'exemplaire mesuré et celui de
l'utilisateur.

### 9.10 Écart entre DynamicsProcessing et les filtres calculés

- Erreur de conversion des 32 bandes (6.4), surtout dans le grave.
- Le modèle de l'effet suppose l'implémentation AOSP ; un constructeur peut l'avoir remplacée. Seule la
  mesure de vérification le révèle.
- Certaines applications ou certains téléphones peuvent contourner ou refuser l'effet global ; l'app
  peut aussi perdre le contrôle de l'effet au profit d'une autre application d'effets (journalisé).
- L'export Equalizer APO reproduit les biquads, pas les bandes : sur PC, la correction est celle du
  calcul (phase minimale, sans latence), pas celle du téléphone.

### 9.11 Autres limites relevées dans le code et la documentation

- **Une seule correction pour les deux canaux** : la mesure est mono (le même signal sur les deux voies
  d'une enceinte stéréo, captées ensemble), et le même EQ est appliqué à gauche et à droite.
- **Fenêtre de 500 ms fixe** : dans une pièce très réverbérante, une partie de la queue reste hors
  fenêtre ; dans le grave, la résolution de 2 Hz ne sépare pas des modes très rapprochés.
- **Mesure en voiture moteur au ralenti** (si l'autoradio s'éteint moteur coupé) : la spécification
  accepte une mesure moins fiable sous 60 Hz ; l'app ne le signale pas dans le résultat.
- **Profils recalculés vers une autre cible** sans nouvelle mesure (D35) : exacts pour les profils
  enregistrés depuis le sprint 7 (courbe d'entrée du calcul conservée), approchés pour les plus anciens.
- **Bascule d'appareil** : un léger clic est possible au changement d'appareil Bluetooth (limite connue
  de la notice).

## 10. Exemple réel

Mesures du 20/12/2026, un seul point, téléphone Ulefone Armor X31 Pro (Android 14), enceinte Bose Solo
en Bluetooth A2DP. Le téléphone ne déclare pas la source `UNPROCESSED` : capture en
`VOICE_RECOGNITION`. Une **calibration synthétique de test** était chargée : les contrôles ont donc été
faits sur la bande élargie 20 Hz–20 kHz, et la bande corrigée était 20 Hz–20 kHz avant la détection
de la coupure.

### 10.1 Passage 1 : rejeté

| Champ | Valeur | Lecture |
| --- | --- | --- |
| problèmes | `CLIPPING`, `SWEEPS_MISMATCH` | deux motifs de refus |
| pic | −0,42 dBFS | au-dessus de la limite de −3 dBFS : saturation probable du micro ou du convertisseur |
| sweep | −13,71 dBFS | niveau efficace capté, 40 Hz–16 kHz |

Le niveau capté était 12,3 dB plus fort qu'au passage 2. L'app ne change pas le volume : la différence
vient d'un réglage de volume modifié entre les deux passages. L'écart entre sweeps est vraisemblablement
une conséquence de la saturation (une chaîne qui écrête n'est plus linéaire), sans qu'on puisse le
prouver avec ces seuls chiffres.

### 10.2 Passage 2 : accepté

| Champ du journal | Valeur | Signification |
| --- | --- | --- |
| plan | 2 × 6,0 s | deux sweeps de 6 s |
| sweep | −26,02 dBFS | niveau efficace capté du sweep, 40 Hz–16 kHz |
| bruit | −57,65 dBFS | bruit de fond avant les sweeps, même bande |
| rsbLargeBande | 31,6 dB | (sweep − bruit) en puissance, rapporté au bruit ; diagnostic seulement |
| pic | −12,45 dBFS | 9,45 dB de marge sous la limite de −3 dBFS |
| latence | 468,5 ms | du lancement de la lecture au pic du sweep 1 (borne haute de la latence réelle) |
| cadence | 3159 ppm, non compensée | écart entre les pics des deux sweeps rapporté à l'écart nominal de 7,5 s |
| rsbMin | 28,1 dB à 2248 Hz | minimum du RSB par fréquence (1/6 oct) sur 100 Hz–5 kHz ; seuil 20 dB |
| bandeFiable | 42–18 780 Hz | bande autour de 1 kHz où le RSB atteint 20 dB, creux du son enjambés (`creux=`, D54) |
| écartSweeps | 0,24 dB à 2153 Hz | plus grand écart dans le cœur, à la résolution du calcul (1/3 oct à cette fréquence) |
| horloges du téléphone | lecture −53 ppm, capture −1 ppm | cadences mesurées côté téléphone |

RSB par fréquence (1/6 d'octave) :

| Fréquence (Hz) | 40 | 63 | 100 | 200 | 500 | 1000 | 2000 | 5000 | 10 000 | 16 000 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| RSB (dB) | 18 | 30 | 33 | 47 | 46 | 41 | 38 | 39 | 37 | 44 |

Réponse du point, lissée au 1/6 d'octave, normalisée sur 500 Hz–2 kHz :

| Fréquence (Hz) | 40 | 63 | 100 | 160 | 250 | 500 | 1000 | 2000 | 4000 | 8000 | 16 000 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| Niveau (dB) | −31,9 | −8,2 | −1,9 | 4,8 | 8,8 | 7,8 | 0,9 | −2,9 | −3,3 | −3,1 | 8,2 |

Coupure basse détectée vers 50 Hz (passage de −10 dB entre 40 et 63 Hz). Le journal de ce passage,
antérieur à la règle de la section 5.3, donnait une bande corrigée de 50 Hz à 20 kHz. Avec la règle
actuelle, la bande nominale 20 Hz–20 kHz est d'abord réduite à la bande fiable 42 Hz–18,8 kHz, puis
relevée à la coupure : bande corrigée de 50 Hz à 18,8 kHz.

### 10.3 Ce qu'on peut en conclure

- **Qualité de capture** : le RSB de 28 dB au minimum dans le cœur dépasse le seuil de 20 dB. D'après
  l'ordre de grandeur du code (section 3.1), l'erreur due au bruit y reste nettement sous 0,4 dB après
  lissage. Les deux sweeps concordent à 0,24 dB : la mesure est **répétable** à ce point.
- **Grave** : à 40 Hz, la réponse est à −31,9 dB et le RSB à 18 dB ; ce point est sous la coupure, où la
  correction n'amplifie jamais. Le chiffre de −31,9 dB lui-même est peu précis (RSB faible), mais il
  ne sert qu'à situer la coupure.
- **Cadence** : 3159 ppm entre les deux sweeps, soit environ 23,7 ms de plus que prévu sur 7,5 s, alors
  que les horloges du téléphone ne s'écartent que de −53 et −1 ppm. L'écart vient donc d'après le
  téléphone (lien Bluetooth ou enceinte), comme au sprint 2. Sur le module, un tel écart décale
  l'échelle des fréquences d'environ 0,3 % et reste absorbé par la fenêtre (tolérance ±5 000 ppm selon
  le code) ; la concordance de 0,24 dB entre sweeps va dans ce sens.
- **Latence** : 468,5 ms, dans la plage de 390 à 970 ms observée au sprint 1, très au-dessus des 100 à
  300 ms supposés par la spécification initiale.
- **Mesure prise avant la calibration** : la courbe ci-dessus est celle que journalise l'analyse, avant
  l'application de la calibration (la calibration est retranchée ensuite, dans le résultat transmis).
  Elle montre donc la réponse vue par le micro du téléphone.

### 10.4 Ce qu'on ne peut pas en conclure

- **La forme de la courbe n'est pas la réponse de l'enceinte** : elle inclut le micro du téléphone non
  calibré, la source `VOICE_RECOGNITION`, la pièce et la position. La bosse de +8,8 dB vers 250 Hz peut
  venir de la pièce (mode, proximité d'une paroi) autant que de l'enceinte ; un seul point ne permet pas
  de trancher. La remontée de +8,2 dB à 16 kHz est hors de la bande fiable d'un micro de téléphone non
  calibré : elle ne doit pas être interprétée.
- **La bande au-dessus de 5 kHz est un artefact du test** : elle n'a été ouverte que parce qu'une
  calibration (synthétique) était chargée. En usage réel avec ce micro et sans calibration qui le décrive,
  la bande serait 50 Hz–5 kHz. Avec une calibration qui ne correspond pas au micro, l'EQ aurait tenté de
  couper la remontée à 16 kHz, qui est peut-être un défaut du micro : c'est le risque décrit en 7.3.
- **Un point n'est pas une mesure de pièce** : il en faut au moins 3 valides (7 proposés).

### 10.5 Compression de l'enceinte et niveau du sweep

Au test de linéarité du sprint 1, l'enceinte Bose Solo a compressé d'environ 0,6 dB à −12 dBFS
numérique (écart capté d'environ 11,4 dB au lieu de 12 dB). Ce résultat sort de la tolérance de ±0,5 dB
(« limiteur détecté ») mais reste au-dessus de 11 dB (« limiteur léger, non bloquant »), d'où un sweep
à −18 dBFS, 6 dB sous le niveau où la compression a été vue. La compression à −18 dBFS n'a pas été
mesurée : on suppose qu'elle est moindre, sans le prouver.

## 11. Pour aller plus loin

Pistes identifiées dans la documentation du projet, sans engagement de date :

- **Micro de mesure USB calibré** : sélection explicite du périphérique d'entrée, contrôle de son
  identité, et calibration associée à ce micro. C'est la condition pour que la bande 20 Hz–20 kHz soit
  fiable (la spécification vise ±1 dB sur 20 Hz–20 kHz dans ce cas). La V1.1 « Studio » (D37) prévoit
  la mesure d'une source externe en stéréo.
- **Calibration du micro du téléphone par référence** : mesurer la même enceinte avec un micro calibré
  et avec le téléphone, et en déduire la correction du micro du téléphone (calibration par modèle,
  story US-17 ; précision attendue par la spécification : environ ±1 dB sous 5 kHz, ±3 dB au-dessus).

## 12. Sources dans le code

Chemins relatifs à la racine du dépôt. `dsp/…` = `dsp/src/main/kotlin/io/github/mpastilles/justeson/dsp/`,
`app/…` = `app/src/main/java/io/github/mpastilles/justeson/`.

| Section | Fichiers principaux |
| --- | --- |
| 2.1 Signal | `dsp/ExpSweep.kt`, `dsp/SweepPlan.kt`, `app/measure/MeasureContract.kt` (`PointConfig`), `app/flow/MeasureSession.kt` (niveau en vérification) |
| 2.2 Lecture et capture | `app/measure/MeasureAudio.kt`, `app/measure/SweepPointMeasurer.kt`, `app/correction/CorrectionHub.kt` (contournement pendant la mesure) |
| 2.3 Déconvolution | `dsp/Deconvolution.kt`, `dsp/SweepInverse.kt`, `dsp/Fft.kt`, `docs/decisions.md` (D11) |
| 2.4 Pic et fenêtre | `dsp/PointAnalyzer.kt` (`PointAnalysisConfig`, `prominenceDb`), `dsp/Deconvolution.kt` (`extractAt`, `window`) |
| 2.5 Latence et cadence | `dsp/PointAnalyzer.kt`, `dsp/ClockDrift.kt`, `app/measure/ClockRate.kt`, `app/measure/SweepPointMeasurer.kt` (`ClockProbe`) |
| 2.6 Réponse | `dsp/FrequencyResponse.kt` (`LogGrid`, `fromImpulse`, `normalized`), `dsp/SpatialAverage.kt` |
| 3 Contrôles | `dsp/PointAnalyzer.kt` (`reliableBand`), `app/measure/SweepPointMeasurer.kt` (`toResult`), `dsp/NoiseSpectrum.kt`, `dsp/MeasurementChecks.kt`, `dsp/LevelConsistency.kt` (volume entre points), `app/flow/MeasureSession.kt` (`levelDeviationDb`), `app/measure/DefaultRoomAnalyzer.kt` (`levelCheck`), `docs/decisions.md` (D23) |
| 3.5 Linéarité | `dsp/ToneLinearity.kt`, `app/audio/MicLinearity.kt`, `app/audio/MicLinearityTester.kt`, `app/flow/MeasurePlan.kt` (`LevelGuide`), `app/LevelCheckActivity.kt` |
| 4 Points | `app/flow/MeasurePlan.kt`, `dsp/SpatialAverage.kt`, `dsp/RoomAnalysis.kt`, `app/ResultActivity.kt`, `docs/decisions.md` (D24) |
| 5 Correction | `dsp/EqDesigner.kt`, `dsp/Smoothing.kt`, `dsp/TargetCurves.kt`, `dsp/RoomAnalysis.kt`, `dsp/Biquad.kt`, `dsp/ReliableBand.kt`, `app/measure/DefaultRoomAnalyzer.kt`, `app/correction/CorrectionRetarget.kt`, `docs/decisions.md` (D12, D13, D30) |
| 6 Android | `dsp/DynamicsProcessingMapper.kt`, `dsp/AndroidEq.kt`, `app/eq/EqEngine.kt`, `app/eq/EqService.kt`, `app/correction/CorrectionHub.kt`, `app/devices/OutputWatcher.kt`, `docs/decisions.md` (D26) |
| 7 Calibration | `dsp/TextFileImporter.kt`, `dsp/ImportContract.kt`, `app/measure/MicCalibrationStore.kt`, `app/measure/SweepPointMeasurer.kt` |
| 8 Vérification | `app/correction/DefaultVerificationAnalyzer.kt`, `app/correction/VolumeCheck.kt`, `app/flow/MeasureSession.kt`, `app/VerificationActivity.kt` |
| 9 Biais | `app/safety/OutputGuard.kt`, `dsp/HeadphoneEq.kt`, `app/correction/CorrectionRetarget.kt`, `docs/risques.md`, `docs/notice.md`, spécification (racine du dépôt) |
| 10 Exemple | journaux produits par `dsp/PointAnalyzer.kt` (`summary`, `snrSummary`) et `app/measure/SweepPointMeasurer.kt` (`logCurve`, `ClockProbe`), `docs/risques.md` (R5) |
