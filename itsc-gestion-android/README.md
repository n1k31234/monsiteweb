# ITSC Gestion – application Android

Client Android du logiciel ITSC Gestion : il affiche **la même interface que le logiciel serveur**
(mêmes écrans, mêmes couleurs, même langue), adaptée au téléphone.

## Utilisation
1. **Premier lancement** : saisir l'adresse IP (ou le nom) du PC serveur et le port (8450 par défaut).
   L'application teste la connexion (« ITSC Gestion version x.y.z trouvé ») puis ouvre la page de connexion.
2. **Lancements suivants** : on arrive directement sur la page de connexion (identifiant + mot de passe).
3. **Changer de serveur** : sur la page de connexion, touche *Retour* → « Changer de serveur ».
   (Aussi proposé si le serveur est injoignable.)

Le téléphone doit pouvoir joindre le serveur (même Wi-Fi que le PC, ou accès distant configuré).
Le pare-feu du PC serveur doit autoriser le port choisi.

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
