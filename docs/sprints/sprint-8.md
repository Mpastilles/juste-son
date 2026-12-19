# Sprint 8 · V1.1 « Studio » : mesure d’une source externe et stéréo

**Statut : lancé par Mathias le 19/12/2026 (« on la fork pour démarrer la V1.1 »), D37.**

## Principe
- Le téléphone devient un instrument de mesure pour une source externe (PC + carte son + HS7).
- La V1 n'est pas modifiée : ce travail commence une fois la V1 publiée (ou mise de côté, prête).
- À décider par Mathias : contenu retenu, ordre, et si la V1 attend ou non.

## Sprint 8 · Mesure d'une source externe et stéréo
- Export depuis l'app du fichier de balayage (WAV) : gauche, silence, droite, avec repères de synchronisation.
- Lecture du WAV sur le PC (logiciel de production ou lecteur) ; le téléphone sur support enregistre.
- Détection automatique du début de chaque balayage dans l'enregistrement, sans liaison avec le PC.
- Une correction par enceinte, plus l'écart de niveau et de délai gauche/droite (image centrée).
- Mesure en plusieurs points autour de la tête, comme aujourd'hui.
- Cibles studio : plate, légère pente, peu de renfort de grave ; option « ne corriger que le grave » (< 300 Hz).
- Conseils pour les réglages arrière des HS7 (ROOM CONTROL, HIGH TRIM) avant toute égalisation.
- Validation : mesure des HS7 de Mathias, correction appliquée sur le PC, mesure de vérification.

## Sprint 9 · Exports pour la production
- Equalizer APO (existe déjà) : étendu à la stéréo (canaux gauche et droit, délai, niveau).
- Réponse impulsionnelle WAV par canal, pour un plugin de convolution sur la sortie d'écoute.
- Liste de filtres paramétriques en texte, pour l'égaliseur ou le mixeur de la carte son.
- Aide dans l'app : ASIO contourne Equalizer APO ; correction jamais gravée dans les mixages (bus d'écoute).
- Validation : import des exports dans le logiciel de production de Mathias et écoute.

## Ensuite (à décider plus tard)
- Micro de mesure USB (type UMIK) branché au téléphone, avec sa calibration : 20 Hz–20 kHz.
- Plugin pour logiciel de production lisant le profil : projet à part, autre langage, beaucoup plus lourd.

## Questions pour Mathias
- Quel logiciel de production et quelle carte son (pilote ASIO ou non) ?
- Faut-il terminer et publier la V1 avant de commencer, ou la garder prête et enchaîner ?
- Les conseils HS7 restent-ils génériques (sans nommer de marque dans l'app publiée) ?

## En pause (19/12/2026, demande de Mathias)
Le sous-agent a été arrêté en cours de route pour donner la priorité à la V1. Travail partiel enregistré
tel quel (non compilé, non relu) dans un commit « EN COURS » : moteur studio côté `dsp/`
(fichier de balayage, analyse G/D, conseils de réglage, simulateur de tests) et premières retouches des
contrats `app/`. À la reprise : relire ce commit, compiler, puis relancer le sprint 8 à partir de là.
