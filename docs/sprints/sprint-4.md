# Sprint 4 · Profils par appareil Bluetooth

**Statut : terminé, validé par Mathias le 19/12/2026.**

## Objectif
Chaque appareil a son profil, chargé tout seul.

## Stories
- **US-12 · Un profil par appareil** : appareil identifié par son adresse (jamais le nom seul) ;
  catégories Enceinte, Voiture, Écouteurs, Casque, Autre ; plusieurs profils par appareil
  (« Salon », « Chambre »), un actif ; haut-parleur interne et filaire ont leur entrée, désactivée
  par défaut. La correction unique du sprint 3 est migrée vers l'appareil mesuré.
- **US-13 · Bascule automatique** : profil chargé en moins de 2 s après la connexion, app fermée ;
  fondu d'environ 200 ms ; appareil inconnu → aucune correction et notification « Nouvel
  appareil » ; notification permanente avec le profil actif (désactiver, changer de profil) ;
  relance après redémarrage du téléphone ; correction retraduite à la fréquence de la nouvelle
  sortie.

## Organisation
- Contrat : `app/.../devices/DeviceContract.kt`.
- Moteur (sous-agent Opus) : sélection du profil, détection de la sortie et de sa fréquence,
  fondu, robustesse de l'effet session 0 aux changements de sortie, relance au démarrage.
- Interface (sous-agent Sonnet) : registre des appareils, migration, écrans Appareils et profils,
  notifications, enregistrement d'une mesure sur l'appareil mesuré.

## Validation
En passant de l'enceinte aux écouteurs, le bon profil se charge en moins de 2 secondes, app fermée.
Autres essais : téléphone redémarré, mode économie de batterie.

## Essais sur le téléphone (19/12/2026)
- Bose Solo ↔ Sony WF-1000XM5 : appareils reconnus par adresse, notification « Nouvel appareil »,
  écouteurs sans correction, profil de la Bose rétabli ; bascule en 0,25 à 0,34 s après l'événement.
- Correction du sprint 3 rattachée automatiquement à la Bose (« Profil 1 »).
- Clic sur le haut-parleur du téléphone au branchement / débranchement d'un appareil Bluetooth :
  absent app arrêtée. Après suppression de toute recréation de l'effet et anti-rebond de 600 ms,
  il reste : Android déplace lui-même l'effet session 0 (≈ 186 ms de son en réserve) vers le
  haut-parleur pendant le passage éclair. **Défaut connu, accepté par Mathias**, à revoir plus tard
  (couper l'effet au début de la déconnexion, ou réduire la réserve).
- Téléphone redémarré : correction relancée sans ouvrir l'app (BootReceiver, service au premier plan
  autorisé en arrière-plan) ; notification « Correction : Bose Solo system · Profil 1 ».
- Mode économie de batterie : bascule et retour du profil sur la Bose comme prévu (Mathias).

## Revue (19/12/2026)

### Livré
- Registre des appareils (adresse, jamais le nom seul), catégories, plusieurs profils par appareil,
  haut-parleur interne et filaire désactivés par défaut ; migration de la correction du sprint 3.
- Service permanent de bascule : détection de la sortie musique, fréquence du mélangeur, sélection
  du profil, fondu de 200 ms, anti-rebond de 600 ms sur le passage par le haut-parleur, effet
  session 0 conservé (Android le déplace avec la musique), relance au démarrage.
- Notifications : profil actif (désactiver, changer de profil), nouvel appareil.
- Écrans « Mes appareils » et appareil (catégorie, profils, activation, nouvelle mesure).
- Traduction DynamicsProcessing juste à 44,1 / 48 / 88,2 / 96 kHz (FFT 16384 au-delà de 48 kHz).
- 137 tests verts (74 `dsp`, 63 `app`). APK release ≈ 318 Ko, sans permission Internet.

### Validation
Bose Solo ↔ Sony WF-1000XM5, app fermée : bon profil en 0,25 à 0,34 s (critère < 2 s).

### Défaut connu
Clic sur le haut-parleur du téléphone au branchement / débranchement Bluetooth (voir plus haut).

### Points ouverts
- Le tampon de journaux du téléphone (256 Ko) s'est vidé après le redémarrage : les temps de bascule
  en économie de batterie n'ont pas pu être lus, seul le comportement a été constaté.
- Les écouteurs n'ont pas encore de profil : import de mesures au sprint 5.
