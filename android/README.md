# 7-Zip pour Android

Application Android (téléphone) pour [7-Zip](https://github.com/ip7z/7zip), en Material 3.
Comme la version Mac, elle embarque le moteur officiel `7zz` d'Igor Pavlov, compilé depuis les sources.

- Ouvrir et extraire : 7z, zip, rar (RAR4 et RAR5, y compris en plusieurs parties), tar, gz, bz2, xz, zst, iso, cab, dmg…
- Créer des archives 7z, zip ou tar : niveau de compression, mot de passe AES-256, chiffrement des noms (7z), fractionnement
- Parcourir une archive, chercher, trier, ouvrir un fichier dans l'app adaptée, partager, tester, supprimer des éléments
- Explorateur de fichiers intégré, « Ouvrir avec » et « Partager » depuis les autres apps
- 15 langues, qui suivent celle du téléphone (modifiable dans Réglages)

Configuration requise : Android 8 ou plus récent, processeur ARM 64 ou 32 bits (ou x86_64).

## Installation

1. Télécharger `7-Zip-x.y.z-android.apk` depuis les [Releases](../../releases) (tag `android-v…`).
2. L'ouvrir sur le téléphone et autoriser l'installation depuis cette source quand Android le demande.
3. Au premier lancement, autoriser l'accès à tous les fichiers (nécessaire pour les archives en plusieurs parties
   et pour extraire à côté de l'archive). Sans cette autorisation, l'app ouvre quand même les archives choisies
   avec le sélecteur Android.

L'empreinte SHA-256 de l'APK est publiée dans la release.

## Sécurité

- Aucune permission réseau : l'app ne peut rien envoyer sur Internet. Seule permission demandée : l'accès aux fichiers.
- Le moteur 7-Zip refuse les chemins qui sortent du dossier de destination (`../`, chemins absolus) et ignore les
  liens symboliques dangereux ; un fichier ouvert depuis une archive n'est montré que s'il est bien dans le dossier privé.
- Le mot de passe est transmis à 7zz par l'entrée standard, jamais en argument de ligne de commande.
- Les fichiers ouverts ou partagés depuis une archive sont extraits dans un dossier privé de l'app,
  effacé à la fermeture de l'archive et au démarrage.
- Un APK contenu dans une archive n'est jamais installé sans un avertissement, puis la confirmation d'Android.
- Les liens `file://` envoyés par d'autres apps ne sont acceptés que vers le stockage partagé, jamais vers les données privées
  d'une app ; les fichiers ne sont exposés aux autres apps que pour l'ouverture ou le partage demandés.
- Compilation : sources 7-Zip épinglées par commit, actions GitHub épinglées par SHA, wrapper Gradle vérifié auprès de gradle.org,
  droits d'écriture limités au job de publication, empreinte SHA-256 de l'APK et du certificat de signature publiées.

## Compiler

Le workflow `.github/workflows/android.yml` fait tout :

1. compile `7zz` avec le NDK pour arm64-v8a, armeabi-v7a et x86_64 (copié en `lib7zz.so` dans `app/src/main/jniLibs`) ;
2. compile et signe l'APK avec Gradle ;
3. installe l'APK dans un émulateur Android 14, teste 45 archives RAR de référence et un aller-retour 7z chiffré, prend des captures d'écran.

En local (SDK Android et NDK installés) :

```sh
git clone --depth 1 --branch 26.06 https://github.com/ip7z/7zip upstream
cd upstream/CPP/7zip/Bundles/Alone2
TC=$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin   # darwin-x86_64 sur Mac
make -f ../../cmpl_clang_arm64.mak O=b/a64 LIB2=-ldl CFLAGS_WARN= CFLAGS_WARN_WALL=-Wall \
  CC=$TC/aarch64-linux-android26-clang CXX=$TC/aarch64-linux-android26-clang++
mkdir -p ../../../../../android/app/src/main/jniLibs/arm64-v8a
cp b/a64/7zz ../../../../../android/app/src/main/jniLibs/arm64-v8a/lib7zz.so
cd ../../../../../android && ./gradlew assembleRelease
```

### Signature

Pour que les mises à jour s'installent par-dessus la version précédente, toutes les versions doivent être signées
avec la même clé. Ajouter dans **Settings › Secrets and variables › Actions** :

- `ANDROID_KEYSTORE_BASE64` : le fichier `.jks` encodé en base64 (alias de clé `sevenzip`) ;
- `ANDROID_KEYSTORE_PASSWORD` : son mot de passe (le même pour le magasin et la clé).

Sans ces secrets, le workflow signe avec une clé temporaire.

### Traductions

Les chaînes communes avec l'app Mac viennent de `../scripts/strings.tsv`, celles propres à Android de
`strings-android.tsv`. `python3 android/gen_strings.py` régénère `app/src/main/res/values*/strings.xml`.

## Licences

Le moteur 7-Zip est distribué sous licence GNU LGPL avec la restriction unRAR, © Igor Pavlov.
Le texte complet est inclus dans l'app (Réglages › Licence) et les sources sont sur https://github.com/ip7z/7zip.
