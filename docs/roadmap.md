# Roadmap jusqu'à la V1

Un sprint est un lot de travail validé par Mathias au début (plan) et à la fin (livrable). Les
sprints sont dimensionnés par le contenu, pas par une durée fixe. Les risques les plus forts
([risques.md](risques.md)) sont traités le plus tôt possible.

| Sprint | Objectif | Livrable à valider | Stories | Statut |
| --- | --- | --- | --- | --- |
| 0 | Moteur de calcul testé | Module `dsp` + CI verte | US-01, US-07 (moteur) | Livré |
| 1 | Lever les deux risques majeurs sur ton téléphone | APK de test : EQ global audible + test du micro | US-02, US-03, spike US-08 | Livré |
| 2 | Mesurer une enceinte de bout en bout | APK : mesure multipoints, courbe, EQ calculé | US-04, US-05, US-06, US-07 (écran) | Livré |
| 3 | Appliquer et régler la correction | APK : correction appliquée, intensité, avant/après, vérification, export | US-08, US-09, US-10, US-11 | Livré |
| 4 | Profils par appareil | APK : bascule automatique selon l'appareil Bluetooth | US-12, US-13 | Livré |
| 5 | Écouteurs et casques | APK : import de mesures et de profils | US-14, US-15, US-16 | Livré |
| 6 | Charte graphique | voir [sprint-6](sprints/sprint-6.md) | — | Livré |
| 7 | V1 publiable | Version signée, testée, prête pour F-Droid ; pré-versions de test 1.0.0-rc (D60) | US-18 | En cours |

Après la V1 : calibration par modèle de téléphone (US-17), base de profils intégrée si la licence
AutoEq le permet, éventuellement iOS en mode limité.
