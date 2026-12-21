# Traduction de Juste son

Ce dossier rassemble ce qu'il faut pour traduire l'interface et garder les traductions cohérentes (D46).
La langue d'origine de l'application est le français ; l'anglais (`res/values/`) est la langue de repli
(D44). Les deux font foi : on traduit depuis l'anglais et on lève les ambiguïtés avec le français.

| Fichier | Rôle |
| --- | --- |
| `README.md` (ce fichier) | Contexte, règles communes et glossaire source, valables pour toutes les langues. |
| `check_strings.py` | Contrôle d’un fichier traduit : clés, ordre, paramètres, pluriels CLDR, échappements. |

## L'application, pour situer chaque chaîne

Juste son mesure une enceinte, une chaîne hi-fi ou l'autoradio d'une voiture au micro du téléphone (un
« sweep » est joué, le micro l'enregistre à plusieurs « points » autour de la place d'écoute), calcule un
égaliseur correctif et l'applique à tout le son du téléphone. Chaque appareil audio (enceinte Bluetooth,
casque, voiture, haut-parleur du téléphone…) garde ses « profils » de correction ; le bon profil se charge
quand l'appareil se connecte. On peut aussi importer une mesure de casque (projet AutoEq) ou un profil
déjà calculé. Public : mélomanes non spécialistes, mais aussi amateurs d'audio qui connaissent le jargon.

Les écrans : Accueil, Préparer la mesure, Contrôle du niveau, Points de mesure, Résultat, Mes appareils,
Appareil, Profil de correction (son visé, intensité, avant/après), Modifier les filtres, Mesure de
vérification, Importer un profil, Réglages (langue, calibration du micro, sauvegarde, à propos), Tests
techniques (test du micro, test d'EQ global), notifications.

Pour comprendre une chaîne : chercher sa clé dans le code (`grep -rn "R.string.<clé>\|R.plurals.<clé>"
app/src/main/java`). Les vues sont construites en Kotlin (pas de XML de mise en page) ; un libellé de
bouton est passé à `button(...)`, un titre d'écran vient de `android:label` dans le manifeste.

## Règles communes

1. **Exactitude d'abord** : le texte décrit exactement ce que fait l'écran. Les mises en garde de sécurité
   (son fort, voisins, animaux, ne pas coller l'oreille) et d'honnêteté de la mesure (« peut fausser »,
   « moins fiable ») gardent toute leur force : ne pas les adoucir, ne pas les durcir.
2. **Vocabulaire du système Android d'abord**, puis celui des applications audio courantes dans la langue
   (lecteurs de musique, égaliseurs, réglages Bluetooth), puis seulement une formulation nouvelle.
3. **Registre** : celui qu'emploie le système Android dans la langue (tutoiement ou vouvoiement, forme
   impérative ou infinitive des boutons). Le reprendre des chaînes déjà traduites et le tenir partout.
4. **Clés, ordre et structure identiques** à `res/values/strings.xml`. Paramètres `%1$s`, `%2$d`… gardés à
   l'identique (on peut les déplacer dans la phrase), `%%` reste `%%`, `\n` gardés au même nombre (ce sont
   des paragraphes ou des listes).
5. **Pluriels** : fournir exactement les catégories CLDR de la langue (le script de contrôle les connaît),
   pas une copie de l'anglais.
6. **Échappements** : apostrophe droite `'` toujours écrite `\'` (ou apostrophe typographique si la
   langue l'emploie) ; guillemet droit `"` écrit `\"` — de préférence, les guillemets typographiques de la
   langue (« », „ “, 「」, “ ”…). `&` s'écrit `&amp;`.
7. **Typographie de la langue** : guillemets, espaces (insécables là où la langue en met), points de
   suspension `…`, majuscules (phrase, pas Title Case sauf usage de la langue), chiffres et unités.
8. **Ne se traduisent pas** : « Juste son » (nom de l'app), Equalizer APO, AutoEq, Harman, REW, FRD,
   ParametricEQ, CSV, TXT, UMIK, oratory1990, crinacle, GitHub et les chemins
   (`github.com/…`, `measurements → … → data`, « Download raw file », « in-ear », « over-ear »,
   qui sont des noms de dossiers et de boutons du site, en anglais), les codes de filtres PK, LSC, HSC,
   LS, HS, les unités dB, dBFS, Hz, kHz, ms, RMS, Q, et « session 0 ». Bluetooth, USB et Bluetooth LE
   restent tels quels sauf graphie officielle locale.
9. **Écriture de droite à gauche (arabe, ourdou)** : ne pas insérer de marques de direction à la main ;
   écrire la phrase naturellement, les paramètres et unités latines s'intègrent seuls.

## Glossaire source

| Anglais | Français | Sens |
| --- | --- | --- |
| measurement / measure | mesure / mesurer | Procédure acoustique complète (plusieurs points). |
| sweep | sweep | Signal de test : sinusoïde dont la fréquence glisse du grave à l'aigu. Garder le terme de l'audio dans la langue (souvent « sweep » ou l'équivalent de « balayage »). |
| point | point | Une position du téléphone pendant la mesure ; « refaire le point » = recommencer cette position. |
| device | appareil | Appareil audio de sortie : enceinte, casque, écouteurs, voiture, haut-parleur du téléphone. |
| speaker | enceinte | Enceinte (hi-fi, Bluetooth). « Phone speaker » = haut-parleur intégré du téléphone, terme distinct. |
| headphones / earbuds | casque / écouteurs | Casque (arceau, sur ou autour des oreilles) / écouteurs intra-auriculaires. |
| headset | casque (avec micro) | Dans les tests : sortie portée sur la tête, où l'on ne joue pas de son fort. |
| audio output / output | sortie audio / sortie | Là où part le son du téléphone en ce moment. |
| profile | profil | Correction enregistrée (jeu de filtres) d'un appareil. |
| correction | correction | Égalisation appliquée à tout le son du téléphone. |
| EQ / equaliser | EQ / égaliseur | Égaliseur ; « EQ » abrégé dans les écrans techniques. |
| target curve / target / target sound | courbe cible / cible / son visé | Courbe de réponse visée ; « son visé » = le choix d'une cible pour un profil (Pièce, Voiture, Plate). |
| Room / Car / Flat | Pièce / Voiture / Plate | Modes de mesure et cibles (« Plate » : courbe plate, sans coloration). |
| filter: peak / low shelf / high shelf | filtre : pic / plateau grave / plateau aigu | Filtres paramétriques (peaking, low-shelf, high-shelf) : termes d'égaliseur de la langue. |
| gain, Q, frequency | gain, Q, fréquence | Réglages d'un filtre. Q reste « Q ». |
| preamp / overall level | préampli / niveau global | Atténuation globale qui évite la saturation. |
| intensity | intensité | Dose de correction appliquée, 0 à 100 %. |
| before / after (A/B) | avant / après | Comparaison avec et sans correction. |
| verification measurement | mesure de vérification | Nouvelle mesure, correction active, pour vérifier le gain. |
| level check | contrôle du niveau | Vérifie que le micro capte assez fort, sans saturation. |
| (microphone) calibration | calibration (du micro) | Fichier d'écart du micro par fréquence. |
| limiter / clipping / compression | limiteur / saturation / compression | Défauts de la chaîne audio ou du micro. |
| signal-to-noise (ratio) | rapport signal/bruit | |
| background noise / noise floor | bruit de fond / plancher de bruit | |
| reliable band | bande fiable | Plage de fréquences où la mesure est assez propre pour corriger. |
| cutoff | coupure | Fréquence basse en dessous de laquelle l'enceinte ne produit plus de son. |
| head unit | autoradio | Poste audio de la voiture ; « ignition on (accessory mode) » = contact mis, mode accessoires. |
| live listening / preview | écoute en direct / aperçu | On entend la cible choisie avant d'enregistrer. |
| automatic correction / paused | correction automatique / en pause | Interrupteur principal de l'accueil. |
| backup / export / import | sauvegarde / exporter / importer | Fichier de tous les appareils et profils. |
| Forget this device | Oublier cet appareil | Comme dans les réglages Bluetooth d'Android. |
| diffuse field | champ diffus | Cible historique pour casques. |
