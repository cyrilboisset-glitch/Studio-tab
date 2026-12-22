# Studio Tab — Backing tracks & tablatures

Appli Android (Kotlin + Jetpack Compose) 100 % hors ligne : sépare un morceau en pistes, crée des backing tracks,
génère des tablatures et règle un NUX Mighty Plug Pro. Cible : Xiaomi 14T, Android 16.

**État : phases 1 à 3 et 5 validées (import, séparation, lecteur multipiste, pont Bluetooth Plug Pro) ; phase 6 (analyse du son → preset), boucle de correction USB-C (6b) et simulateur d'ampli en temps réel livrés, à valider à l'oreille sur le téléphone.**

La transcription en tablatures (phase 4, Basic Pitch) a été **retirée** : trop imprécise (octaves douteuses sur une basse
saturée, notes parasites, tempo à corriger). Le code reste dans l'historique git (commit `1c3e722`). Le dossier
« 4 Tablatures » de l'arborescence est conservé tel quel mais plus alimenté par l'appli.

Direction choisie : backing track + amplis et multi-effets, en deux temps : (1) piloter le NUX Mighty Plug Pro en
Bluetooth (phase 5, ci-dessous) ; (2) plus tard, simuler amplis et effets dans l'appli si la latence Android le permet.
Phase 6 : analyser le son d'une piste pour proposer un preset au Plug Pro ; boucle de correction par USB-C (6b) ;
simulateur d'amplis et d'effets dans l'appli : voir les sections ci-dessous.

## Répéter et jouer sur scène (version 0.17.0)

- **Interface.** L'accueil a une barre en bas : **Morceaux**, **Listes**, **Catalogue**, **Plug Pro**. La fiche d'un morceau est rangée en quatre onglets (**Jouer**, **Tablature**, **Son**, **Fichiers**). Dans le lecteur, la lecture reste en haut et le reste est en onglets (**Pistes**, **Répéter**, **Son**, **Studio**).
- **Boucles nommées.** Posez A et B puis **Enregistrer cette boucle** (intro, riff, solo…) : jusqu'à 24 par morceau, rappelées d'un appui, gardées si le morceau est renommé.
- **Listes de morceaux.** Onglet **Listes** : créez une liste, ordonnez les morceaux, puis **Jouer la liste** ou **Mode scène**. Le preset du Plug Pro suit le morceau ; un morceau sans preset laisse le son précédent. À la fin d'un morceau, le suivant est chargé et attend (désactivable). Les morceaux sans pistes séparées sont sautés.
- **Mode scène.** Gros boutons (lecture, début, boucles, précédent, suivant), écran gardé allumé.
- **Pédale Bluetooth.** Réglages › **Pédale Bluetooth**. Sont reconnues les pédales qui envoient des touches (mode clavier ou tourne-pages) ou des commandes média, pas celles qui n'envoient que du MIDI. Réglage de départ : « page suivante » joue ou arrête, « page précédente » revient au début ; chaque action peut apprendre une autre touche. La pédale agit dans le lecteur, la scène et la tablature, avec l'appli à l'écran.
- **Catalogue de sons hors ligne.** 30 morceaux, guitare et basse, livrés avec l'appli (`tools/gen_preset_catalog.py`), cherchables par groupe ou titre, et proposés dans l'onglet **Son** du morceau qui porte le même nom. Ce sont des points de départ composés d'après la connaissance du matériel des artistes, **non vérifiés à l'oreille**.

## Studio : s'enregistrer sur le morceau (version 0.12.0)

- **Enregistrer.** Dans le lecteur, la carte « Studio » enregistre l'entrée USB (interface audio comme la Scarlett Solo, ou
  Plug Pro) pendant que le morceau joue. La prise démarre avec le morceau (après le compte à rebours s'il est activé) et
  s'arrête à la pause ou à la fin. Vitesse à 100 % et sans boucle A-B.
- **Prises.** Jusqu'à 4 par morceau, gardées dans le stockage privé de l'appli (environ 5 Mo par minute chacune). Chaque prise
  est une piste de plus dans « Pistes » (curseur, M, S) et dans l'export du mix.
- **Recalage.** La latence de la carte son décale la prise : un réglage « Décalage » (en ms) l'avance. Il est repris pour les
  prises suivantes. Valeur de départ : 80 ms, une estimation à régler à l'oreille.
- **Canal.** Une interface à 2 entrées donne 2 canaux (Scarlett Solo : entrée 1 = micro XLR, entrée 2 = jack instrument).
  « Auto » garde celui où il y a du signal.
- **Ampli.** La prise est enregistrée sèche. L'interrupteur « Passer par l'ampli de l'appli » la fait passer, hors temps réel,
  dans le preset du simulateur, sans toucher à la prise d'origine.
- **Limites.** Pas de monitoring avec l'ampli de l'appli pendant la prise (utiliser le Direct Monitor de l'interface). L'appli
  doit rester à l'écran pendant l'enregistrement (Android coupe le micro des applis en arrière-plan).

## Tablature sur la télé, son sur le Plug Pro (version 0.11.0)

- **Image seulement.** Depuis l'écran de la tablature, « Afficher sur la télé… » envoie la tablature en grand sur un second
  écran (télé en HDMI ou USB-C vidéo, ou diffusion sans fil que le téléphone expose comme second écran). Elle suit le
  lecteur ; le téléphone garde son propre écran. L'appli n'envoie aucun son à la télé.
- **Son verrouillé.** Réglages › « Sortie du son » › « Plug Pro d'abord » (par défaut) dirige le lecteur vers le Plug Pro :
  USB d'abord, puis Bluetooth audio ; sinon Android choisit et l'écran prévient si une télé pourrait recevoir le son. Le son
  de l'appli est aussi marqué « non capturable », pour qu'une diffusion d'écran ne puisse pas le recopier.
- **Limite connue.** Si la télé n'apparaît pas comme second écran (diffusion d'écran Google qui recopie simplement le
  téléphone), il n'y a rien à « envoyer » : utilisez alors le plein écran de la tablature. Le réglage de sortie du son s'applique
  de la même façon.

## Tablatures Guitar Pro (versions 0.10.0 et 0.16.0)

L'appli ne calcule plus de tablatures : elle **lit celles que vous avez**, au format Guitar Pro.

- **Import :** fiche du morceau › « Importer un fichier Guitar Pro » (formats **.gp3, .gp4, .gp5** et, depuis 0.16.0,
  **.gp** de Guitar Pro 7 et 8). Le fichier est vérifié puis copié dans « 4 Tablatures/Artiste - Titre/ ». Guitar Pro 6 (.gpx)
  n'est pas lu : l'appli le dit et demande de l'exporter en .gp5.
- **Fichiers .gp (Guitar Pro 7/8) :** ce format n'a pas de spécification publique. Le lecteur suit la structure décrite par
  d'autres lecteurs libres (archive ZIP, `Content/score.gpif`). Il est vérifié sur une archive écrite à la main d'après cette
  structure, **pas sur un fichier produit par Guitar Pro** : si un de vos fichiers .gp ne s'ouvre pas ou s'affiche faux,
  dites-le, avec le fichier si possible. Les pistes sans cordes (piano, voix) sont ignorées ; les notes d'agrément sont ignorées ;
  le placement du tempo dans une mesure est une estimation.
- **Convertir un PDF de tablature :** fiche du morceau › « Convertir un PDF de tablature ». L'appli lit le texte et les traits du PDF
  **sur le téléphone** (PdfBox-Android, licence Apache 2.0) puis écrit une partition **.gp5** dans « 4 Tablatures » et l'ouvre
  dans le lecteur de tablature, avec défilement synchronisé. Deux sortes de PDF sont lues : ceux exportés par un logiciel de
  notation (portées dessinées, numéros de cases posés dessus ; Guitar Pro, MuseScore, TuxGuitar…), et les tablatures « en texte »
  (lignes `e|--0--2--|`). **Un scan ou une photo n'est pas lisible** : l'appli le dit et n'invente rien.
  - Les **numéros de cases** sont lus tels qu'écrits. Le **rythme est deviné** d'après l'espacement des notes dans la mesure
    (double-croche la plus proche), les durées sont déduites de l'écart avec la note suivante : c'est une première version à vérifier.
  - La **signature** et le **tempo** sont lus dans le PDF quand ils y sont ; sinon 4/4 et 100 BPM, modifiables avant d'enregistrer.
  - Plusieurs portées d'un même système (guitare 1, guitare 2, basse) donnent plusieurs pistes ; les pistes à 4 ou 5 cordes sont
    des basses. Pas de triolets, d'effets, de reprises ni de voix multiples.
  - Les triolets ne s'écrivent pas encore en .gp5 (l'écriture le refuse plutôt que d'écrire un fichier faux).
  - **Vérification :** deux PDF dessinés (portée gravée et tablature en texte) relus avec une bibliothèque PDF indépendante (Apache
    PDFBox sur ordinateur, même interface que PdfBox-Android) donnent exactement les notes attendues ; le fichier .gp5 écrit est relu
    par notre lecteur et par PyGuitarPro. **Pas essayé sur de vrais PDF de logiciels, ni sur le téléphone.**
- **Affichage :** une ligne par corde, une mesure après l'autre, avec le numéro des mesures, le choix de la piste (guitare, basse…),
  un mode plein écran et la mesure et le temps joués surlignés. Les notes liées et fantômes sont entre parenthèses, les notes
  étouffées sont des « x ». Les effets (bends, glissés, harmoniques…) sont lus mais pas dessinés.
- **Suivi de la lecture :** la tablature défile avec le lecteur, reprises et fins alternées comprises, et suit les changements de
  tempo écrits dans le fichier. Toucher une ligne y fait sauter la musique.
- **Calage :** une partition n'est pas l'enregistrement. « Caler sur la musique » règle le décalage de départ (boutons ou
  « la mesure N commence ici »), et la vitesse de la partition (boutons, ou « utiliser le tempo du morceau » à partir du tempo
  détecté dans le lecteur). Réglages mémorisés par morceau.
- **Limites :** une seule voix par mesure est affichée (la voix 2 seulement si la 1 est vide). Les signes de direction (coda, segno,
  D.C., D.S.) ne sont pas suivis. Le tempo est supposé fixe entre deux changements.
- **Vérification :** le lecteur de fichiers est comparé, temps par temps, à une bibliothèque Guitar Pro indépendante sur des
  partitions aléatoires riches (accords, effets, triolets, reprises, deux voix) dans les quatre variantes de format (3, 4, 5.00, 5.10).

## Compte à rebours de 4 temps (version 0.9.0)

Dans le lecteur, la case **Compte à rebours de 4 temps** est à cocher pour les morceaux qui commencent par l'instrument
que vous avez retiré : au lieu de partir à froid, l'appli joue 4 clics au tempo du morceau (le premier plus aigu),
puis la musique démarre pile un temps après le dernier clic.

- Il ne se joue que si on lance la lecture **depuis le début** du morceau (pas après un saut au milieu, ni sur une boucle A-B).
- **Tempo :** estimé automatiquement sur la batterie et la basse la première fois qu'on coche la case, puis mémorisé avec le
  mélange du morceau. Hypothèse : tempo constant. L'estimation se trompe parfois d'un facteur 2 : boutons ÷ 2, × 2, −1, +1,
  « Taper le tempo » (au moins 3 appuis) et « Détecter à nouveau ».
- **Vitesse réduite :** les clics suivent la vitesse choisie (à 75 %, ils sont plus espacés), comme la musique.
- La case et le tempo sont mémorisés par morceau. Le compte à rebours n'est pas inclus dans l'export.

## Pistes préparées, en arrière-plan (version 0.8.0)

Avant d'ouvrir le lecteur ou l'analyse, les 6 pistes d'un morceau doivent être décodées (environ 40 Mo par minute de
musique). Ce travail est maintenant **gardé** et fait **en arrière-plan** :

- **Gardé :** les pistes préparées sont conservées dans le stockage privé de l'appli (plusieurs morceaux à la fois,
  plus un seul). Rouvrir un morceau déjà préparé est instantané.
- **Séparation = préparation :** à la fin d'une séparation, le morceau est déjà prêt pour le lecteur.
- **Arrière-plan :** « Préparer maintenant » (fiche du morceau) met le travail en file d'attente, traité par un service
  au premier plan avec notification et bouton Annuler. On peut quitter l'écran et utiliser d'autres morceaux. Un seul
  morceau est préparé à la fois, les autres attendent leur tour. Le lecteur et l'analyse attendent la fin de la
  préparation si elle est déjà lancée, sans la refaire.
- **Bibliothèque :** une pastille indique « Prête pour le lecteur », « Préparation 42 % » ou « Préparation en attente ».
- **Place :** Réglages › « Pistes préparées pour le lecteur » (limite 2, 4, 8 ou 16 Go, bouton pour tout supprimer).
  Au-delà de la limite, les morceaux utilisés le moins récemment sont supprimés, jamais celui qui est ouvert.
- **Si les pistes M4A changent** (nouvelle séparation du même morceau), la préparation est automatiquement refaite.

## Simulateur d'ampli et boucle de correction (version 0.7.0)

**Simulateur** (écran « Simulateur » de la bibliothèque) : l'entrée audio (interface USB, Plug Pro en mode USB « Dry Out »,
prise casque, micro) passe dans un moteur DSP écrit en Kotlin (`engine/.../sim`) qui rejoue un preset du Plug Pro : noise gate,
compresseur, pédales de distorsion, amplis, baffles, égaliseurs, modulations, delays, réverbérations. Les 109 effets du
catalogue sont tous simulés, mais **de façon approximative** : ce sont des modèles génériques (courbes de saturation,
filtres de baffle, durées de réverbération) réglés sans pouvoir comparer à l'appareil, pas des copies du Plug Pro.
Le volume de sortie est calibré pour rester proche d'un réglage de gain à l'autre. Le simulateur utilise l'API audio Java
d'Android, pas Oboe : sa latence réelle n'a pas pu être mesurée (l'écran affiche seulement la taille des tampons). Il ne tourne
que pendant que l'appli est affichée. Le lecteur multipiste peut jouer en même temps (deux flux audio séparés).

**Boucle de correction** (depuis l'écran « Analyse du son ») : vous jouez par-dessus le morceau, l'appli enregistre votre prise
(depuis le Plug Pro en USB-C mode « Normal », ou depuis la sortie du simulateur), la mesure comme la piste d'origine et propose
des corrections bornées (gain, basses, aigus, présence, réverbération, delay). Sur des sons fabriqués par le simulateur, les
corrections réduisent l'écart en un à deux tours ; sur un vrai morceau (autre jeu, autre mixage) ce n'est pas démontré.

Permission ajoutée : **microphone** (`RECORD_AUDIO`), uniquement pour ces deux écrans ; aucun son n'est envoyé en ligne.

## Phase 6 : analyse du son et preset proposé

Fiche d'un morceau séparé › **Analyser le son (guitare / basse)**. L'appli décode la piste choisie, la mesure, puis
propose un preset du Plug Pro, expliqué ligne par ligne. Tout reste sur le téléphone.

Ce qui est mesuré (méthodes simples, seuils réglés sur des signaux synthétiques aux réglages connus et sur une vraie
basse saturée : ce sont des **estimations**, à valider à l'oreille) :

- **Saturation** : pente d'extinction (dB/s) de notes isolées ; clair / crunch / saturé, avec un indice de confiance.
- **Timbre** : spectre moyen en 4 bandes, comparé à un timbre moyen de référence (valeurs de référence estimées).
- **Réverbération** : durée estimée à partir des arrêts nets de notes ; « non mesurable » s'il y en a trop peu.
- **Delay** : écho repéré dans le rythme du son ; refusé si le rythme est trop régulier pour trancher.
- **Modulation (chorus, flanger, phaser) : non détectée.** Aucun détecteur n'a pu être validé, elle reste coupée.

Règles de conversion (`PresetPlanner`) : choix de l'ampli et du baffle selon la saturation et la brillance, gain, égaliseur,
réverbération, delay, noise gate pour la guitare très saturée. Le bouton **Envoyer au Plug Pro** applique le preset en
direct sur le preset réservé, **sans l'enregistrer** : l'enregistrement reste soumis à la confirmation de l'éditeur.

Limites : une piste séparée garde des traces des autres instruments ; réverbération et delay du studio ne se distinguent
pas toujours de ceux de la guitare ; le résultat est un son **proche, pas identique**. Le temps de delay s'affiche
désormais en ms dans l'éditeur.

## Phase 5 : pont Bluetooth avec le NUX Mighty Plug Pro

Bouton **Plug Pro** en haut de la bibliothèque. Quatre onglets :

- **Connexion** : recherche, connexion Bluetooth Low Energy MIDI (le téléphone se connecte directement, sans appairage
  dans les réglages d'Android), version du firmware. Rappel affiché : **fermer l'appli MightyAmp** pendant la connexion.
  Permission demandée : « Appareils à proximité » (Bluetooth), jamais la localisation. La batterie n'est pas
  transmise par le Plug Pro.
- **Presets** : les 7 presets lus sur l'appareil (ampli, baffle, effets allumés), choix du preset actif, choix de
  l'**emplacement réservé** (le 7 par défaut).
- **Éditeur** : les 29 amplis, 34 baffles + 20 IR perso, compresseur, distorsions, égaliseur, noise gate, modulation,
  delay et reverb, avec tous leurs réglages. Les changements sont envoyés **en direct** au Plug Pro.
- **Accordeur** : celui du Plug Pro (modes guitare, basse, chromatique), diapason 430-450 Hz.

**Règle de sécurité** : l'éditeur ne travaille que sur le preset réservé (il le sélectionne au premier geste), et
la seule commande qui écrit dans la mémoire de l'appareil (« Enregistrer ») n'est envoyée qu'après une confirmation
et seulement pour ce preset (`SaveGuard`, testé). Les 6 autres presets ne sont jamais modifiés, même provisoirement.

Le catalogue des effets (noms, numéros de CC, positions dans le preset, valeurs par défaut) est **généré** par
`tools/gen_plugpro_catalog.py` à partir des sources de Mightier Amp ; le protocole (UUID Bluetooth, SysEx, CC) est
réimplémenté en Kotlin dans `engine/…/plugpro/`. Les tests vérifient que les trames sont octet pour octet celles de
Mightier Amp. **Aucun test n'a pu être fait avec un vrai Plug Pro avant livraison.**

Limites connues : le temps de delay est affiché de 0 à 100 (pas en millisecondes) ; l'ordre des modules n'est pas
modifiable depuis l'écran ; la connexion ne survit pas à la fermeture de l'appli par Android.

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
- **Bibliothèque** : pochette, titre, artiste, état (Non traitée / Pistes prêtes).
  Chaque fiche a les boutons **Source** et **Pistes** qui ouvrent le dossier, et un bouton **Renommer**.
- **Internet uniquement pour le bouton « Mise à jour »** : aucun fichier audio ne quitte le téléphone. Le Bluetooth ne sert qu'au Plug Pro.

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

## Remerciements et licences

- **Mightier Amp** (https://github.com/tuntorius/mightier_amp), © 2020-2021 Dian Iliev (Tuntorius), licence MIT : le
  protocole du Plug Pro (UUID, SysEx, numéros de CC) et le catalogue d'effets en sont dérivés. Le texte de la licence
  est dans `NOTICE-MightierAmp.md`.

## Presets en JSON : importer et exporter (version 0.13.0)

Écran Plug Pro › onglet **Profils**. Un profil est un preset du Plug Pro gardé dans l'appli, en fichier JSON lisible.

- **Importer** : un fichier, ou du texte collé. Un fichier avec une seule erreur n'est pas importé du tout, et l'appli liste chaque problème avec son chemin (`modules.amp.reglages.Gain : 150 est hors de 0 à 100`).
- **Exporter** : un profil, ou tous, en fichier ou copiés dans le presse-papiers. On peut aussi copier le preset de l'éditeur.
- **Charger** : le profil va dans l'éditeur et le Plug Pro le joue tout de suite. Rien n'est écrit dans l'appareil tant que vous ne confirmez pas l'enregistrement du preset réservé.
- Deux profils de même nom ne s'écrasent jamais : le second devient « Nom (2) ».
- Format et catalogue complet des amplis, baffles et effets : [`docs/presets-json.md`](docs/presets-json.md) (la partie catalogue se régénère avec `python3 tools/gen_presets_doc.py`). Exemple : [`docs/exemple-preset.json`](docs/exemple-preset.json).

### Un preset guitare et un preset basse pour chaque morceau (version 0.14.0)

Dans le lecteur, la carte **Sons du Plug Pro pour ce morceau** garde un preset pour la guitare et un pour la basse, avec **Charger** (envoi en direct au Plug Pro, rien n'est enregistré dedans) et **Changer…**. Les presets sont rattachés tout seuls quand leur JSON porte `"morceau"` et `"instrument"` (voir `docs/presets-json.md`), ou choisis à la main. Les choix suivent le morceau s'il est renommé.

### Coller le JSON directement sur le morceau (version 0.15.0)

Sur la fiche d'un morceau (et dans le lecteur), la carte **Sons du Plug Pro pour ce morceau** a deux emplacements, Guitare et Basse. **Coller le JSON** garde le preset pour ce morceau, sans Plug Pro branché et même si le JSON ne cite pas le morceau. Un texte qui contient plusieurs presets donne celui de l'instrument de l'emplacement.

Le preset part au Plug Pro, en direct et sans rien y enregistrer, quand le lecteur est ouvert sur le morceau et que le Plug Pro est connecté (ou se connecte ensuite). L'instrument envoyé est celui choisi à la main (Guitare / Basse) ou, en automatique, d'après la piste coupée dans le mix : basse coupée, preset basse ; guitare coupée, preset guitare ; sinon la guitare. Il ne change pas en cours de morceau. Un interrupteur coupe l'envoi automatique.
