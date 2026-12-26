# Journal des décisions

Chaque décision qui engage le projet est notée ici : ce qui a été choisi, pourquoi, les autres
options et qui a tranché. Statuts : **Validée** (Mathias a tranché), **À valider** (proposée par
l'agent, en attente de Mathias), **Remplacée**.

## Décisions prises pendant la spécification

| # | Décision | Statut |
| --- | --- | --- |
| D1 | Android seul en V1 (iOS interdit l'EQ global aux applis tierces) | Validée |
| D2 | Kotlin natif | Validée |
| D3 | Licence GPL v3, open source, aucun traceur ni SDK Google ou tiers | Validée |
| D4 | Pondération Z pour toute la mesure et la correction (A ou C seulement pour un sonomètre) | Validée |
| D5 | Filtres à phase minimale (biquads IIR, zéro latence), pas de FIR à phase linéaire | Validée, amendée par D26 pour l’application sur le téléphone |
| D6 | Micro interne comme cas nominal (pas de micro calibré), limiteur du micro à neutraliser | Validée |
| D7 | Nom du dépôt et de l'app : `juste-son`, privé au départ | Validée |

## Décisions prises par l'agent pendant le premier lot de code (à revoir)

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
- **Révision sprint 3 (première mesure réelle, Bose Solo, 7 points)** : l'ancien calcul donnait
  7,9 → 6,4 dB, avec un plateau grave +6 dB qui amplifiait sous la coupure de l'enceinte (≈ 50 Hz)
  et des filtres qui se combattaient. Désormais :
  - bande utile = [max(40 Hz, coupure basse), 5 kHz] : rien n'y est visé en dessous, et l'écart
    avant/après y est évalué (rms après retrait de l'écart moyen, comme la vérification) ;
  - coupure basse détectée en montant depuis le bas (un creux de pièce dans le haut grave n'en est
    pas une) ; aucune amplification sous la coupure (contrainte forte, plateau grave limité aux
    coupures, vérification finale ≤ 0,05 dB) ; boost permis croissant sur l'octave au-dessus ;
  - boosts larges seulement (Q ≤ 1,5), posés là où un boost est voulu ; chaque filtre garde son signe ;
  - régularisation : coût par dB de gain (3 pour une coupure, 10 pour un boost), coût des filtres
    de signes opposés proches, élagage des filtres devenus inutiles.
  Même mesure : 5,0 → 2,8 dB sur 50 Hz–5 kHz (plancher fixé par les règles : 2,1 dB), 9 coupures
  et un boost large, préampli −1,9 dB.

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

## Décisions proposées pour le sprint 1

### D16. Interface et légèreté — À valider
Exigence de Mathias (18/12/2026) : l'app doit être **la plus légère possible**.

Ordres de grandeur d'un APK de version finale, réduit par R8 (minification et suppression des
ressources inutilisées), pour une app de cette taille. Ce sont des estimations ; la taille réelle
sera mesurée par la CI dès le sprint 1.

| Option | APK estimé | Conséquence |
| --- | --- | --- |
| A. Vues Android natives, sans bibliothèque d'interface | 0,3 à 0,8 Mo | La plus légère et la plus rapide au démarrage. Un peu plus de code à écrire pour l'interface. |
| B. Vues + AppCompat + Material Components | 1,5 à 2,5 Mo | Composants prêts à l'emploi, mais inutiles avec Android 9 minimum. |
| C. Jetpack Compose + Material 3 | 2 à 4 Mo | Écriture d'interface la plus rapide, démarrage un peu plus lent, la plus lourde. |

Dans les trois cas, la courbe de réponse est dessinée à la main (pas de bibliothèque de
graphiques) et le cœur `dsp` pèse moins de 100 Ko.

**Recommandation : A.** L'app a peu d'écrans (moins de 10) et Android 9 minimum fournit déjà les
composants et le thème Material de base. Compose ou AppCompat multiplieraient la taille par 3 à 5
sans bénéfice visible pour l'utilisateur.

### D20. Cible de taille et règles de légèreté — Validée (Mathias, 18/12/2026)
- **Limite** : APK de version finale de **5 Mo maximum**, fixée par Mathias. La CI échoue au-delà.
- **Règles** : R8 et suppression des ressources inutilisées activés ; aucune bibliothèque native ;
  images en vectoriel uniquement ; langues limitées au français et à l'anglais ; aucune
  bibliothèque ajoutée sans justification et validation.
- Avec 5 Mo, les trois options de D16 tiennent dans la limite ; les vues natives restent les plus
  légères.

## Décisions appliquées au lancement du sprint 1 (18/12/2026)

Mathias a lancé le développement (« tu vas faire le développement de cette application »). Les
recommandations en attente sont appliquées ; chacune reste réversible si Mathias en décide autrement.

| # | Décision appliquée | Statut |
| --- | --- | --- |
| D8 | Module `dsp` en Kotlin pur, module `app` Android qui l'utilise | Appliquée |
| D9 | Aucune bibliothèque externe pour le calcul | Appliquée |
| D10 | `GPL-3.0-or-later` | Appliquée |
| D16 | Interface en vues Android natives, sans AppCompat ni Compose (le modèle Compose d'Android Studio est retiré) | Appliquée |
| D17 | Android 9 minimum (API 28) | Appliquée |
| D18 | Aucune dépendance d'exécution pour l'instant (pas même AndroidX) | Appliquée |
| D19 | Aucune permission `INTERNET` | Appliquée |

### D21. Chaîne de build unifiée — Appliquée
- Le projet Android Studio local (AGP 9.5.3, Gradle 9.6, Kotlin 2.2.10) et le dépôt (`dsp`, Gradle
  8.14) sont fusionnés : Gradle 9.6 pour tout, plugin Kotlin JVM 2.2.10 pour `dsp`, Kotlin intégré
  d'AGP 9 pour `app`, versions centralisées dans `gradle/libs.versions.toml`.
- Identifiant de l'app : `io.github.mpastilles.justeson` (même espace de noms que `dsp`).
- Les 27 tests du sprint 0 passent sans modification avec cette chaîne.

### D22. Organisation du développement — Appliquée
- Un agent principal supervise. Les parties d'interface, de plomberie Android et de CI sont confiées à
  des sous-agents ; les calculs acoustiques (test du micro, mesure, EQ) à des sous-agents plus capables.
- Chaque fin de sprint, le superviseur vérifie lui-même le livrable sur le téléphone de Mathias par
  ADB (Ulefone Armor X31 Pro, Android 14) avec l'enceinte Bluetooth connectée.

## Décisions de la revue du sprint 2 (19/12/2026)

### D23. Règle d'acceptation d'un point — Validée par Mathias
- Un point est refusé si ses deux sweeps s'écartent, dans la bande corrigée (40 Hz–5 kHz) et à la
  résolution de la correction (1/12 d'octave sous 300 Hz, 1/3 au-dessus), de plus de **1 dB au-delà
  de ce que le bruit de la pièce explique** : seuil = 1 + 2·20·log10(1 + k·10^(−RSB/20)),
  k = 3/√(2N). En pratique ≈ 1 dB au-dessus de 300 Hz, ≈ 2 dB en dessous.
- Au-dessus de la bande corrigée, un écart est seulement signalé dans le journal.
- RSB par fréquence ≥ 20 dB après déconvolution sur 100 Hz–5 kHz.
- Pourquoi : un seuil fixe de 1 dB refusait de bons points dans le grave au moindre bruit de fond ;
  un RSB de 40 dB en large bande était irréaliste dans une pièce d'habitation.

### D24. Mesure téléphone posé, jamais en main — Validée par Mathias
- Constat sur le téléphone : sur support, deux mesures au même point concordent (rms 0,31 dB) ;
  tenu en main, rms 1,9 dB et jusqu'à 6,3 dB d'écart, et des points refusés (corps qui réfléchit et
  absorbe, micro-mouvements qui déplacent les creux de l'aigu).
- L'écran de préparation et l'écran de mesure demandent de poser le téléphone sur un support
  stable (pile de livres, pied), à hauteur d'oreille, et de rester immobile, silencieux et à l'écart.

### D25. Licence : GPL v3 ou ultérieure maintenue — Décidée par Mathias (19/12/2026)
- Question : empêcher qu'un tiers récupère et vende l'app.
- Options étudiées : PolyForm Noncommercial 1.0.0 (vente interdite, pas d'F-Droid), Apache 2.0
  (vente et code fermé permis), Apache 2.0 + Commons Clause (vente interdite, rédaction floue,
  pas d'F-Droid), GPL v3 (vente permise mais code dérivé obligatoirement publié sous GPL).
- Décision : **GPL-3.0-or-later** conservée ; la publication F-Droid du sprint 6 reste possible.

### D26. Latence de la correction sur le téléphone : précision maximale — Décidée par Mathias (19/12/2026)
- Amende D5. Android ne permet pas d'insérer nos propres biquads dans tout le son sans root ; le seul
  outil système, DynamicsProcessing, travaille par blocs FFT et ajoute donc un retard.
- Précision mesurée par le modèle (44,1 kHz, profil de pièce exigeant, rms 40–300 Hz) : 12 ms → 1,73 dB,
  23 ms → 1,52 dB, 46 ms → 0,97 dB, 93 ms → 0,61 dB, 186 ms → 0,46 dB.
- Décision : « c'est une appli de musique », on garde le plus précis : FFT 8192 (≈ 186 ms à 44,1 kHz,
  ≈ 170 ms à 48 kHz). Un léger décalage image/son reste visible en vidéo ; c'est accepté.
- D5 reste vraie pour le calcul et l'export Equalizer APO (filtres à phase minimale, sans latence).

### D27. Sprint dédié à la charte graphique — Décidé par Mathias (19/12/2026)
- Un sprint « Charte graphique » s'insère entre le sprint 5 (écouteurs) et le sprint de publication,
  qui devient le sprint 7 (V1 publiable).
- Contenu : palette, typographie, icône et logo, mise en page de tous les écrans, thèmes clair et
  sombre, captures pour F-Droid. Toujours en vues natives sans bibliothèque (D16).
- Placé après le sprint 5 pour que tous les écrans existent, et avant la publication pour que les
  testeurs et les captures F-Droid voient l'app finale.

### D28. Données AutoEq — Validée par Mathias (19/12/2026)
- Les courbes cibles (Harman intra 2019, Harman casque 2018, champ diffus) viennent du dépôt AutoEq,
  sous licence MIT (compatible GPL) : embarquées avec la mention de copyright et la licence.
- Les mesures d'écouteurs du dépôt (oratory1990, crinacle, Rtings…) ont une licence non précisée :
  pas embarquées, pas versionnées ; l'utilisateur importe le fichier qu'il a téléchargé (spec).

### D29. Enregistrements bruts des mesures — Décidé par Mathias (19/12/2026)
- Version de développement (téléphone de Mathias) : tous les enregistrements WAV sont conservés
  (`Android/data/<app>/files/points/`, ≈ 2 Mo par point), sans limite.
- Version publiée : aucun enregistrement conservé ; seules les courbes et les profils sont gardés
  (quelques Ko). À mettre en place avant la V1 (sprint 7).

### D30. Principe de fidélité et cibles d'écouteurs — Décidé par Mathias (19/12/2026)
- Principe directeur : « le son le plus fidèle à ce que l'auteur a voulu faire », c'est-à-dire le
  rendu d'enceintes neutres dans une bonne pièce (conditions du mixage).
- Enceintes et voiture : cible pièce (−0,8 dB/octave), déjà conforme.
- Écouteurs et casques : cibles Harman d'AutoEq embarquées (D28). Par défaut Harman intra 2019
  (écouteurs) et Harman casque 2018 (casques) ; variantes « sans renfort de grave » proposées pour
  la neutralité la plus stricte ; champ diffus et plate en option experte.

### D31. Charte graphique — Décidée par Mathias (19/12/2026)
- Ambiance « studio sobre » : fonds neutres (gris anthracite en sombre, gris très clair en clair),
  une seule couleur d'accent **bleu-vert / turquoise**.
- Thème clair et sombre, qui suit le réglage du téléphone ; les deux soignés.
- Icône (révisée au sprint 7, variante choisie par Mathias) : enceinte de monitoring de studio complète
  (caisson noir, tweeter, boomer à cône blanc, sans marque) sur fond gris-blanc clair, courbe turquoise
  cernée de noir qui s’aplanit. Version initiale : membrane d’enceinte de monitoring de studio (cône blanc, type HS7, sans marque ni logo
  d'un fabricant) avec une courbe de fréquence par-dessus.
- Toujours en vues natives, sans bibliothèque (D16) ; icône en vectoriel (adaptative + monochrome).

### D32. Tests techniques masqués dans la version publiée — Décidé par Mathias (19/12/2026)
- La section « Tests techniques » de l'accueil (test EQ global méthodes A/B, test du micro) n'apparaît
  que dans la version de développement ; la version publiée garde un accueil simple.
- L'app n'utilise que la méthode A (effet global, session 0) ; la méthode B (sessions annoncées par
  les lecteurs) reste un outil de diagnostic.

### D33. Dépôt public à la publication — Décidé par Mathias (19/12/2026)
- Le dépôt reste privé pendant le sprint 7 ; Mathias le rend public lui-même au moment de publier
  la V1, après relecture. Condition pour F-Droid (code source public).

### D34. Clé de signature — Décidé par Mathias (19/12/2026)
- Mathias génère et conserve lui-même la clé de signature (avec une sauvegarde) ; le superviseur ne
  voit jamais le mot de passe. La clé et ses paramètres restent hors du dépôt.

### D35. Son visé modifiable sur un profil — Décidé par Mathias (19/12/2026)
- Sur l'écran d'un profil, un choix « Son visé » recalcule l'égalisation depuis la courbe mesurée
  enregistrée, sans nouvelle mesure, avec écoute en direct ; gardé seulement si on l'enregistre.
- Enceinte / voiture / autre : pièce, voiture, plate. Écouteurs / casque : Harman (avec ou sans
  renfort de grave), champ diffus, plate.
- Filtres retouchés à la main : avertissement avant recalcul. Profil importé tout fait (sans
  mesure) : choix grisé, avec explication.
- La « Catégorie » devient « Type d'appareil » (liste des sons visés proposés et son par défaut des
  nouvelles mesures), placée après les profils.

### D36. Type d'appareil fixé par l'enregistrement — Décidé par Mathias (19/12/2026)
- Dès qu'un appareil a un profil, son type découle de la façon dont ce profil a été obtenu (mesure de
  pièce → enceinte ou autre ; mesure en voiture → voiture ; import de casque → écouteurs ou casque) et
  n'est plus modifiable. Il reste libre tant que l'appareil n'a aucun profil.
- Pour changer le son d'un profil : son « Son visé » (D35).

### D37. V1 mise en attente, V1.1 « Studio » démarrée — Décidé par Mathias (19/12/2026)
- La V1 (1.0.0) reste prête et figée sur la branche `sprint-7/v1` : aucune publication pour l'instant
  (clé de signature, testeurs et publication reportés).
- La V1.1 « Studio » part de la V1 sur la branche `sprint-8/studio` : mesure d'une source externe
  (PC + carte son + enceintes de studio) en stéréo, puis exports pour la production (sprint 9).

### D39. Interrupteur général « Correction automatique » — Décidé par Mathias (19/12/2026)
- Sur l'accueil : active / en pause. En pause : plus de correction ni de notification, et rien ne relance
  le service (ouverture de l'app, réglages d'un appareil, démarrage du téléphone). Aussi depuis la
  notification (« Mettre en pause »). Ajouté à la V1 avant sa publication, puis reporté dans la V1.1.

### D40. Sauvegarde des profils dans l'app — Décidé par Mathias (19/12/2026)
- Réglages → « Exporter mes profils » (fichier texte daté, au format du registre) et « Importer une
  sauvegarde ». L'import fusionne : il ajoute les appareils et profils absents, n'efface et ne remplace rien.
- Raison : la version publiée n'est pas débogable, ses données ne sont pas accessibles par câble ; c'est le
  seul moyen de changer de téléphone ou de passer de la version de développement à la version publiée.
- Une sauvegarde faite par câble (`devices.txt`) s'importe aussi.

### D41. Langues de la V1 : français et anglais, choix dans l'app — Décidé par Mathias (20/12/2026)
- Réglages → Langue : langue du système (défaut), Français, English. Aussi dans Paramètres Android ›
  Langues de l'app (Android 13+).
- Pas d'autre langue avant la publication : une traduction que personne ne peut relire risque des erreurs,
  notamment dans les avertissements de sécurité. Les autres langues viendront de contributeurs ensuite.

### D42. Bande fiable appliquée à la correction dès la V1 — Décidé par Mathias (20/12/2026)
- L'EQ ne corrige que là où tous les points ont un RSB d'au moins 20 dB (intersection des bandes fiables),
  la coupure basse de l'enceinte s'appliquant par-dessus. Avant, la bande fiable n'était que journalisée.
- Raison (Mathias) : « un sacré biais pour une appli qui se dit juste ». Validé sur téléphone avec un bruit
  30–80 Hz : correction 99 Hz–5 kHz au lieu de 50 Hz–5 kHz.
- Même jour : la calibration ne vaut que pour le micro du téléphone (textes UMIK corrigés) ; FAQ dans l'app
  reportée avant la publication ; document technique `docs/methode-de-mesure.md` (anglais après validation).

### D43. F-Droid publie l'APK signée par Mathias (construction reproductible) — Décidé par Mathias (20/12/2026)
- Toutes les APK publiées (testeurs, GitHub, F-Droid) portent la clé de Mathias : une seule identité, mises à
  jour possibles d'une source à l'autre. F-Droid reconstruit l'app, la compare à l'APK de la release GitHub
  (`Binaries`) et publie celle-ci si elles sont identiques à la signature près (`AllowedAPKSigningKeys`).
- La construction reste non signée et reproductible ; la signature se fait à la main avec `apksigner`, mot de
  passe saisi au terminal, jamais écrit dans un fichier (préféré au `keystore.properties`).
- Autre option écartée : laisser F-Droid signer avec sa propre clé (deux identités : impossible de passer de
  l'APK GitHub à celle de F-Droid sans désinstaller).
- Risque : si F-Droid n'obtient pas exactement les mêmes octets (JDK, build-tools…), la version n'est pas
  publiée tant que la différence n'est pas corrigée.

### D44. Anglais comme langue de repli — Décidé par Mathias (20/12/2026)
- L'app suit toujours la langue du téléphone : français sur un téléphone en français, anglais sinon (allemand,
  espagnol, italien… compris). Avant, le français servait de repli. Le choix dans Réglages → Langue est inchangé.
- En pratique : `values/` contient l'anglais, `values-fr/` le français, `unqualifiedResLocale=en`.
- Autre option écartée : l'anglais partout, même sur un téléphone en français.

### D45. Type d'appareil déclaré en Bluetooth ; « mains libres » n'est plus refusé — Décidé par Mathias (20/12/2026)
- Constat (téléphone de test) : l'autoradio MEDIA-NAV se déclare « mains libres », comme beaucoup
  d'autoradios ; la règle de sécurité le prenait pour un casque et aurait refusé la mesure en voiture.
  Les classes lues : WF-1000XM5 casque porté, AfterShokz casque, Bose Solo hi-fi, Bose Micro enceinte.
- **Mains libres** : la mesure est permise avec un avertissement (« souvent un autoradio, parfois un
  casque »). Casque et casque porté restent refusés, comme les types filaires, USB et BLE casque.
- **Type choisi dans l'app** : un appareil réglé comme écouteurs ou casque refuse toute mesure, quelle
  que soit sa déclaration. Le choix ne peut qu'interdire davantage : un appareil qui se déclare casque
  reste refusé même réglé comme enceinte. *(Remplacé par D73.)*
- **Fiche de l'appareil** : pour des écouteurs ou un casque (choisis ou déclarés), le bouton « Nouvelle
  mesure » est remplacé par l'explication, et « Importer un profil » devient le bouton principal.
- **Nouvel appareil** : le type est proposé d'après sa déclaration (enceinte, portable ou hi-fi →
  Enceinte ; autoradio → Voiture ; casque ou casque porté → Casque, le Bluetooth ne distinguant pas
  écouteurs et casque ; mains libres ou autre → rien) ; l'utilisateur le confirme ou en choisit un autre.
- Code : `safety/OutputGuard.kt` (`decide`), `devices/DeviceLogic.kt` (`declaredCategory`),
  `DeviceActivity.kt` ; tests `OutputGuardTest`, `DeclaredCategoryTest`.

### D46. La correction reste à plat hors de la bande fiable — Décidé par Mathias (20/12/2026)
- Constat (chasse aux bugs) : hors de la bande corrigée, le calcul ne visait 0 dB qu'avec un poids de 0,05 ;
  les cloches posées au bord de la bande débordaient là où rien de fiable n'a été mesuré (bande
  99 Hz–5 kHz, grave à −4 dB : +2,8 dB à 80 Hz, −1,5 dB jusqu'à 20 kHz), contre l'esprit de D42. La
  coupure basse était cherchée dès 20 Hz, donc aussi dans le bruit sous la bande.
- **Choix (option 1)** : hors de la bande, 0 dB visé avec un poids plein ; aucune cloche n'y est posée ;
  la coupure basse n'est cherchée qu'à partir du bas de la bande. Un débordement dû à la pente des filtres
  reste (+1,4 dB à 80 Hz dans l'exemple) ; l'écart dans la bande passe de 0,57 à 0,77 dB.
- Options écartées : interdire seulement les renforts hors bande (les coupes débordent encore, le plateau
  aigu aussi) ; strict ±0,5 dB hors bande (le bas de la bande ne serait plus corrigé : moins juste là où
  l'on sait).
- Les profils enregistrés gardent leurs filtres ; seuls les nouveaux calculs et les changements de cible
  suivent la règle. Mesures réelles de la Bose : grave inchangé, aigu au-dessus de 5 kHz sous 0,2 dB.
- Code : `dsp/EqDesigner.kt` (`covered`, `detectLowCutoff`) ; tests `EqDesignerTest` ; méthode §5.3, 5.4, 5.7.

### D47. 3 ou 4 sweeps par point, un sweep perturbé écarté — Décidé par Mathias (20/12/2026)
- Constat : beaucoup de points refusés lors des essais, surtout pour le bruit. Sur les 18 points réels de la
  Bose au niveau actuel (−18 dBFS) : 2 refusés pour un RSB de 20,0 et 19,7 dB (20 exigés), 2 pour un écart
  entre sweeps de 1,9 et 2,2 dB (bruit bref pendant l'un des deux). Beaucoup de points acceptés sont à
  22–25 dB.
- **Choix** : 3 sweeps par point ; 4 quand le point précédent avait un RSB d'un sweep à moins de 3 dB de ce
  qu'exigent 3 sweeps (marge proposée par l'agent) ; retour à 3 dès qu'un point a de la marge, et à chaque
  nouvelle mesure. À partir de 3 sweeps, un seul sweep qui ne concorde pas avec les autres est écarté et le
  point est gardé avec la moyenne des autres ; si aucun retrait d'un seul sweep ne suffit, le point est
  refusé comme avant.
- Le RSB contrôlé tient compte du nombre de sweeps moyennés : RSB d'un sweep + 10·log10(N/2). Le seuil de
  20 dB, posé pour la moyenne de 2 sweeps, garde la même précision (18,2 dB par sweep avec 3, 17,0 dB avec 4).
- Option écartée : monter le niveau du sweep selon le bruit de fond. La marge n'est que de +6 dB (−12 dBFS),
  niveau où la Bose compresse déjà (sprint 1) : un point accepté mais faux, contre la justesse (D30).
- Coût : un point dure 26 s de lecture avec 3 sweeps (18,5 s avant), 33,5 s avec 4.
- Complément (essais du 20/12) : un sweep **illisible** (son arrivé ailleurs que les autres, ici après une
  renégociation de la liaison Bluetooth) compte comme le sweep écarté, au lieu de déclarer tout le point
  « aucun signal ». La position de référence est celle où concordent le plus de sweeps.
- Code : `dsp/PointAnalyzer.kt` (`keptSweeps`, `averagingGainDb`, `PairDeviation`), `dsp/SweepCount.kt`,
  `flow/MeasureSession.kt` (`pointConfig`, `noteResult`) ; tests `SweepRejectionTest`, `SweepsPerPointTest` ;
  méthode §2.1, 3.1, 3.3.

### D48. Aucun effet sur le son d'une sortie sans correction — Décidé par Mathias (21/12/2026)
- Constat (retour de testeurs, deux Google Pixel sous GrapheneOS) : à la connexion d'un casque **jamais
  configuré** dans l'app (des Shokz), le son s'arrêtait puis reprenait, ce qui n'arrivait pas avant
  l'installation. Depuis le sprint 4, tant que l'interrupteur général est actif, l'app garde un
  `DynamicsProcessing` sur la session 0 pour **toutes** les sorties, réglé à plat quand l'appareil n'a pas de
  profil ; à chaque changement de sortie, Android déplace cet effet vers la nouvelle sortie. C'est la seule
  action de l'app à ce moment-là : cause probable, non confirmée faute de Pixel ici.
- Exigence du testeur, reprise par Mathias : quelqu'un qui change de casque sans le configurer dans l'app
  ne doit pas subir ce cas.
- **Choix (option A)** : l'effet n'existe que si la sortie actuelle a une correction à appliquer (ou pour
  l'EQ de test). Vers une sortie sans correction, il est retiré aussitôt ; sur la même sortie (correction
  retirée), après un fondu vers le neutre. En revenant sur une sortie corrigée, il est recréé à plat puis
  amené au réglage par le fondu. Un contournement (mesure, comparaison A/B) garde l'effet à plat sans le
  retirer.
- Coût : le clic que le sprint 4 avait supprimé en gardant l'effet peut revenir, mais seulement entre une
  sortie corrigée et une autre sortie, donc seulement chez qui a configuré un appareil.
- Options écartées : B, garder l'effet permanent mais attendre que la connexion soit stable avant de le
  toucher (Android le déplace quand même : probablement insuffisant) ; C, A plus cette attente (à reprendre
  si des coupures restent sur un appareil corrigé).
- Autre retour du même testeur, sans changement de code : plus de son sur les Shokz même après la
  désinstallation de l'app, réglé en refaisant l'appairage. L'app ne touche à aucun réglage Bluetooth ni
  audio persistant (vérifié dans le code) : cet état était dans la pile Bluetooth du téléphone ou dans le
  casque ; questions posées au testeur.
- À vérifier sur un Pixel par le testeur. Code : `eq/EqEngine.kt` (`GlobalEffectPolicy`, `removeGlobal`) ;
  test `GlobalEffectPolicyTest` ; méthode §6.5.

### D49. Introduction illustrée au premier lancement — Décidé par Mathias (21/12/2026)
- Demande de Mathias : une petite introduction au démarrage qui présente l'app, avec des illustrations pour
  comprendre comment elle marche.
- **Choix de Mathias** : schémas **animés**. Proposés par l'agent et retenus par défaut, faute de réponse,
  à confirmer : 5 pages (l'app ; mesurer ; corriger seulement dans la bande fiable ; un profil par appareil,
  casques par import ; privé et honnête) ; montrée une fois au premier lancement, y compris aux utilisateurs
  qui mettent à jour, avec « Passer », et revisible dans Réglages (« Revoir l'introduction »).
- Illustrations dessinées en code (aucune image, aucune bibliothèque), aux couleurs du thème clair ou sombre
  (D31). Les courbes sont illustratives, pas une mesure ; la page « Corriger » montre quand même la règle
  réelle (D42, D46) : la courbe n'est aplatie que dans la bande fiable. Les animations s'arrêtent (image fixe)
  quand « Supprimer les animations » est activé dans le système.
- Options écartées : 3 pages ou une seule ; schémas fixes ; intro réservée aux nouveaux utilisateurs.
- Code : `GuideActivity.kt` (guide `APP`), `ui/GuideIllustrationView.kt`, `ui/GuideMotion.kt` ; test `GuideMotionTest`
  (noms d'origine `Intro…`, renommés par D50).

### D50. Une page animée par écran de l'accueil et par étape de la mesure — Décidé par Mathias (21/12/2026)
- Demande de Mathias : signaler clairement que « Importer un profil » sert aux casques et écouteurs ; une
  page animée comme l'intro au premier passage dans chaque écran de l'accueil ; une page didactique pour
  chaque étape de la mesure (téléphone posé, micro vers le plafond…).
- **Choix de Mathias** :
  - mesure : 3 étapes (placement, contrôle du niveau, points), en version pièce et voiture pour le
    placement et les points ; chaque page est montrée la première fois, puis revisible par un bouton
    « Revoir l'explication » sur l'écran ;
  - import : tout à la fois. Le bouton de l'accueil devient « Importer un profil (casque, écouteurs) », un
    encadré « 🎧 Pour vos écouteurs et casques » est placé en tête de l'écran, et une page animée s'ouvre au
    premier passage.
- **Complément du 22/12/2026 (demande de Mathias)** : la page « Mes appareils » ne s'affiche plus toute seule, elle répète
  la page 3 de l'introduction ; elle reste accessible par le « ? ».
- **Complément du 22/12/2026 (demande de Mathias)** : toutes les animations passent au style des points de mesure (traits
  lumineux aux couleurs du vu-mètre, enceinte du logo) ; les pages des points reprennent `RoomScene` et `CarScene`, avec les
  emplacements réels de `MeasurePlan`. Les courbes gardent les couleurs de leur légende.
- Pages au premier passage : Mes appareils (jusqu'au 22/12/2026), Importer, Réglages (la sauvegarde des profils y est mise en
  avant, car une désinstallation les efface : `allowBackup=false`). « Nouvelle mesure » ouvre la page de
  placement. Le choix « Voiture » ouvre, la première fois, la page de placement en voiture.
- Les textes reprennent les consignes déjà données par l'app (`setup_placement`, `pos_driver_center_hint`,
  compte à rebours `MeasurePlan.COUNTDOWN_S` = 10 s, ordre des points voiture de `MeasurePlan`).
- **Confirmé par Mathias (21/12/2026)** : le dessin montre le téléphone tête en bas, le micro (bord bas) en haut,
  pour suivre « le micro vers le plafond » ; c'est ainsi qu'il le pose lui-même.
- Code : `GuideActivity.kt` (énumération `Guide`, `showOnce`, `reviewButton`), `ui/GuideIllustrationView.kt`,
  `ui/GuideMotion.kt` (`segment`, `tour`) ; écrans `MeasureSetupActivity`, `LevelCheckActivity`,
  `PointsActivity`, `DevicesActivity`, `ImportActivity`, `SettingsActivity` ; test `GuideMotionTest`.

### D51. Expliquer l'écran Appareil, le profil et la bande corrigée — Décidé par Mathias (21/12/2026)
- Demande de Mathias : expliquer la page d'un appareil (notamment « Ouvrir ») et la page du profil avec ses
  courbes, son choix du son visé (pièce, plate, voiture), « Éditer les filtres », la mesure de vérification et
  l'export ; et un graphique qui fasse comprendre, avec le bruit de fond enregistré, pourquoi la correction
  commence à 99 Hz (ou ailleurs).
- Guides (mécanisme de D50) : `DEVICE` (1 page) et `PROFILE` (7 pages : courbes, intensité et écoute avant/après,
  son visé, bande corrigée, filtres, vérification, export), au premier passage puis par « Revoir l'explication ».
- **Choix de Mathias** pour le graphique : les deux formes. Sur l'écran, le son mesuré et le bruit de fond placé
  sous lui, l'écart coloré (vert s'il atteint 20 dB, orange sinon), la zone non corrigée grisée, les deux limites
  écrites et leur cause en clair ; un bouton « Détails : marge sur le bruit » ouvre une fenêtre avec la courbe
  de marge et le seuil de 20 dB. Affiché sur l'écran Résultat **et** sur l'écran Profil (option recommandée).
- Ce qui est montré est la règle même du calcul : le minimum, sur les points utilisés, du RSB par fréquence
  (1/6 d'octave) ; la bande fiable est la bande continue autour de 1 kHz où il atteint 20 dB (méthode §3.2).
  Causes possibles d'une limite : coupure de l'enceinte, bruit, micro (bande de base sans calibration, ou plage
  du fichier de calibration).
- Données : champ facultatif `noiseMargin` dans le profil (`Correction.marginDb`), arrondi vers le bas à 0,1 dB.
  Un profil plus ancien se relit sans lui : la carte n'affiche que les causes, avec une invitation à refaire une
  mesure pour voir le graphique. Rien pour un profil importé (aucune mesure).
- Le mode démo (version de développement) reçoit une marge fictive et une bande 99 Hz–5 kHz pour montrer la carte.
- Code : `correction/BandExplanation.kt`, `ui/BandChartView.kt` (`BandChartView`, `BandCard`), `PointResult.snrByFreqDb`,
  `RoomResult.marginDb`, `CorrectionCodec` ; scènes `PROFILES`, `CURVES`, `TUNE`, `TARGET`, `BAND`, `FILTERS`,
  `VERIFY`, `EXPORT` de `ui/GuideIllustrationView.kt` ; test `BandExplanationTest`.

### D52. Poids des points fixes, avec une option experte — Décidé par Mathias (21/12/2026)
- Question de Mathias : laisser libre le poids de chaque point nuit-il à la répétabilité et à la fiabilité de la
  méthode ?
- Constat : le poids (0,5, 1 ou 2) entrait dans la moyenne, donc dans l'EQ, sans être enregistré dans le
  profil ; et la mesure de vérification repartait des poids par défaut, si bien qu'« avant » et « après »
  pouvaient être moyennés différemment.
- Options : poids fixes ; libre mais enregistré ; **fixes avec option experte**.
- **Choix de Mathias** : poids fixes par défaut (2 pour la place principale, 1 pour les autres), choix de poids
  seulement si l'option experte « Modifier le poids des points » est activée dans les Réglages. Remplace le
  point 5 de US-05 de la spécification (« l'utilisateur peut donner un poids à chaque point »).
- Dans tous les cas, les poids utilisés sont enregistrés dans le profil (champ facultatif `pointWeights`) et la
  vérification les reprend ; un profil plus ancien se relit sans eux (poids par défaut). L'écran Profil signale
  des poids modifiés.
- Code : `flow/PointWeights.kt`, `ExpertSettings.kt`, `MeasureSession.restoreWeights`, `PointsActivity`,
  `SettingsActivity`, `CorrectionCodec` ; test `PointWeightsTest`.

### D53. Nommer le point qui limite la bande — Décidé par Mathias (21/12/2026)
- Question de Mathias : la courbe de bruit est-elle une moyenne du bruit ou celle des points retenus, et
  quelle méthode est la meilleure ?
- Réponse : c'est, à chaque fréquence, la marge la plus faible des points retenus (valides, poids > 0), la règle
  même de la bande fiable (intersection des bandes des points). Une marge de la moyenne serait un peu plus large
  mais moins sûre : le bruit ajoute de l'énergie à chaque point (biais que la moyenne ne retire pas), gonfle
  l'écart-type entre points (règle des 6 dB) et un bruit passager peut ne toucher qu'un point. **On garde la
  marge la plus faible** (D30, D42).
- **Ajout accepté par Mathias** : la marge de chaque point est enregistrée (champ facultatif `pointMargin`, une
  ligne par point, arrondie vers le bas à 0,1 dB) ; « Détails » la trace en traits fins ; la carte nomme le point
  qui fixe la limite par son bruit et dit où le bruit des autres points la mettrait sans lui, ou qu'il ne la
  limiterait plus, ou que plusieurs points sont aussi bruités. La règle de calcul ne change pas.
- Code : `BandExplanation.lowLimiter`, `highLimiter`, `pointMargins` ; `RoomResult.pointMarginsDb`,
  `Correction.pointMarginsDb`, `CorrectionCodec`, `BandCard` ; `ui/PositionLabels.kt` ; test `BandExplanationTest`.

### D54. Enjamber les creux étroits du son, sans les corriger — Décidé par Mathias (21/12/2026)
- Question de Mathias : quelle méthode rendrait les enregistrements plus fiables, pour le son comme pour le bruit ?
- Prototype (`MethodPrototypeTest`, test seul), sur 22 enregistrements réels des 18–19/12 rejoués avec le code
  actuel, puis sur une séance faite exprès le 21/12 avec 3–4 sweeps par point :
  - sweep adapté au bruit (Müller et Massarani) : +2 à +6 dB vers 100 Hz pour −2,5 dB ailleurs ; la bande ne
    bouge que de quelques Hz, sauf un cas. Laissé de côté ;
  - moyenne cohérente des sweeps : écartée. La lecture Bluetooth décale les sweeps d'un même point jusqu'à 6 ms
    entre le grave et 8 kHz ; la moyenner en phase fausserait la courbe. La moyenne en énergie reste la bonne ;
  - bruit tiré de l'écart entre sweeps : mesure surtout ce décalage ; l'estimation par les silences est
    confirmée là où le bruit domine.
- Constat : la bande s'arrêtait vers 100 Hz dans 3 séances sur 5, non à cause du bruit mais d'un **creux du son**
  (annulation de la pièce vers 90 Hz, −15 à −25 dB sur 1/4 d'octave) à une seule place, alors que les points
  étaient fiables de 45 à 80 Hz. Le 21/12, ce creux a fait refuser 3 fois le point Derrière et 2 fois le point
  Bas pour « bruit trop fort », en vain.
- **Choix de Mathias** :
  1. la bande d'un point enjambe un creux d'au plus 1/3 d'octave où le bruit (lissé au 1/3 d'octave) ne monte
     pas de plus de 3 dB, au plus deux de chaque côté de 1 kHz ; le creux n'est **jamais corrigé** (EQ tenu à
     plat, exclu des écarts avant/après et de la vérification) ;
  2. le contrôle « bruit trop fort » (`LOW_SNR`) ne compte plus ces creux ; l'écran du point signale un
     « creux de la pièce » au lieu de faire refaire le point.
- Effet : séance du 21/12, bande 101 Hz → 49 Hz (coupure de l'enceinte à 50 Hz) ; aucune séance ne perd de
  bande. Les creux sont enregistrés dans le profil (champs facultatifs `gap`, `pointGap`) ; un ancien profil se
  relit sans eux.
- Code : `dsp/ReliableBand.kt` (`pointBand`, `intersect`, `apply`), `PointAnalyzer` (`reliableGapsHz`, `LOW_SNR`),
  `EqDesignConfig.excludedHz`, `DefaultRoomAnalyzer`, `CorrectionCodec`, `CorrectionRetarget`,
  `DefaultVerificationAnalyzer.rmsToTarget`, `BandCard`, `PointsActivity` ; tests `SoundDipTest`,
  `SweepRejectionTest` (scénario adapté), `BandExplanationTest` ; méthode §3.2 et §5.3.
- Annexe : la version de développement s'installe à côté de la version publiée (`.debug`, « Juste son (dev) »)
  pour les mesures qui gardent le son brut.

### D55. Modes Normal et Expert — Décidé par Mathias (21/12/2026)
- Constat de Mathias : l'app se complexifie et porte beaucoup de texte. Il demande deux modes, au choix depuis
  l'accueil : un mode Normal qui va à l'essentiel, avec moins de texte, et un mode Expert qui garde toutes les
  fonctions et le maximum d'explications techniques.
- **Choix** : sélecteur Normal | Expert en haut de l'accueil, **Normal par défaut** (testeurs actuels compris),
  gardé d'une ouverture à l'autre (`AppMode`). Le mode ne change que l'affichage : mesure, calcul et profils sont
  identiques.
- **Accueil, organisé par appareil** (choix de Mathias parmi trois propositions) : « Corriger un appareil »
  (*Enceinte, chaîne ou voiture* : mesure au micro ; *Casque ou écouteurs* : import de la mesure du modèle),
  « Mes appareils », puis Réglages. L'interrupteur « Correction automatique » reste dans les deux modes ; en Normal,
  sa phrase d'aide n'apparaît que quand la correction est en pause.
- **Normal** : Réglages réduits à la langue, la sauvegarde et « À propos » ; Mes appareils sans texte
  d'introduction ; profil avec intensité, écoute avant/après, son visé sans description ni chiffres, courbes,
  éditer les filtres, vérification, supprimer ; « Où trouver la mesure de mon casque ? » en version courte ;
  écran Résultat avec une seule ligne « Correction de … à … » ; consignes de mesure et guides animés en une ou
  deux phrases (mêmes animations).
- **Expert** : tout ce qui existait, textes complets, plus :
  - une section **Outils** de l'accueil : calibration du micro, méthode de mesure, test du micro, test EQ global.
    Remplace D32 : ces tests deviennent accessibles dans la version publiée, en mode Expert ;
  - la **calibration du micro** à un seul endroit, son écran dans les Outils (`MicCalibrationActivity`) ; elle
    quitte les Réglages, et l'écran d'import, s'il reconnaît un fichier de calibration, renvoie vers les Outils ;
  - l'écran **Méthode de mesure** (`MethodActivity`) : résumé technique lisible sans Internet, chiffres repris de
    docs/methode-de-mesure.md ;
  - sur l'écran d'un point, le **graphique de sa marge au-dessus du bruit**, fréquence par fréquence, avec la bande
    fiable et les creux enjambés (D54).
- Passent en Expert : carte « Pourquoi corriger de … à … ? » (D51), liste des filtres, écarts RMS, export et copie
  Equalizer APO, chiffres d'un point (RSB, latence), option des poids (D52, active seulement en mode Expert, placée sur l'écran de préparation de la mesure à côté du nombre de points),
  copie des infos de signalement, pages « Pourquoi la correction s'arrête » et « Exporter » du guide du profil.
- Code : `AppMode`, `expertOnly()`, `GuidePage.short`/`expertOnly`, `MainActivity`, `SettingsActivity`,
  `MicCalibrationActivity`, `MethodActivity`, `PointsActivity.showMargin`, `BandCard` ; textes `*_short` et `method_*`
  (anglais et français).
- **Compléments du 21/12/2026 (choix de Mathias)** :
  - l'option des poids des points est sur l'écran de préparation de la mesure, sous le nombre de points (Expert) ;
  - les **guides animés sont les mêmes dans les deux modes**, avec les textes courts : les textes longs ne
    contenaient presque rien qu'on ne trouve ailleurs en Expert. Les quatre informations qui n'étaient nulle part
    ailleurs sont reprises : « un appareil non configuré n'est jamais modifié » et « Renommer et Supprimer ne
    touchent que ce profil » dans les textes des guides ; « la correction est à peu près l'inverse de la mesure »
    dans la note sous les courbes et « rien n'est envoyé » sous le bouton d'export (Expert). Les pages « Pourquoi
    la correction s'arrête » et « Exporter » du guide du profil sont retirées (la carte de bande et la note
    d'export les remplacent en Expert) ;
  - moins de texte : icône « ? » à droite du titre au lieu du bouton « Revoir l'explication », légende des
    courbes sur deux colonnes, sous-titre de l'accueil retiré, en-tête du profil sur une ligne, « Pour : appareil »
    au-dessus du bouton Appliquer, identifiant technique d'un appareil en Expert seulement ;
  - accueil : l'interrupteur et la sortie actuelle dans une seule carte (« Sortie : appareil · profil »), sans texte
    sous l'interrupteur en Expert, une courte note en Normal seulement quand la correction est en pause ;
  - **petites icônes** devant les boutons principaux (enceinte, casque, liste, réglages, outils, micro, écoute,
    filtres, vérification, export, suppression, actualisation), tirées de **Material Symbols** (Google, licence
    Apache 2.0, compatible GPL v3) : simples fichiers de dessin copiés dans l'app, sans bibliothèque. Mention et
    texte de la licence dans « À propos » (`res/raw/apache_license.txt`). Code : `withIcon()` (`ui/Ui.kt`),
    `GuideActivity.withHelp`.

## D56 — Pas de mesure au micro sur le haut-parleur du téléphone (21/12/2026)

- **Constat** (test de Mathias) : la Bose s'était déconnectée, le point central est parti sur le haut-parleur du
  téléphone sans que rien ne le signale, et a échoué faute de grave (marge de 1 à 2 dB sous 107 Hz, limiteur
  détecté au contrôle de niveau).
- **Choix de Mathias** : refuser la mesure, comme pour les casques. Le micro, dans le même boîtier à quelques
  centimètres, n'entend pas ce qui arrive à l'oreille ; déplacer le téléphone déplace les deux, la moyenne
  spatiale ne sert plus ; la réponse mesurée mêle haut-parleur et micro non calibré (principe de fidélité, D30).
- **Effet** : aucun son de test (contrôle du micro, contrôle de niveau, point de mesure) sur le haut-parleur ou
  l'écouteur du téléphone ; message « connectez l'enceinte à corriger ». Sur l'écran de l'appareil « Haut-parleur
  du téléphone », le bouton de mesure laisse place à une note et l'import devient le bouton principal. Les profils
  déjà enregistrés pour le haut-parleur restent utilisables.
- **Code** : `OutputGuard.Decision.BLOCKED_PHONE_SPEAKER`, `OutputInfo.blocked`, `UiMessages.outputBlocked` ;
  test `OutputGuardTest` (attente du cas « haut-parleur autorisé » changée, raison en commentaire).

## D57 — Couleurs des modes : un afficheur de niveau (21/12/2026)

- **Idée de Mathias** : représenter le passage de Normal à Expert comme un niveau de volume qui monte.
- **Choix** (maquette B validée, puis couleurs fluo demandées par Mathias) :
  - une **barre de niveau** de 12 segments sous le choix du mode, en dégradé menthe → vert fluo → bleu électrique →
    violet ; Normal l'allume à moitié, Expert entièrement. Au changement de mode, la barre glisse sur l'écran affiché,
    puis l'écran est reconstruit (sinon la reconstruction coupe l'animation) ; chaque segment se remplit en continu ;
  - **toute l'app prend la couleur du mode** : en Expert, boutons, interrupteurs, cases, curseurs, liens et
    dialogues passent au violet (#A100E0 clair, #A855F7 sombre) ; en Normal, aplats vert menthe fluo (#00DDB4 clair,
    texte foncé dessus) ;
  - **lisibilité d'abord** : en thème clair, les textes, liens, contours et commandes du mode Normal gardent la
    sarcelle foncée (#00736A), un vert fluo sur blanc n'atteignant pas le contraste minimal du texte (4,5:1) ;
  - **les couleurs de données ne changent jamais avec le mode** : courbes, avertissements, erreurs. La courbe
    « Correction (EQ) » passe du violet au **rose framboise** (#C2187A clair, #F48FC4 sombre) pour ne pas se confondre
    avec le violet de l'Expert.
- **Code** : `ui/LevelMeterView.kt` ; `Context.col` (`ui/Ui.kt`) remplace la famille d'accent en Expert ;
  `ThemeOverlay.Justeson.Expert` appliqué par `LocalizedActivity` ; couleurs `js_accent_fill*`, `js_*_expert`,
  `js_meter_*` (`values`, `values-night`).
- **Complément du 21/12/2026 (choix de Mathias)** : en thème sombre, **fond noir pur** (#000000, cartes #121416 pour
  qu'elles restent visibles) au lieu du gris foncé : les couleurs fluo ressortent, et un écran OLED consomme moins ;
  violet de l'Expert plus bleuté (#A855F7 au lieu du magenta #E040FB, qui tirait vers le rose de la courbe de
  correction), texte foncé dessus.
- **Complément du 21/12/2026 (demande de Mathias)** : au changement de mode, **les couleurs de l'accueil glissent avec
  l'afficheur** : le bouton du mode choisi se remplit tout de suite ; le bouton principal, les boutons à contour (texte
  et icône) et l'interrupteur passent de la menthe au violet (ou l'inverse) au même rythme que les segments, puis
  l'écran est reconstruit dans le nouveau mode (`MainActivity.glide`, `mixColor` dans `ui/Ui.kt`).

## D58 — Standards actuels : tuile, raccourcis, retour prédictif, « Annuler », vibrations (21/12/2026)

- **Demande de Mathias** : rendre l'app plus proche des applications actuelles ; retenus parmi les propositions :
  1 à 5 (les transitions entre écrans, le widget et la barre de navigation basse ne sont pas faits).
- **Tuile de réglages rapides** « Juste son » : même interrupteur que l'accueil (pause / reprise, rien ne redémarre
  en pause), sous-titre = profil de la sortie actuelle. `eq/CorrectionTileService.kt` ; vérifiée sur émulateur
  (le service de correction redémarre bien depuis la tuile).
- **Raccourcis de l'icône** « Nouvelle mesure » et « Mes appareils » : raccourcis dynamiques (ils suivent le paquet
  de la version de développement et la langue), ouverts au-dessus de l'accueil. `MainActivity.publishShortcuts`.
- **Retour prédictif** (Android 13+) activé dans le manifeste ; le guide gardait déjà son propre retour page à page.
- **« Annuler » au lieu de confirmer** : supprimer un profil ou oublier un appareil se fait tout de suite, un
  bandeau propose « Annuler » quelques secondes (plus longtemps si des services d'accessibilité le demandent).
  La suppression est écrite immédiatement (rien ne se perd si l'app s'arrête) ; « Annuler » remet ce qui a été
  supprimé sans défaire ce qui a été fait depuis, et rend ses réglages à un appareil oublié que l'app aurait déjà
  recréé vierge (cas trouvé sur émulateur). `devices/UndoDelete.kt` (testé), `ui/UndoBar.kt`.
- **Vibrations légères** du système (aucune permission, coupées si la personne les a désactivées) : un cran par
  segment du niveau au changement de mode, interrupteur de l'accueil, appui et relâchement de « Maintenir pour
  écouter », point accepté ou refusé (après l'enregistrement, jamais pendant). `ui/Ui.kt` (`haptic`).

## D59 — Logo dans la nouvelle charte, sur l'accueil (21/12/2026)

- **Choix de Mathias** : piste B parmi trois (afficheur de niveau ; enceinte actuelle modernisée ; courbe qui
  s'aplatit sur un afficheur) : l'enceinte de face et sa courbe qui s'aplatit sont gardées, pour que l'app reste
  reconnaissable ; **fond noir** (comme le thème sombre) et **courbe en dégradé** menthe → bleu → violet (l'afficheur
  de niveau des modes, D57). La version monochrome (icônes à thème, Android 13+) garde la même géométrie.
- Le logo est aussi **sur l'accueil**, à gauche du nom de l'app : c'est l'icône adaptative elle-même, dessinée dans
  la forme d'icône du téléphone ; décorative pour les lecteurs d'écran (le nom est lu à côté).
- Fichiers : `res/drawable/ic_launcher_background.xml`, `ic_launcher_foreground.xml` ; icône F-Droid 512 px
  (`fastlane/metadata/android/*/images/icon.png`), rendue depuis le même dessin.

## D60 — Pré-versions avant la 1.0.0 (21/12/2026)

- **Besoin de Mathias** : que les testeurs mettent l'app à jour avec Obtainium (depuis les releases GitHub),
  sans rien publier sur F-Droid, et garder **1.0.0** pour la version finale.
- **Choix** : des **pré-versions** `1.0.0-rc1`, `1.0.0-rc2`… (release candidate), publiées sur GitHub comme
  « Pre-release », étiquettes `v1.0.0-rc1`… Le *versionCode* (compteur caché qu'Android exige croissant) suit :
  101, 102… ; les testeurs ont déjà une APK `1.0.0` en 100. La **1.0.0 finale** prendra le versionCode **110**,
  plus grand que toutes les pré-versions : elle s'installe par-dessus.
- **À la version finale** : renommer `fastlane/metadata/android/*/changelogs/100.txt` en `110.txt` et passer
  `docs/fdroid/io.github.mpastilles.justeson.yml` à `versionCode: 110`.
- Signature inchangée (D34, docs/signature.md) : toutes les pré-versions sont signées par Mathias avec la clé de
  la version publiée.

## D61 — Une page animée propre au casque, avant d'enregistrer (22/12/2026)

- **Demande de Mathias** : après « Enregistrer le profil », un profil de casque ouvrait les pages de la pièce (cibles
  Pièce, Voiture, Plate). Il faut une animation propre au casque, juste après le choix du fichier.
- **Proposé par l'agent, à valider par Mathias** ; montré la première fois, puis par le « ? » de l'écran Importer :
  - **mesure** de casque (3 pages) : la courbe du casque ; le son visé, Harman avec ou sans renfort de grave ;
    écouter, puis enregistrer ;
  - **profil tout fait** (2 pages) : un profil déjà calculé, dont le son visé ne se change pas ; écouter, puis enregistrer.
- Après l'enregistrement, plus aucune page ne s'ouvre toute seule. Le « ? » du profil importé montre des pages sans
  pièce, ni voiture, ni mesure de vérification. Celles de la pièce s'ouvrent toujours au premier profil **mesuré**.
- Les cibles dessinées sont les vraies cibles Harman intra 2019 de l'app ; la mesure du casque est illustrative.
- Code : `GuideActivity.kt` (`HEADPHONES`, `HEADPHONES_READY`, `HEADPHONE_PROFILE…`, `Guide.forProfile`),
  `ImportActivity.resultGuide`, `ui/GuideIllustrationView.kt` (`HP_…`), `ui/GuideMotion.kt`.

## D62 — Historique des connexions dans les infos de signalement (22/12/2026)

- **Besoin** : double son de connexion des WF-1000XM5 de Mathias sur un Pixel sous GrapheneOS, téléphone qui ne sera pas
  relié au PC. Cause non établie ; il faut l'ordre exact des événements.
- **Choix** : « Copier les infos pour un signalement » (Expert) ajoute les 200 derniers événements : liaison radio, liaison
  musique, sortie affichée, effet audio créé ou retiré, notification « Nouvel appareil ». Heure de chaque événement, mais
  **ni nom ni adresse** (appareils numérotés BT1, BT2…). Gardé **en mémoire seulement**, perdu quand l'app s'arrête ;
  rien n'est envoyé. Rien n'est noté pendant la pause de la correction (le service est arrêté).
- Code : `eq/ConnectionLog.kt` (testé), `eq/ConnectionJournal.kt`, `ReportInfo.kt`.

## D63 — Fondu et curseur allégés : moins d'envois à l'effet audio (22/12/2026)

- **Besoin** : relevé du 22/12 sur l'Armor X31 Pro (Bose, 64 bandes). Un fondu prévu en 200 ms durait 454 à 712 ms
  (8 paliers de 132 envois au serveur audio, soit 1 056) ; un cran du curseur d'intensité prenait 103 ms (médiane de 140,
  maximum 150). Tout se passe sur le fil principal, donc l'écran est bloqué pendant ce temps.
- **Choix** (accord de Mathias) : 1) un palier par demi-bloc de FFT, soit 3 au lieu de 8, car l'effet ne prend pas les
  nouveaux gains plus souvent ; la durée du demi-bloc est déduite de la fréquence du mélangeur ; 2) n'envoyer que les
  bandes dont le gain change, et le gain d'entrée seulement s'il change.
- **Tout est renvoyé** quand le contenu réel de l'effet n'est pas certain : coupures des bandes différentes, effet conservé
  pendant un changement de sortie, contrôle de l'effet repris à une autre application.
- **Vérifié sur l'Armor** (22/12, connexion de la Bose, correction installée à chaque fois) : fondu de 235 à 371 ms sur
  6 connexions (médiane 279), contre 519 à 670 ms sur 4 connexions avant (médiane 562). Écoute de Mathias : rien à signaler.
  Réappliquer un réglage inchangé n'envoie plus rien (environ 1 ms d'écriture au lieu de 707).
- **Curseur** : pas de gain attribuable à ce changement, car un cran modifie presque toutes les bandes (environ 130 envois,
  comme avant). Écrire hors du fil principal n'est pas retenu : plus risqué, et Mathias ne sent aucune gêne.
- Code : `eq/EqEngine.kt` (`writeInPlace`, `CrossfadePlan`), `eq/FadeTimer.kt` (durées dans le journal).

## D64 — Des courbes calculées avec toute l'information de la mesure (22/12/2026)

- **Besoin** : la réponse ne gardait qu'une valeur par point de la grille (1/48 d'octave). À 5 kHz, le lissage au tiers
  d'octave moyennait 16 valeurs alors que la mesure en contient environ 580 indépendantes. La tolérance entre sweeps
  supposait pourtant qu'elles étaient toutes moyennées (méthode de mesure, 3.3).
- **Étude** sur 41 enregistrements réels (`SmoothingStudyTest`), écart à la moyenne de toutes les raies, 300 Hz–5 kHz :
  0,59 dB rms par point sur la courbe de correction et 0,86 sur la courbe affichée (6,4 au pire) ; après la moyenne d'une
  séance, 0,30 et 0,40. Sous 300 Hz, l'étude ne permet pas de conclure.
- **Options** : 1) ne rien changer ; 2) moyenner toute la case de chaque point de la grille ; 3) lisser directement sur la
  FFT, ce qui changerait le format des courbes enregistrées.
- **Choix** (Mathias) : option 2, avant la 1.0.0 (l'agent conseillait de le faire après). Grille et format inchangés : les
  profils enregistrés se relisent.
- **Effets** : l'écart par point passe à 0,22 dB rms (correction) et 0,35 (affichage) ; par séance, 0,15 et 0,21. L'égaliseur
  change de 0,08 à 0,23 dB rms selon la séance, pas plus que ce que son calcul varie déjà pour des courbes déplacées de
  0,001 dB : aucun gain de son n'est affirmé.
- **Points acceptés** : aucun seuil n'a changé, mais 3 des 41 enregistrements refusés pour un écart entre sweeps (192130,
  195437, 195520) sont désormais acceptés. Leur écart venait surtout du petit nombre de valeurs moyennées : leurs sweeps
  diffèrent de 0,1 à 0,3 dB rms et restent dans la tolérance, de justesse pour 195520 (0,01 dB). 135012 reste refusé.
- **Reste connu** : la fenêtre de `Smoothing` compte ou non ses deux points extrêmes selon l'arrondi (largeur variable
  d'une case ou deux). Non corrigé ici.
- Code : `FrequencyResponse.fromImpulse` ; tests : `DenseSmoothingTest`.

## D65 — Enjamber un creux du son jusqu'à 5/12 d'octave (22/12/2026)

- **Besoin** : le 21 et le 22/12, le même creux de la pièce (vers 90–110 Hz, 6 à 12 dB sous ses bords) faisait refuser des
  points pour « bruit trop fort » parce qu'il dépassait de peu la limite d'1/3 d'octave de D54. Sa largeur mesurée varie
  de 0,29 à 0,40 octave d'un enregistrement à l'autre : le 22/12, 195514 a été refusé et 195620, au même endroit et de
  même courbe (0,1 dB rms), accepté à 20,16 dB.
- **Choix** (Mathias) : limite portée à 5/12 d'octave. Les autres conditions de D54 ne changent pas : le bruit ne monte
  pas de plus de 3 dB, deux creux au plus de chaque côté de 1 kHz, creux jamais corrigé.
- **Effet** sur 52 enregistrements réels : les 5 points refusés seulement pour ce creux sont acceptés (194947 et 195043
  le 21/12 ; 192321, 192425 et 195514 le 22/12), aucun autre verdict ne change ; 184028, trop faible, reste refusé.
- **Limite** : ces enregistrements viennent de très peu de lieux et d'enceintes. À surveiller avec les testeurs.
- Code : `ReliableBand.MAX_GAP_OCTAVES` ; tests : `SoundDipTest`.

## D66 — Voir la coupure de l'enceinte juste sous la bande (22/12/2026)

- **Besoin** : deux mesures de la Bose le même soir, presque identiques (0,5 dB d'écart de 50 à 70 Hz), ont donné des
  égaliseurs différents de 3,4 dB vers 60 Hz. La coupure (−10 dB) n'était cherchée qu'à partir du bas de la bande (D46) :
  à −9,3 dB au lieu de −10,1 dB à 50 Hz, elle n'était plus vue, alors que l'enceinte est à −30 dB à 40 Hz. Le renfort
  permis passait alors d'un coup de presque rien à +6 dB.
- **Choix** (Mathias : « quelque chose d'adapté ») : si le bas de la bande est encore au-dessus du seuil, chercher la
  coupure jusqu'à une octave plus bas, si la courbe reste sous le seuil sur une demi-octave. Plus bas qu'une octave, elle
  ne change plus le renfort permis dans la bande.
- **D46 reste vraie** : la correction est à plat hors de la bande ; du bruit sous la bande n'invente pas de coupure, car il ne
  fait que remonter la courbe.
- **Effet** sur 7 séances réelles rejouées avec 9 positions du bas de la bande (45 à 62 Hz) : le gain à 60 Hz allait de
  −0,3 à +4,8 dB selon la position ; il reste entre −0,3 et −0,1 dB. Parmi les réglages tels que calculés par l'app, seul
  celui de 20 h 38 change.
- **Contrepartie** : moins de grave profond que l'ancien calcul dans ces cas-là. C'est voulu : l'enceinte n'y descend pas.
- Les profils enregistrés gardent leurs filtres. Code : `EqDesigner.cutoffBelow` ; tests : `EqDesignerTest`.

## D67 — Vérifier l'empreinte des outils de construction (22/12/2026)

- **Besoin** : Gradle était vérifié par empreinte, mais pas les greffons (AGP, Kotlin, JUnit) ni les actions GitHub, désignées par une
  étiquette que leur auteur peut déplacer. Un outil modifié aurait pu entrer dans la construction sans être vu.
- **Choix** (Mathias) : liste d'empreintes SHA-256 (`gradle/verification-metadata.xml`) et actions désignées par leur commit.
- **Contrôles** : l'APK release non signée est identique avant et après (`b240a632…167455`), avec le JDK 25 comme avec un JDK 17 et
  des téléchargements neufs ; une empreinte fausse arrête la construction. `aapt2` pour Linux et macOS ajouté à la main, conforme
  aux empreintes publiées par Google.
- **Contrepartie** : la liste est à compléter à chaque changement de version d'un outil ([outils-de-construction.md](outils-de-construction.md)).
- **F-Droid** : recette inchangée ; la vérification s'applique aussi à sa construction. Non essayé : la CI et F-Droid, sous Linux.
- Option écartée : vérifier aussi les signatures PGP, plus lourd à entretenir (clés à suivre une par une).

## D68 — Revenir directement à l'accueil en fin de mesure (22/12/2026)

- **Besoin** (Mathias) : après une mesure, il fallait jusqu'à quatre « Retour » (profil, résultat, points, préparation) pour revenir à l'accueil.
- **Choix** : une icône « maison » à côté du titre et un bouton « Retour à l'accueil » en bas des écrans Résultat, Profil et Vérification.
  Le geste ou le bouton « Retour » du téléphone ne change pas.
- Sur le résultat, si rien n'a été enregistré, l'app demande confirmation : les points mesurés ne sont gardés qu'en mémoire.
- Sur le profil, pendant l'essai d'un autre son visé, l'app demande d'abord de choisir (enregistrer ou annuler), comme pour les autres boutons.
- Corrigé en même temps : « Retour au profil », après une vérification, ramenait à l'écran des points.
- Code : `ui/HomeButton.kt`, `MeasureSession.saved` ; écrans `ResultActivity`, `CorrectionActivity`, `VerificationActivity`.

## D69 — Notification « Nouvel appareil » sans son (22/12/2026)

- **Constat** : premier journal D62 d'un Pixel 8 Pro (1.0.0-rc2) : la notification « Nouvel appareil » part 42 ms après
  l'arrivée de l'appareil Bluetooth. Son bruit peut donc s'ajouter au son de connexion des écouteurs.
- **Choix** (accord de Mathias) : la notification s'affiche toujours, sans son (canal en importance basse). Sur une app déjà
  installée, Android applique ce changement sauf si l'utilisateur a modifié lui-même les réglages de cette notification.
- **Limite** : elle n'est envoyée qu'à la première connexion d'un appareil. Un double son à chaque connexion a une autre
  cause, encore à chercher (essais avec et sans profil).
- Code : `EqService.ensureChannels`.

## D70 — Autorisations demandées plus tôt (22/12/2026)

- **Besoin** (Mathias) : l'autorisation Bluetooth n'était demandée que dans « Mes appareils », à l'import et dans le test du
  micro. On pouvait mesurer sans la voir, alors qu'elle sert à reconnaître les appareils et à charger le bon profil.
- **Bluetooth** : demandée une fois sur l'accueil, avec son explication, au retour de l'introduction (ou au premier passage
  après la mise à jour). Tant qu'elle manque, un rappel avec le bouton « Autoriser » reste sur l'accueil. Après deux refus,
  Android ne pose plus la question : ce bouton ouvre alors la page de l'app dans les réglages du téléphone.
- **Notifications** : demandées après l'enregistrement d'un profil, mesuré **ou importé** (avant : mesuré seulement), une fois
  la page d'aide du profil fermée.
- Code : `ui/PermissionPrompts.kt` (testé), `MainActivity`, `CorrectionActivity`.

## D71 — Historique des connexions sans les relectures inutiles (23/12/2026)

- **Constat** : dans un journal D62 du Pixel 8 Pro (1.0.0-rc2), environ 80 des 200 lignes étaient des « refresh » qui ne
  changeaient rien. Elles chassaient les événements de connexion plus anciens, les seuls utiles.
- **Choix** (accord de Mathias) : une relecture n'est notée que si l'appareil, le profil ou l'intensité a changé. Le son n'est
  pas concerné : le profil enregistré est toujours réappliqué.
- **Double son de connexion** (D62, D69) : cause toujours pas établie. Le 23/12, 5 connexions de suite sans double son, app
  active sur le Pixel et arrêtée sur l'Ulefone : l'app seule ne le provoque pas à chaque connexion.
- Code : `EqService.applySelection`.

## D73 — Type d'un nouvel appareil confirmé sur l'accueil ; le choix de l'utilisateur l'emporte (25/12/2026)

(D72 est réservé aux langues, sur la branche `i18n/rc3-languages`, en pause.)

- **Constat** (Mathias) : un lecteur Bluetooth relié à une enceinte se déclare « casque ». Le régler comme enceinte dans sa
  fiche ne servait à rien : la mesure restait refusée (règle D45, la déclaration l'emportait).
- **Choix** (demande de Mathias) : le type choisi l'emporte sur la déclaration Bluetooth. Un appareil déclaré casque et réglé
  comme **enceinte** ou **voiture** peut être mesuré. « Autre » ou aucun choix : toujours refusé.
- **Sécurité** : ce choix demande une confirmation (sons forts, dangereux dans les oreilles), et un avertissement reste affiché
  avant la mesure. Les sorties qu'Android lui-même donne comme casque (filaire, USB, BLE, prothèse auditive) restent refusées.
- **Accueil** : à la connexion d'un appareil au type inconnu, une carte propose de confirmer le type déclaré ou d'en choisir un
  autre. Elle remplace le rappel et le bouton « Confirmer » de la fiche de l'appareil, où la liste des types reste pour corriger
  un choix. La notification « Nouvel appareil » ouvre maintenant l'accueil.
- Code : `safety/OutputGuard.kt` (`overridesHeadsetClass`, testé), `ui/DeviceTypePrompts.kt`, `MainActivity.showNewDevice`,
  `DeviceActivity`, `EqService`.

## D74 — Le service s'arrête quand il n'y a rien à corriger (25/12/2026)

- **Demande** (Mathias) : l'app reste en arrière-plan en permanence ; elle ne devrait y rester que si c'est nécessaire.
- **Contrainte** : l'effet audio disparaît dès que le processus de l'app s'arrête. Le service doit donc tourner tant qu'une
  correction s'applique.
- **Mesure** (Armor, 16 h sur batterie, estimation d'Android) : environ 0,007 mAh de calcul pour le service, sur 353 mAh pour le
  téléphone. Le calcul de l'effet pendant la musique est compté ailleurs (système audio). Gain attendu faible : le but est
  surtout de ne pas rester actif, ni garder une notification, sans raison.
- **Choix** (accord de Mathias) : 20 s après le dernier événement, le service s'arrête si aucun écran de l'app n'est
  affiché, si aucune mesure n'est en cours et si aucun appareil connecté n'a de correction active. L'interrupteur général n'est
  pas modifié. Une connexion Bluetooth le relance : appareil corrigé, ou appareil sonore inconnu (pour le signaler).
- **Il reste actif** si l'autorisation Bluetooth manque, ou si une correction est active sur le haut-parleur, le filaire ou l'USB :
  Android ne réveille pas l'app dans ces cas.
- **Limites** : l'historique des connexions (D62), gardé en mémoire seulement, peut être perdu entre deux connexions. Certains
  téléphones peuvent bloquer ce réveil. Un appareil Bluetooth LE Audio inconnu peut n'être signalé qu'à l'ouverture de l'app.
- **Essai** (Armor, écouteurs WF-1000XM5, 25/12) : arrêt 20 s après la déconnexion ; au retour des écouteurs, service relancé 0,1 s
  après le lien radio, profil appliqué en 1,9 s, 20 s avant la musique. Pas de clic entendu, correction maintenue (Mathias).
  Pas encore essayé sur le Pixel, ni après plusieurs heures d'arrêt.
- Code : `devices/SleepPolicy.kt` (testé), `devices/BluetoothWakeReceiver.kt`, `EqService.sleepIfIdle`, `JusteSonApp`.

## D75 — Journal de mesure à enregistrer (25/12/2026)

- **Constat** (Mathias, Pixel) : une vérification montre une correction appliquée en partie seulement (rien vers 84 Hz pour −11 dB
  demandés). Le même lecteur et la même enceinte sont corrigés avec l'Armor. Cause encore inconnue.
- **Demande** (Mathias) : lire le journal d'une mesure ou d'une vérification sans activer le débogage USB.
- **Choix** : un bouton « Enregistrer le journal de mesure », sur l'écran des points, le résultat et la vérification, dans les deux
  modes. L'utilisateur choisit où va le fichier ; rien n'est envoyé.
- **Contenu** : infos de signalement et connexions (D62), volume, fréquence du mélangeur, audio spatial, analyse et courbe de chaque
  point, filtres, courbes de la vérification. Avant et après chaque point, l'app **relit l'égaliseur** et le compare à ce qu'elle a
  écrit. Cette relecture dit ce que l'effet a enregistré, pas ce qu'il fait au son : seule la mesure le montre.
- **Vie privée** : ni son (D29), ni nom d'appareil, ni adresse. Le journal reste en mémoire et se perd à l'arrêt de l'app.
- Code : `measure/MeasureJournal.kt`, `eq/EffectReadback.kt` (testé), `EqEngine.diagnostics`, `ui/JournalButton.kt`.

## D76 — Accueil guidé : l'appareil connecté et son étape suivante (25/12/2026)

- **Demande** (Mathias) : organiser les fonctions selon un processus logique (connexion, type d'appareil, mesure…).
- **Constat** : l'accueil de D55 demandait quoi corriger alors que l'appareil connecté est souvent déjà connu. Une voiture mesurée
  depuis l'accueil partait en mode Pièce, et un casque n'était refusé qu'à la fin de la préparation.
- **Choix** (accord de Mathias) : une carte montre l'appareil connecté, son état et un bouton principal, l'étape suivante :
  connecter, choisir le type, mesurer ou importer, puis écouter et régler. Elle remplace la section « Corriger un appareil »
  (D55), la ligne « Sortie » et la carte du nouvel appareil (D73).
- **Règles** : la mesure n'est proposée que si les sons de test sont permis sur la sortie (D45, D56, D73). Le type « autre » et une
  sortie non identifiée laissent les deux choix. Sans autorisation Bluetooth, le rappel de D70 reste et rien n'est bloqué.
- **Inchangé** : la mesure, le calcul et les profils enregistrés.
- **Suite prévue** : préparation et import qui reprennent l'appareil et son type sans les redemander, puis rangement du profil, de
  « Mes appareils » et des outils.
- Code : `devices/HomeStep.kt` (testé), `MainActivity.showDevice`.

## D77 — La préparation et l'import reprennent l'appareil déjà connu (25/12/2026)

- **Besoin** : deuxième étape du parcours guidé (D76). L'app redemandait le lieu de mesure et l'appareil, déjà connus.
- **Mesure** : la préparation nomme l'appareil connecté. Une enceinte se mesure en Pièce, une voiture en Voiture ; la question ne
  reste que pour le type « autre » ou inconnu. La courbe cible, choisie d'avance selon le lieu, reste modifiable. Une sortie non
  mesurable (casque, haut-parleur du téléphone) est annoncée dès l'ouverture et « Continuer » est désactivé ; l'écran suit un
  changement de sortie. Le contrôle d'avant le son de test est conservé.
- **Import** : ouvert pour un appareil, l'écran n'affiche que lui ; « Changer d'appareil » rouvre la liste.
- **Vérification** : garde toujours le lieu, la cible et le nombre de points d'origine.
- Code : `DeviceLogic.measureMode` (testé), `MeasureSetupActivity.refreshOutput`, `ImportActivity.showDeviceChoice`.

## D78 — Rangement du profil, de la fiche d'appareil et des outils (25/12/2026)

- **Besoin** : troisième étape du parcours guidé (D76).
- **Fiche d'appareil** : le type vient en premier, car il décide entre mesurer et importer. Il tient sur une ligne avec « Changer le
  type », qui ouvre la même liste que l'accueil (D73). Dès qu'il est fixé par une mesure, le bouton disparaît.
- **Profil** : la mesure de vérification passe avant les filtres et l'export. L'écoute et l'intensité restent en haut, supprimer en bas.
- **Outils** (mode Expert) : dans les Réglages, plus sur l'accueil (remplace ce point de D55). Annulé par D80.
- Code : `DeviceActivity`, `CorrectionActivity`, `SettingsActivity`.
## D79 — 32 bandes au lieu de 64, et relecture de l'égaliseur (26/12/2026)

- **Constat** (journaux D75, même lecteur et même enceinte) : le Pixel 8 Pro (Android 17) garde un bloc de 10 ms au lieu de
  153,6 et 32 bandes sur 64, sans signaler d'erreur. Vérification : 3,6 dB d'écart avant, 1,15 attendu, 2,7 mesuré. L'Armor
  (Android 14) garde tout : 5,9 dB avant, 2,6 attendu, 2,6 mesuré.
- **Contrôle** : le modèle de l'app avec 512 points de FFT et ces 32 bandes retrouve la courbe mesurée sur le Pixel à 0,58 dB
  rms (40 Hz–5 kHz), contre 2,84 dB avec les réglages demandés.
- **Supposition, à vérifier sur le Pixel** : 64 bandes dépassent une limite de 32 et font refuser toute la configuration, durée
  de bloc comprise.
- **Émulateur Android 17** (audio AOSP) : 64 et 32 bandes y sont gardées telles quelles, bloc de 153,6 ms compris. La limite ne
  vient donc pas d'Android 17 en général, plutôt de l'égaliseur propre au Pixel.
- **Essai de la rc5 sur le Pixel : supposition fausse.** Les 32 bandes sont gardées, mais le bloc reste à 10 ms : 3,6 dB d'écart
  avant, 1,2 attendu, 2,9 mesuré. Ce sont deux limites séparées. Celle des 32 bandes est connue de Google (issuetracker 404174132).
- **Faux sons** : Mathias entend d'autres fréquences au début des sweeps, seulement avec la correction. En simulation, un bloc de
  10 ms avec des gains différents dans le grave en crée (−32 dB au pire sur ce profil, entre 25 et 300 Hz) ; sans filtre sous
  400 Hz, ils passent sous −60 dB.
- **Choix** (accord de Mathias) : 32 bandes sur tous les téléphones. Erreur de conversion sur ces deux pièces : 0,31 dB au lieu
  de 0,16–0,17 (40 Hz–5 kHz).
- **Relecture** : après la création de l'effet, l'app compare ce qu'il a gardé à ce qu'elle a demandé. En cas d'écart, un
  avertissement s'affiche sur l'accueil, le profil et la vérification ; la correction partielle reste active. Le résultat est
  noté dans l'historique des connexions (D62). Si la relecture échoue, l'app n'affiche rien.
- **Tests** : le seuil de deux tests de conversion entre 300 Hz et 5 kHz passe de 0,1 à 0,2 dB (0,17 et 0,12 dB avec 32 bandes).
- Code : `DynamicsProcessingMapper.DEFAULT_BAND_COUNT`, `EffectReadback.problem` (testé), `EqEngine.checkApplied`.

## D80 — Outils du mode Expert de retour sur l'accueil (26/12/2026)

- **Demande** (Mathias) : depuis D78, passer en mode Expert ne changeait presque rien sur l'accueil.
- **Choix** : la section Outils revient sur l'accueil, comme dans D55, et quitte les Réglages (remplace ce point de D78).
- Code : `MainActivity`, `SettingsActivity`.

## D81 — Test silencieux de l'égaliseur du téléphone (26/12/2026)

- **Besoin** (Mathias) : corriger aussi les téléphones comme le Pixel 8 Pro, au lieu de les écarter. Il faut d'abord savoir ce que
  leurs effets audio acceptent, car ils ne signalent pas ce qu'ils refusent (D79).
- **Choix** (accord de Mathias) : une rc6 de diagnostic. En mode Expert, un bouton des Réglages essaie, sans aucun son, plusieurs
  durées de bloc, nombres de bandes et modes de `DynamicsProcessing`, sur tout le téléphone puis sur une session de lecteur, ainsi
  que l'égaliseur classique d'Android. Il note ce que chaque effet garde, avec la liste des effets du téléphone.
- **Pendant le test**, la correction est retirée, car Android partage un même effet sur la session 0 ; elle est ensuite remise.
- **Limite** : la relecture dit ce que l'effet garde, pas ce qu'il fait au son. Une solution retenue devra être mesurée.
- **Suite, selon le résultat** : un bloc plus long s'il est accepté ; sinon l'égaliseur classique pour le grave et
  `DynamicsProcessing` au-dessus de 400 Hz.
- Code : `eq/EffectProbe.kt` (liste et texte testés), `EqEngine.suspendForProbe`, `SettingsActivity`.

## D82 — Correction partagée entre deux égaliseurs sur les téléphones limités (26/12/2026)

- **Résultat du test D81 sur le Pixel 8 Pro** : toute durée de bloc de 11 à 500 ms est ramenée à 10 ms, quels que soient le nombre de
  bandes, l'étage, le mode ou la session. L'égaliseur classique est disponible sur la session 0 et garde ses niveaux.
- **Choix** (accord de Mathias) : ne pas exclure ces téléphones. L'égaliseur classique baisse le grave (60 et 230 Hz) ;
  `DynamicsProcessing` applique un seul gain sous 400 Hz, puis la correction fine après une octave de transition.
- **Choix automatique** : l'app demande un bloc long à un effet jamais allumé, sur sa propre session, à chaque démarrage. Si le
  téléphone le garde, rien ne change. Aucune liste de modèles.
- **Simulation** (pièces du Pixel et de l'Armor, 41 Hz–5 kHz) : 3,45 → 2,1 dB et 6,0 → 4,1 dB. Avec le bloc de 10 ms seul : 2,6 et
  4,7 dB, avec des fréquences parasites jusqu'à −32 dB ; elles passent sous −50 dB.
- **Réglages écartés** : bande de 910 Hz (0,1 dB de mieux dans le grave pour environ 10 dB de volume perdu) ; coupure nette à 400 Hz
  (parasites à −37 dB). Le compromis retenu coûte environ 2 dB de volume.
- **Limite** : le bloc court seul peut être plus proche de la cible quand les creux demandés sont larges ; il reste écarté pour ses
  fréquences parasites.
- **Vérification au micro sur le Pixel** (rc7, 26/12/2026) : 3,6 dB d'écart avant, 2,4 attendu, 2,75 mesuré (2,9 avec la rc5). Seulement
  3 emplacements valides, contre 5 pour la rc5 ; sur les 3 communs, 2,9 → 2,6 dB. À gauche et à droite, le changement suit le
  modèle à environ 1 dB près dans le grave ; au centre, non (près de 3 dB), sans doute à cause du placement du téléphone.
  L'égaliseur classique agit donc bien. Restent deux bosses, vers 85 et 285 Hz.
- **Écoute** (Mathias) : les fréquences parasites entendues avec la rc5 ont disparu.
- **Cause** : sur le Pixel, `DynamicsProcessing` est une façade (`EffectProxy`) qui réunit la version logicielle d'Android (1 à 1000 ms,
  128 bandes) et une version pour la puce audio. Android 17 n'autorise que la plage commune aux deux et y ramène les réglages
  sans erreur (code lu : `EffectProxy.cpp`, `EffectsFactoryHalAidl.cpp`, `aidl_effects_utils.h`). Un rapport de bug du Pixel
  (extrait relu) donne une plage de 1 à 10 ms et 32 bandes par étage, avec la version logicielle active et celle de la puce
  inactive. Que la limite vienne de la version puce est déduit : sa propre plage n'a pas été relevée.
- **Contournements écartés** : demander directement la version logicielle (Android ne la propose pas aux applications) ; cumuler les
  étages (même FFT) ; root.
- **Capture du son écartée** (Mathias) : elle ne marcherait pas avec Spotify ni SoundCloud.
- **Fréquence de bande** : le Pixel n'accepte pas plus de 24 000 Hz. À 88,2 kHz et plus, les dernières bandes montent plus haut et y
  sont ramenées ; la relecture (D79) ne compte plus cet écart, inaudible, comme une erreur. Déduit du code, pas observé.
- **Signalé à Google** par Mathias (26/12/2026), en commentaire du bug
  [404174132](https://issuetracker.google.com/issues/404174132) : cause probable et corrections proposées.
- **Retenu** (Mathias) : la rc7 pour les téléphones limités. Si Google lève la limite, l'app reprend seule la correction complète,
  puisqu'elle teste le téléphone à chaque démarrage.
- Code : `dsp/SplitEqMapper.kt`, `eq/EffectLimits.kt`, `EqEngine` (`createClassic`, `writeClassic`), `EffectReadback.classicProblem`.
