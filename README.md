# Studio Tab — Backing tracks & tablatures

Appli Android (Kotlin + Jetpack Compose) 100 % hors ligne : sépare un morceau en pistes, crée des backing tracks,
génère des tablatures et règle un NUX Mighty Plug Pro. Cible : Xiaomi 14T, Android 16.

**État : phase 4 sur 6 — tablatures (basse et guitare).** Les phases suivantes (Bluetooth, analyse du son)
ne sont pas encore codées.

## Phase 4 : tablatures

Fiche d'un morceau dont les pistes sont prêtes › **Tablatures (basse, guitare)**.

- **Transcription** de la piste basse ou guitare avec **Basic Pitch** (Spotify, licence Apache 2.0, 230 Ko, embarqué dans
  l'APK, ONNX Runtime). Le calcul se fait sur le téléphone, en service de premier plan avec une notification.
- **Nettoyage** : notes trop courtes ou trop faibles retirées ; basse monophonique (une note à la fois) ; harmoniques
  parasites (octave, douzième) supprimées. Trois réglages de sensibilité (« Moins de notes », « Équilibré », « Plus de notes »),
  qui ne refont pas le calcul du modèle.
- **Tempo** estimé une fois par morceau, sur la batterie séparée (mesure en 4/4, tempo constant), ramené entre 72 et 150 BPM
  (l'estimation se trompait d'un facteur 2 sur « Hysteria » : 186 au lieu de 93). Réglable : saisie directe, ÷2, ×2, ±0,5,
  recalcul, et décalage du « 1 » d'un temps si les barres de mesure tombent au mauvais endroit.
- **Octave** : boutons « Plus grave / Plus aiguë » (±1 octave), car le modèle hésite d'une octave sur une basse saturée.
  Les notes isolées à une octave de leurs voisines (harmoniques) sont ramenées automatiquement.
- **Placement sur le manche** par programmation dynamique (Viterbi) : minimise les déplacements de la main, évite les
  écarts excessifs dans un accord, privilégie les positions basses. Accords pour la guitare. Accordages : basse standard,
  drop D, demi-ton plus bas, 5 cordes ; guitare standard, drop D, demi-ton plus bas, ton plus bas, DADGAD.
- **Fichiers** dans `4 Tablatures/Artiste - Titre/` : `basse.txt`, `guitare.txt` (tablature ASCII), `basse.musicxml`,
  `guitare.musicxml` (MuseScore, TuxGuitar) et `notes.mid` (une piste par instrument transcrit). Réécrits automatiquement
  quand on change l'accordage, la sensibilité ou le tempo.
- **Affichage** une mesure par ligne, avec défilement synchronisé sur le lecteur (repère ▼, mesure en cours surlignée) :
  toucher une mesure y envoie la lecture. Bouton **Plein écran** : barres du système masquées, écran maintenu allumé, police
  agrandie pour tenir en largeur (essayez en paysage), Lecture/Pause en haut ; « Quitter » ou le retour arrière en sort.
- **Limites** : première version à corriger, surtout pour la guitare ; tempo constant ; pas de reconnaissance des
  techniques (slides, bends, liés) ; le rythme est calé sur des doubles-croches.
- Les sorties du modèle sont gardées dans le stockage privé de l'appli (`files/tabs/`, ~1,8 Mo par minute et par instrument).

## Phase 3 : lecteur multipiste (backing track)

Fiche d'un morceau dont les pistes sont prêtes › **Ouvrir le lecteur**.

- **6 pistes synchronisées**, avec pour chacune un curseur de volume, **M** (muet) et **S** (solo). Un solo isole la piste ;
  sinon seules les pistes coupées sont retirées. Les changements se font en fondu (pas de claquement).
- **Vitesse de 50 % à 125 %** sans changer la hauteur des notes. Algorithme **WSOLA** écrit en Kotlin (pas de bibliothèque
  native) : l'étirement est appliqué une seule fois sur le mélange, donc les pistes restent parfaitement synchrones.
  La qualité est correcte pour travailler un passage ; elle baisse un peu en dessous de 75 %, surtout sur la batterie.
- **Boucle A-B** : « A ici » au début du passage, « B ici » à la fin. Le retour de B vers A est continu, même au ralenti.
- **Lecture en arrière-plan** : service de premier plan, notification avec Lecture/Pause et Arrêter, commandes sur l'écran
  verrouillé et au casque Bluetooth. Le son se coupe si le casque est débranché. Libération automatique après 15 min de pause.
- **Export du mix** dans `3 Backing tracks` : « Artiste - Titre - sans basse.m4a », « … - solo guitare.m4a »,
  « … - complet.m4a » ou « … - mix.m4a ». Format **M4A/AAC 256 kb/s** (Android n'a pas d'encodeur MP3), à vitesse normale.
- **Dernier réglage mémorisé** pour chaque morceau (volumes, muets, solos, vitesse).
- À la première ouverture d'un morceau, les 6 pistes sont décodées en fichiers de travail dans le cache de l'appli
  (≈ 40 Mo par minute de musique pour les 6 pistes) ; les ouvertures suivantes sont immédiates. Seul le dernier morceau ouvert est gardé.

## Mise à jour depuis l'appli

**Réglages › Mise à jour** : l'appli interroge GitHub (dernière release de la branche), compare le numéro de build avec
celui installé, puis, si une version plus récente existe, la télécharge et lance l'installation par-dessus l'ancienne
(Android demande une confirmation). Au tout premier usage, Android demande d'autoriser Studio Tab à installer des applis.

- C'est **le seul usage d'Internet** de l'appli : jamais d'audio, et rien n'est envoyé hors la requête de lecture.
  La permission Internet est donc présente dans l'APK depuis la version 0.2.1.
- Le dépôt GitHub doit rester **public** (sinon l'appli ne peut pas lire la release sans identifiant).
- Cette fonction n'existe qu'à partir de la 0.2.1 : la mise à jour *vers* la 0.2.1 se fait encore à la main.

## Phase 2 : séparation des pistes

- Bouton **« Séparer les pistes »** sur la fiche d'un morceau. Résultat dans `2 Pistes/Artiste - Titre/` :
  `batterie`, `basse`, `guitare`, `piano`, `voix`, `autres` (format **M4A / AAC 256 kb/s**).
- **Pourquoi M4A et pas MP3** : Android n'a pas d'encodeur MP3 intégré. L'AAC à 256 kb/s est de meilleure qualité
  qu'un MP3 de même débit et se lit partout. Ajouter LAME (bibliothèque C, LGPL) alourdirait la compilation sans bénéfice audible.
- **Modèle** : HT-Demucs 6 pistes (`htdemucs_6s`, export ONNX de StemSplit, version à poids fp16, 136 Mo),
  exécuté par ONNX Runtime sur le processeur. Il est **embarqué dans l'APK** (téléchargé au moment de la compilation sur
  GitHub, empreinte SHA-256 vérifiée) : l'appli n'a jamais besoin d'Internet.
- **Licence** : le code de Demucs est sous licence MIT. Pour les *poids* de la variante 6 pistes, l'auteur indique que la
  licence n'est pas claire (entraînée sur des données internes de Meta, probablement non commerciales). Usage personnel,
  sans redistribution : sans problème. À ne pas diffuser ni commercialiser tel quel.
- **Traitement en arrière-plan** : service de premier plan avec notification (progression, temps restant, bouton Annuler).
  Plusieurs morceaux peuvent être mis en file d'attente. Le téléphone ne se met pas en veille pendant le calcul.
- **Mémoire maîtrisée** : décodage vers un fichier temporaire, segments de 7,8 s avec recouvrement de 25 % et fondu
  enchaîné, pistes écrites au fur et à mesure. Les fichiers temporaires sont supprimés à la fin ou en cas d'échec.
- **Une seule fois par morceau** : le bouton est remplacé par le temps de traitement réel (durée du calcul, rapport à la
  durée de la musique, nombre de segments et de threads).
- Tous formats d'entrée (MP3, FLAC, M4A, OGG, WAV…), tous taux d'échantillonnage (rééchantillonnés en 44,1 kHz).
- Réglage du **nombre de threads** de l'IA dans les Réglages, pour comparer les temps.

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
- **Internet uniquement pour le bouton « Mise à jour »** : aucun fichier audio ne quitte le téléphone.

## Organisation du code

- `:engine` — Kotlin pur, testé sur ordinateur : découpage en segments, raccord, rééchantillonnage, ONNX Runtime.
- `:app` — Android : interface, stockage, décodage (MediaCodec), encodage AAC, service de premier plan.

## Obtenir l'APK (sans PC)

L'APK (≈ 185 Mo avec le modèle d'IA) est compilé automatiquement par GitHub à chaque envoi de code.

1. Sur le téléphone, ouvrez le dépôt GitHub → onglet **Releases** (ou **Actions** → dernier build → *Artifacts*).
2. Téléchargez **`StudioTab-debug.apk`** (dans Releases, c'est un fichier direct ; dans Actions, c'est un zip à extraire).
3. Ouvrez le fichier. Android demande d'autoriser l'installation depuis ce navigateur ou ce gestionnaire de fichiers : acceptez.
4. Lancez **Studio Tab**. Les mises à jour s'installent par-dessus la version précédente sans rien perdre
   (même clé de signature) ; vos fichiers restent dans `Backing Tracks`.

## Compiler soi-même (facultatif)

Nécessite JDK 17, le SDK Android (plateforme 36) et un accès à Hugging Face pour le modèle (une seule fois) : `./gradlew assembleDebug` →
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
