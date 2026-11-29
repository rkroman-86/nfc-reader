# QR Cards — plug-your-home

Carte de visite numérique : chaque "carte" prend un lien, récupère son **image
d'aperçu Open Graph** (celle qui s'affiche en partageant le lien sur WhatsApp),
affiche un **QR code** par-dessus et l'**URL complète**. Le client **scanne le QR**
ou **approche son téléphone (NFC)** → le site s'ouvre.

## Fonctionnement
- Plusieurs cartes, on balaie de l'une à l'autre (pager).
- Image d'aperçu téléchargée une fois puis mise en cache (marche hors-ligne ensuite).
- Repli propre si le lien n'a pas d'image (dégradé + URL + QR).
- Le NFC émet l'URL de la **carte affichée** via émulation **NFC Forum Type 4 (NDEF URI)**.

## NFC
- AID standard NDEF : `D2760000850101` (le téléphone se présente comme un tag NDEF).
- Côté émetteur : Android. Côté lecteur : Android (ouvre le navigateur) ou iPhone récent
  (bannière → Safari). Le NFC du lecteur doit être activé.
- `requireDeviceUnlock=false` : partage possible écran allumé, même verrouillé.

## Build
Android Studio → Open → ce dossier → Run sur un téléphone avec NFC.
Package `com.plugyourhome.qrcards` · minSdk 26 · targetSdk 35.

## Limites v1
- Tous les liens n'ont pas d'image d'aperçu (certains exigent connexion/JS).
- iPhone ne peut pas être l'émetteur (restriction Apple) ; il peut être le lecteur.
