# Notice d'utilisation

## 1. Principe
Juste son joue un son de test (un « sweep » de 20 Hz à 20 kHz) sur votre enceinte, l'enregistre avec le micro
du téléphone, en déduit la réponse de l'enceinte dans votre pièce, puis calcule un égaliseur qui la rapproche
d'une courbe cible. Cet égaliseur est appliqué à tout le son du téléphone.

Au premier lancement, une courte introduction illustrée (5 pages) présente ce principe ; on peut la passer, et
la revoir dans **Réglages › Revoir l'introduction**. L'app demande ensuite l'autorisation Bluetooth, qui sert à reconnaître vos appareils ;
si vous répondez « Plus tard », un rappel avec le bouton **Autoriser** reste sur l'accueil. Chaque écran de l'accueil et chaque étape de la mesure ont
aussi leur page animée, montrée au premier passage et revisible par l'icône **?** à droite du titre de l'écran.

**Modes Normal et Expert.** En haut de l'accueil, choisissez **Normal** (par défaut : l'essentiel pour mesurer et
corriger, textes courts) ou **Expert** (toutes les fonctions et les explications techniques : graphique « Pourquoi
corriger de … à … ? », liste des filtres, export Equalizer APO, chiffres de chaque point, outils). Le mode ne change
que l'affichage : la mesure, le calcul et les profils sont les mêmes. Les fonctions marquées *(Expert)* ci-dessous
ne s'affichent qu'en mode Expert. Une barre de niveau, comme un afficheur de volume, montre le mode : à moitié (vert menthe) en
Normal, au maximum (violet) en Expert ; les boutons de l'app prennent la couleur du mode, et glissent avec la
barre quand on change de mode. Les couleurs des
courbes ne changent pas : mesure en orange, correction (EQ) en rose framboise, résultat attendu en vert.

## 2. Mesurer une enceinte
1. Connectez l'enceinte au téléphone (Bluetooth) et envoyez-lui le son. Réglez son volume à un niveau moyen.
2. Sur l'accueil, la carte de l'appareil connecté propose l'étape suivante : confirmez son type si l'app le demande, puis
   touchez **Mesurer cet appareil** (**Nouvelle mesure** s'il a déjà une correction). Le type de
   l'appareil donne le lieu (pièce ou voiture) ; l'app ne le demande que pour un autre type. Choisissez la courbe cible (*Pièce* par défaut,
   *Plate*, *Voiture*) et le nombre de points (5 à 9).
3. **Un avertissement** annonce un son fort : prévenez votre entourage, éloignez les animaux. Entre 22 h et 7 h,
   l'app le rappelle. Le test ne joue jamais sur un casque, des écouteurs ou le haut-parleur du téléphone (son
   propre micro ne peut pas le mesurer, D56) : connectez d'abord l'enceinte à corriger.
4. **Support du téléphone** : posez-le sur un support stable (pile de livres, pied), à hauteur d'oreille, à la
   place d'écoute, micro vers le plafond. Ne le tenez pas en main. Restez immobile et silencieux, à l'écart.
5. **Contrôle du niveau** : un son de 1 kHz vérifie que le micro capte assez fort sans saturer. Suivez le
   conseil (monter ou baisser le volume de l'enceinte), puis continuez.
6. **Les points** : l'écran montre un schéma de la pièce vu de dessus. Placez le téléphone à la position
   indiquée ; le premier point est votre place d’écoute principale (là où vous vous asseyez d’habitude, téléphone
   à hauteur d’oreilles), les autres se placent autour. Touchez **Mesurer ce point** : un compte à rebours de
   10 s laisse le temps de s’éloigner ou de sortir de la pièce (**Lancer maintenant** pour ne pas attendre),
   puis attendez la fin du sweep. Une petite mélodie annonce la fin : montante si le point est bon, descendante
   s’il est à refaire. Le contrôle de niveau commence et finit de la même façon.
   Un point « à refaire » (bruit, saturation) est signalé : touchez **Refaire**. La place principale compte
   double ; l'option **Modifier le poids des points** de l'écran de préparation *(Expert)* permet de régler le poids de
   chaque point. Il faut au moins 3 points valides. Un point bon peut signaler un « creux de la pièce » à
   une fréquence : c'est une annulation propre à cette place, normale ; inutile de refaire le point, ce
   creux ne sera simplement pas corrigé.
7. En voiture : véhicule à l'arrêt, moteur coupé, contact mis, portes et vitres fermées, ventilation coupée,
   EQ de l'autoradio à plat, loudness et effets coupés.

## 3. Résultat, correction et intensité
- Le graphe montre la mesure moyenne (avec la zone d'écart entre les points), la cible, la correction et le
  résultat attendu. La zone grisée est hors de la bande corrigée.
- Sans calibration de micro, la correction est limitée à la bande où le micro du téléphone est fiable
  (environ 40 Hz–5 kHz).
- La carte **Pourquoi corriger de … à … ?** (écrans Résultat et Profil) montre le son mesuré et, sous lui, le
  bruit de fond enregistré : là où l'écart passe sous 20 dB, souvent dans le grave, la mesure n'est pas assez
  sûre et l'app n'y corrige rien. Elle dit aussi ce qui fixe chaque limite (bruit, coupure de l'enceinte, micro).
  **Détails : marge sur le bruit** ouvre la courbe de cet écart avec le seuil de 20 dB. Pour élargir la bande :
  mesurer au calme, ou un peu plus fort.
- **Appliquer cette correction** enregistre un nouveau profil pour l'appareil actuel et l'active.
- Dans l'écran du profil : **Intensité** (100 % = correction entière, 0 % = aucun changement) ; **Maintenir
  pour écouter sans correction** pour comparer avant / après ; **Éditer les filtres** pour modifier fréquence,
  gain et Q à la main (*Rétablir le calcul d'origine* annule vos retouches) ; interrupteur **Correction active**.
- **Retour à l'accueil** : icône maison à droite du titre, ou bouton en bas de page, sur les écrans Résultat, Profil et
  Vérification. Si la correction n'est pas encore enregistrée, l'app demande confirmation : les points mesurés seraient perdus.

## 4. Vérification
**Mesure de vérification** (accueil ou écran du profil) refait une mesure correction active, avec le même nombre de
points, et compare l'écart à la cible avant / attendu / mesuré. Le profil doit être celui de l'appareil connecté.

## 5. Mes appareils et profils
- **Mes appareils** liste les appareils audio connus. Chacun a un nom, un type d’appareil (enceinte, voiture,
  écouteurs, casque, autre) qui oriente le son visé proposé pour les nouvelles mesures, un interrupteur
  d'activation et ses profils.
- Un appareil qui vient d’être connecté apparaît tout seul ; sinon, touchez **Actualiser**.
- Pour changer le son visé d'un profil existant, ouvrez-le : le choix **Son visé** recalcule la correction à
  partir de la mesure enregistrée, sans nouvelle mesure, avec écoute en direct. Un profil importé tout fait
  (ParametricEQ.txt) n'a pas de mesure : son son visé ne peut pas être changé.
- Le profil coché est chargé automatiquement à chaque connexion de l'appareil. Un appareil nouveau est signalé
  par une notification et par une carte sur l'accueil : confirmez le type qu'il déclare ou choisissez-en un autre.
  Un récepteur Bluetooth branché sur une enceinte peut se déclarer comme casque : choisissez **Enceinte** et confirmez,
  la mesure est alors permise. Le type reste modifiable dans la fiche de l'appareil tant qu'il n'a pas de profil mesuré.
- Vous pouvez renommer, supprimer un profil ou « oublier » un appareil. La suppression est immédiate, sans
  question : un bandeau en bas de l'écran propose **Annuler** pendant quelques secondes. Autorisez Bluetooth pour
  que les appareils soient reconnus.

**Raccourcis.** Un appui long sur l'icône de l'app propose **Nouvelle mesure** et **Mes appareils**. Dans les
réglages rapides d'Android (volet déroulant, crayon pour modifier), ajoutez la tuile **Juste son** : elle active
ou met en pause la correction automatique, comme l'interrupteur de l'accueil, et affiche le profil en cours.

## 6. Importer des écouteurs ou un casque
**Importer un profil** (sur l'accueil quand le casque est connecté, ou dans la fiche de l'appareil) accepte :
- une **mesure** de casque ou d'écouteurs (CSV, TXT, export REW, FRD) téléchargée par vos soins : l'app calcule
  l'EQ vers une cible Harman (intra 2019 pour écouteurs, casque 2018 pour casques ; variantes sans renfort de
  grave, champ diffus ou plate pour les connaisseurs) ;
- un **profil déjà calculé** (ParametricEQ.txt d'AutoEq, Equalizer APO) enregistré tel quel ;
- une **calibration de micro** est reconnue, mais elle se charge dans Accueil → Outils (section 7).
Choisissez l'appareil, le nom du profil, puis **Enregistrer le profil**. L'écoute en direct est possible quand
l'appareil choisi est celui qui joue la musique. Une mesure d'écouteurs n'a pas de mesure de vérification.

### Où trouver la mesure de votre casque ou de vos écouteurs

Le micro du téléphone ne peut pas mesurer un casque : il faut un banc de mesure (oreille artificielle).
Des passionnés et des laboratoires publient gratuitement leurs mesures pour des milliers de modèles ; le
projet libre **AutoEq** les rassemble. L'app n'embarque pas ces mesures (leur licence n'est pas précisée) :
vous téléchargez vous-même celle de votre modèle, en deux minutes, depuis le navigateur du téléphone.

**1. Trouver votre modèle**
- Ouvrez la liste des modèles d'AutoEq :
  `https://github.com/jaakkopasanen/AutoEq/blob/master/results/INDEX.md`
- Cherchez le nom de votre modèle (menu du navigateur → « Rechercher dans la page »), par exemple
  « WF-1000XM5 ». Plusieurs mesureurs peuvent l'avoir mesuré.
- Si vous avez le choix, préférez dans cet ordre : **oratory1990**, **crinacle**, puis les autres
  (Rtings, Innerfidelity…). C'est l'ordre recommandé par AutoEq : les premiers mesurent sur les bancs les
  plus proches de ceux qui ont servi à définir les cibles Harman.

**2. Télécharger le bon fichier** — deux possibilités :

| Fichier | Où le trouver | Avantage | Limite |
| --- | --- | --- | --- |
| **Mesure brute (recommandé)** | `measurements/<mesureur>/data/<in-ear ou over-ear>/<modèle>.csv` dans le dépôt AutoEq | L'app calcule la correction elle-même ; vous choisissez et changez le son visé (Harman, sans renfort de grave…) | — |
| **Profil tout fait** | le dossier du modèle dans `results/…` (lien de la liste), fichier `<modèle> ParametricEQ.txt` | Exactement le profil publié par AutoEq | Son visé figé, ne peut pas être changé dans l'app |

Exemple de mesure brute (oratory1990, écouteurs Sony WF-1000XM5) :
`https://github.com/jaakkopasanen/AutoEq/blob/master/measurements/oratory1990/data/in-ear/Sony%20WF-1000XM5.csv`

En mode Normal, l'aide de l'app (« Où trouver la mesure de mon casque ? ») indique le profil tout fait, plus
simple ; en mode Expert, elle détaille aussi la mesure brute.

Sur la page du fichier, touchez le bouton **« Download raw file »** (icône de téléchargement, ou menu « ⋯ »).
Le fichier arrive dans le dossier **Téléchargements** du téléphone.

**3. L'importer dans Juste son**
1. Connectez le casque, puis Accueil → **Importer un profil** (ou, depuis la fiche de l'appareil, **Importer un profil pour cet
   appareil**) → choisissez le fichier dans Téléchargements.
2. Gardez le son visé proposé (Harman intra 2019 pour des écouteurs, Harman casque 2018 pour un casque)
   ou essayez les autres avec de la musique dans le casque : l'écoute en direct fait entendre la
   différence tout de suite.
3. Vérifiez l'appareil affiché, ou touchez **Changer d'appareil** pour choisir votre casque dans la liste (il n'y est pas ? Connectez-le en Bluetooth : la liste se met
   à jour, sinon touchez **Actualiser la liste** ; puis choisissez son type, écouteurs ou casque), puis **Enregistrer le profil**. Il s'appliquera
   tout seul à chaque connexion.

**Bon à savoir**
- **Réglez le casque comme lors de la mesure** : égaliseur de l'application du fabricant désactivé (ou
  « plat »), et pour un casque à réduction de bruit, le mode habituel (réduction de bruit activée en général).
  Sinon les deux corrections s'additionnent.
- **Embouts et placement** comptent beaucoup pour des écouteurs : un embout mal ajusté fait perdre du grave
  que la correction ne peut pas compenser.
- Deux exemplaires d'un même modèle peuvent différer de 1 à 2 dB, et l'oreille de chacun aussi : si le
  résultat vous semble trop chargé en grave, essayez la variante « sans renfort de grave », ou baissez
  l'intensité.
- Votre modèle n'est pas dans la liste ? Toute mesure au format texte fréquence / niveau en dB fonctionne
  (export REW, FRD, CSV d'autres sites de mesure). À défaut, prenez la mesure d'un modèle très proche de la
  même marque, avec une intensité réduite.

## 7. Calibration du micro *(Expert)*
Accueil → **Outils** → **Calibration du micro** (le seul endroit où elle se charge) : importez un fichier de calibration décrivant **le micro de ce téléphone** : la correction peut
alors couvrir 20 Hz–20 kHz. Un fichier de micro de mesure USB (UMIK…) ne s'applique pas : la mesure utilise
le micro du téléphone. *Retirer la calibration* ramène la correction à la bande limitée (40 Hz–5 kHz).

## 8. Exporter vers Equalizer APO *(Expert)*
Dans l'écran du profil (ou du résultat), **Exporter (Equalizer APO)** / **Copier le profil Equalizer APO** donne
un texte utilisable sur un ordinateur avec Equalizer APO.

## 9. Dépannage
- **« L’égaliseur de ce téléphone est moins précis dans les graves »** : Android limite l'égaliseur de ce modèle. Les graves sont
  corrigés par larges zones, et les bosses étroites restent. Ce n'est pas une erreur de mesure. Le volume peut aussi baisser un peu.
- **« Ce téléphone n’applique qu’une partie de la correction »** : l'égaliseur d'Android n'a pas gardé tous les réglages
  demandés par l'app. Le son peut être loin du résultat attendu. Signalez-le avec le journal de mesure.
- **La correction ne s'entend pas** : vérifiez *Correction active* et que l'appareil est activé dans *Mes
  appareils*. L'effet est global mais certaines applications ou certains téléphones le contournent : essayez
  une autre application de lecture.
- **« Son trop faible / trop fort »** : ajustez le volume de l'enceinte et refaites le contrôle du niveau.
- **Points refusés** : bruit ambiant ou mouvement ; faites le silence, rapprochez le téléphone, refaites.
- **Appareil Bluetooth non reconnu** : touchez **Autoriser** sur l'accueil (ou Réglages Android > Applications).
- **Clic au changement d'appareil Bluetooth** : normal, limite connue.
- **Le profil ne se recharge pas au démarrage** : ouvrez l'app une fois ; évitez les « optimisations de
  batterie » qui bloquent les applications en arrière-plan.
- **La notification de Juste son a disparu** : normal quand aucun appareil corrigé n'est connecté. L'app s'arrête alors
  toute seule au bout de 20 secondes environ, et repart à la connexion de l'appareil Bluetooth.
- **Mesure instable / fausse** : lancez l'écran de contrôle du niveau ; certains téléphones compressent le
  micro (limiteur), l'app le signale.
