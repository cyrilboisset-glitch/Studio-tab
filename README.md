# Studio Tab — Backing tracks & tablatures

Appli Android (Kotlin + Jetpack Compose) 100 % hors ligne : sépare un morceau en pistes, crée des backing tracks,
génère des tablatures et règle un NUX Mighty Plug Pro. Cible : Xiaomi 14T, Android 16.

**État : phase 1 sur 6 — dossiers et import.** Les phases suivantes (séparation, lecteur, tablatures, Bluetooth,
analyse du son) ne sont pas encore codées.

## Ce que fait la phase 1

- **Dossiers.** Au premier lancement, vous choisissez un dossier (Documents, Musique…). L'appli y crée :
  `Backing Tracks/` avec `1 Sources`, `2 Pistes`, `3 Backing tracks`, `4 Tablatures`. L'accès est conservé
  (Storage Access Framework, accès persistant).
- **Tous les formats audio** : MP3, FLAC, M4A/AAC, OGG/Opus, WAV, etc.
- **Trois façons d'importer** un fichier dans `1 Sources` (copie, sous le nom `Artiste - Titre.ext`) :
  1. **Dossier de récupération** : vous choisissez un ou plusieurs dossiers (ex. Téléchargements). Les nouveaux
     fichiers audio qui y apparaissent sont proposés, avec notification même appli fermée.
  2. **Menu Partager** d'Android : Studio Tab apparaît comme destination pour les fichiers audio.
  3. **Bouton « Ajouter un fichier »** (sélecteur de fichiers).
- **Dossier surveillé** : tout fichier déposé à la main dans `1 Sources` apparaît dans la bibliothèque, avec notification.
- **Nommage automatique** « Artiste - Titre » depuis les tags (ID3, Vorbis, MP4), modifiable avant l'import. Les caractères
  interdits (`/ \ : * ? " < > |`) sont retirés, les accents sont conservés.
- **Bibliothèque** : pochette, titre, artiste, état (Non traitée / Pistes prêtes / Tablatures prêtes).
  Chaque fiche a les boutons **Source**, **Pistes**, **Tablatures** qui ouvrent le dossier, et un bouton **Renommer**.
- **Aucune permission Internet** dans l'APK : rien ne peut sortir du téléphone.

## Obtenir l'APK (sans PC)

L'APK est compilé automatiquement par GitHub à chaque envoi de code.

1. Sur le téléphone, ouvrez le dépôt GitHub → onglet **Releases** (ou **Actions** → dernier build → *Artifacts*).
2. Téléchargez **`StudioTab-debug.apk`** (dans Releases, c'est un fichier direct ; dans Actions, c'est un zip à extraire).
3. Ouvrez le fichier. Android demande d'autoriser l'installation depuis ce navigateur ou ce gestionnaire de fichiers : acceptez.
4. Lancez **Studio Tab**. Les mises à jour s'installent par-dessus la version précédente sans rien perdre
   (même clé de signature) ; vos fichiers restent dans `Backing Tracks`.

## Compiler soi-même (facultatif)

Nécessite JDK 17 et le SDK Android (plateforme 36) : `./gradlew assembleDebug` →
`app/build/outputs/apk/debug/app-debug.apk`.

## Réglages à connaître sur Xiaomi (HyperOS)

Pour que la détection fonctionne appli fermée : Paramètres › Applications › Studio Tab › Économie d'énergie →
« Aucune restriction », et activer « Démarrage automatique ». L'écran Réglages de l'appli a des raccourcis.
Sans cela, la détection marche quand même à chaque ouverture de l'appli.

## Architecture

```
app/src/main/kotlin/com/studiotab/app/
├── MainActivity, MainViewModel, AppContainer (injection manuelle)
├── domain/   Naming (règles « Artiste - Titre »), Song, états
├── data/
│   ├── storage/   SAF (dossier racine, 4 sous-dossiers)
│   ├── library/   scan de « 1 Sources », import, renommage, cache Room
│   ├── inbox/     dossier de récupération (MediaStore, tous formats)
│   ├── importing/ préparation d'un fichier (tags, copie temporaire)
│   ├── metadata/  lecture des tags et pochettes
│   └── settings/  préférences (DataStore)
├── work/     surveillance en arrière-plan (WorkManager) + notifications
└── ui/       écrans Compose
```

Principe : **le système de fichiers fait foi**. La base Room n'est qu'un cache ; si elle est perdue, la bibliothèque
est reconstruite en relisant les dossiers.
