# Risques

Probabilité et impact : faible, moyen, fort. Les risques forts sont traités tôt, par un essai
technique (« spike ») sur un vrai téléphone.

| # | Risque | Prob. | Impact | Traitement |
| --- | --- | --- | --- | --- |
| R1 | **(Levé au sprint 1 sur le téléphone de Mathias : session 0 entendue.)** **Appliquer l'EQ à tout le son du téléphone.** Android n'offre pas d'API officielle et stable pour un EQ global sans root. La méthode courante (effet `DynamicsProcessing` sur la session audio 0) est dépréciée et ne marche pas sur tous les modèles. | Forte | Fort | Spike au sprint 1 sur le téléphone de Mathias. Repli : sessions audio annoncées par les lecteurs (`ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION`), qui ne couvre que les applis qui les annoncent. |
| R2 | **(Levé au sprint 1 : micro linéaire de −15 à −48 dBFS ; mesure pas trop loin.)** **Limiteur ou contrôle de gain du micro impossible à couper** sur certains téléphones, ce qui fausse la mesure. | Moyenne | Fort | Test de linéarité dès le sprint 1. Si échec : mesure à volume modéré avec avertissement, ou micro USB. |
| R3 | **Micro interne non plat** au-dessus de 5 kHz sans calibration. | Forte | Moyen | Correction limitée à 40 Hz–5 kHz sans calibration (déjà dans le cœur DSP). Base de calibrations par modèle plus tard. |
| R4 | **Latence Bluetooth variable et dérive d'horloge** entre le téléphone et l'enceinte. | Moyenne | Moyen | La déconvolution supporte déjà une latence inconnue. La dérive sera mesurée au sprint 2 ; correction si elle dépasse quelques dixièmes de dB dans l'aigu. |
| R5 | **Traitements de l'enceinte** (sprint 1 : la Bose Solo compresse de 0,6 dB à −12 dBFS) (loudness, compression, DSP « bass boost ») qui changent la réponse selon le volume. | Moyenne | Moyen | Avertissement à l'utilisateur ; mesure au volume d'écoute habituel. |
| R6 | **Identification des appareils Bluetooth** : permission `BLUETOOTH_CONNECT` (Android 12+), adresse parfois masquée. | Moyenne | Moyen | Spike au sprint de bascule automatique ; repli sur nom + type si l'adresse manque. |
| R7 | **Bascule automatique en arrière-plan** limitée par les économies de batterie d'Android. | Moyenne | Moyen | Service au premier plan si nécessaire, testé sur plusieurs marques. |
| R8 | **Licence des données AutoEq** non précisée. | Forte | Faible | Pas d'embarquement sans autorisation ; import de fichier par l'utilisateur. |
| R9 | **Diversité des téléphones Android.** | Forte | Moyen | Essais sur le téléphone de Mathias à chaque sprint, puis appel à testeurs avant la V1. |
| R10 | **Bruit de la mesure** (voisins, animaux). | Faible | Faible | Écran d'avertissement de la spec, bouton Arrêt. |
