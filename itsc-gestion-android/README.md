# ITSC Gestion – application Android

Client Android du logiciel ITSC Gestion : il affiche **la même interface que le logiciel serveur**
(mêmes écrans, mêmes couleurs, même langue), adaptée au téléphone.

## Utilisation
**Premier lancement** : un seul écran de réglages, avec deux parties (au moins une des deux) :
- **Au magasin (réseau local)** : adresse IP (ou nom) du PC serveur + port (8450 par défaut).
- **À distance (hors du réseau local)** : adresse du relais + lien d'appairage du DG
  (Administration › Accès distant › « QR code pour le téléphone du DG »). Le lien peut être collé,
  ou le QR code scanné avec le bouton « Scanner le QR code d'appairage » (l'adresse du relais est alors remplie toute seule).

Chaque partie est testée avant l'enregistrement.

**Ensuite, tout est automatique** : à chaque ouverture, l'application cherche d'abord le serveur du magasin ;
s'il répond (téléphone sur le Wi-Fi du magasin) elle ouvre le logiciel **en local** ; sinon elle ouvre l'**accès distant**
(application du DG via le relais). Si le serveur local disparaît en cours d'utilisation, elle bascule sur l'accès distant.
Une petite bulle indique le mode (« Réseau local » / « Accès à distance »). Identifiant et mot de passe : ceux du logiciel.

**Modifier les réglages** : touche *Retour* sur la page de connexion → « Modifier les réglages du serveur ».

## Ce qui est géré
- Mise en page adaptative du logiciel ; langue et devise choisies dans Paramètres.
- Téléversement de fichiers/photos, caméra (scan de codes QR / codes-barres).
- PDF et fichiers générés : ouverts avec l'application du téléphone ; bouton de partage → feuille de partage Android (WhatsApp…).
- Liens WhatsApp / e-mail / téléphone : ouverts dans l'application correspondante.

## Obtenir l'APK
L'APK est compilé par GitHub Actions (aucun outil à installer) :
onglet **Actions** → « APK Android ITSC Gestion » → *Run workflow* (ou à chaque modification du dossier),
puis récupérer `ITSC-Gestion.apk` dans **Releases** (ou dans les *Artifacts* du run).

## Compiler soi-même
Android Studio : ouvrir le dossier `itsc-gestion-android`, puis *Build › Build APK*.
En ligne de commande : `gradle assembleRelease` (JDK 17, SDK Android 34).

## Signature
`app/itsc.keystore` signe l'APK : une nouvelle version s'installe par-dessus l'ancienne sans désinstaller.
Si ce dépôt est public, remplacez-le par votre propre clé et mettez ses mots de passe dans les *Secrets* GitHub.
