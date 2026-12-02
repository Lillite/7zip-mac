# 7-Zip pour macOS (Apple Silicon)

Interface graphique native macOS pour [7-Zip](https://github.com/ip7z/7zip), inspirée du gestionnaire 7-Zip de Windows.
L'app est écrite en SwiftUI et embarque le moteur officiel `7zz`, compilé depuis les sources d'Igor Pavlov.

- Ouvrir et parcourir une archive (7z, zip, rar, tar, gz, xz, iso, cab, …)
- Compresser par glisser-déposer : 7z, zip ou tar, niveau, méthode, archives fractionnées
- Mot de passe et chiffrement AES-256 (y compris les noms de fichiers en 7z)
- Extraire tout ou la sélection, tester, supprimer, glisser des fichiers vers le Finder
- 15 langues : anglais, français, allemand, russe, chinois, japonais, italien, espagnol, coréen,
  vietnamien, malais, portugais, hongrois, slovaque, catalan (suit la langue du système, modifiable dans Réglages ⌘,)

Configuration requise : Mac Apple Silicon, macOS 13 Ventura ou plus récent.

## Installation

1. Télécharger `7-Zip-x.y.z-arm64.dmg` depuis les [Releases](../../releases) (ou les artefacts du workflow *Build macOS app*).
2. Ouvrir le DMG et glisser **7-Zip** sur le dossier **Applications**.
3. L'app n'est pas notariée par Apple (signature ad hoc). Au premier lancement, macOS la bloque :
   ouvrir **Réglages Système › Confidentialité et sécurité** puis cliquer **Ouvrir quand même**.
   Autre méthode, dans le Terminal : `xattr -dr com.apple.quarantine /Applications/7-Zip.app`

## Compiler

Le workflow GitHub Actions `.github/workflows/build.yml` compile tout sur un runner macOS :

1. récupère les sources de 7-Zip (tag `SEVENZIP_TAG`) et compile `7zz` pour arm64 ;
2. compile l'app avec `swiftc` et assemble `7-Zip.app` ;
3. crée le DMG avec le raccourci vers Applications.

En local sur un Mac (Xcode ou Command Line Tools installés) :

```sh
git clone --depth 1 --branch 26.06 https://github.com/ip7z/7zip upstream
make -C upstream/CPP/7zip/Bundles/Alone2 -f ../../cmpl_mac_arm64.mak
scripts/build-app.sh upstream/CPP/7zip/Bundles/Alone2/b/m_arm64/7zz 1.0.0 26.06
```

Changer le numéro dans `VERSION` (ou pousser un tag `vX.Y.Z`) publie automatiquement une Release avec le DMG.

Les traductions sont dans `scripts/strings.tsv` ; `python3 scripts/gen_strings.py` régénère les fichiers `Resources/*.lproj`.

## Licences

Le moteur 7-Zip (`7zz`) est distribué sous licence GNU LGPL avec la restriction unRAR, © Igor Pavlov.
Le texte complet est inclus dans l'app (`Contents/Resources/7-Zip-License.txt`).
