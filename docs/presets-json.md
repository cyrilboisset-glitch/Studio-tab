# Presets Plug Pro en JSON : format et catalogue

<!-- Partie « catalogue » générée à partir de PlugProCatalog.kt : ne pas modifier à la main. -->

Le même format sert à l'import et à l'export (onglet **Profils** de l'écran Plug Pro). Voir `docs/exemple-preset.json`.

## Format

```json
{
  "format": "studiotab-preset",
  "version": 1,
  "nom": "Nom du preset",
  "morceau": "Artiste - Titre",
  "instrument": "guitare",
  "notes": "Sources, hypothèses, conseils",
  "niveau": 50,
  "ordre": ["gate", "comp", "mod", "efx", "amp", "cab", "eq", "reverb", "delay"],
  "modules": {
    "amp": { "effet": "Plexi 100", "actif": true, "reglages": { "Gain": 62, "Master": 60 } }
  }
}
```

- **Plusieurs presets** dans un fichier : `{ "presets": [ {…}, {…} ] }` ou une simple liste `[ {…}, {…} ]`.
- `nom` et `modules` sont obligatoires. `morceau`, `instrument`, `notes`, `niveau` (0 à 100, 50 par défaut) et `ordre` sont facultatifs.
- **Rattacher un preset à un morceau** : `morceau` est le nom du morceau tel qu'il est dans la bibliothèque (« Artiste - Titre »), `instrument` vaut `"guitare"` ou `"basse"`. L'appli range alors le preset tout seul parmi les sons de ce morceau, dans le lecteur : un pour la guitare, un pour la basse. La comparaison ignore la casse, les accents et la ponctuation. Si plusieurs presets visent le même morceau et le même instrument, le plus récemment importé est retenu. Les choix faits à la main dans le lecteur l'emportent toujours.
- `ordre` : la chaîne d'effets, les 9 modules cités une fois chacun. Par défaut : gate, comp, mod, efx, amp, cab, eq, reverb, delay.
- **Un module absent est coupé.** Un module présent est allumé, sauf `"actif": false`.
- `effet` : le nom de l'effet (sans tenir compte de la casse, des espaces ni de la ponctuation : `plexi100` = `Plexi 100`). S'il manque, c'est le premier effet du module.
- `reglages` : un réglage non cité garde la valeur par défaut de l'effet.
- **Valeurs** d'un réglage :
  - un **entier de 0 à 100** (c'est la valeur du Plug Pro, valable pour tous les réglages) ;
  - pour les réglages en **dB** (« +3 dB », de −12 à +12 pour le niveau du baffle, de −15 à +15 pour l'égaliseur), en **fréquence** (« 80 Hz » de 20 à 300 ; « 8 kHz » de 5 à 20) et en **durée de delay** (« 420 ms », la plage dépend du delay) : un texte avec son unité ;
  - pour un **interrupteur** : son nom (« On », « Off »…) ou son numéro.
- Un fichier avec une erreur n'est **pas du tout importé** : l'appli liste chaque problème avec son chemin (`modules.amp.reglages.Gain : 150 est hors de 0 à 100`).
- Les champs inconnus au niveau du preset sont ignorés avec un avertissement (faute de frappe probable).

## Catalogue

Modules : `gate`, `comp`, `efx`, `amp`, `cab`, `eq`, `mod`, `delay`, `reverb`. Pour chaque effet : ses réglages, leur plage et leur valeur par défaut. Un entier de 0 à 100 est toujours accepté ; l'unité (dB, Hz, ms) est une écriture plus lisible.

### `gate` — Noise Gate

- **Noise Gate** : Sensitivity (0 à 100 ; défaut 50), Decay (0 à 100 ; défaut 50)

### `comp` — Compresseur

- **Rose Comp** : Level (0 à 100 ; défaut 50), Sustain (0 à 100 ; défaut 50)
- **K Comp** : Level (0 à 100 ; défaut 50), Sustain (0 à 100 ; défaut 50), Clipping (0 à 100 ; défaut 50)
- **Studio Comp** : Gain (0 à 100 ; défaut 50), Threshold (0 à 100 ; défaut 50), Ratio (0 à 100 ; défaut 50), Release (0 à 100 ; défaut 50)

### `efx` — Distorsion / EFX

- **Distortion+** : Output (0 à 100 ; défaut 75), Sensitivity (0 à 100 ; défaut 80)
- **RC Boost** : Volume (0 à 100 ; défaut 40), Gain (0 à 100 ; défaut 35), Bass (0 à 100 ; défaut 35), Treble (0 à 100 ; défaut 70)
- **AC Boost** : Volume (0 à 100 ; défaut 40), Gain (0 à 100 ; défaut 60), Bass (0 à 100 ; défaut 35), Treble (0 à 100 ; défaut 50)
- **Dist One** : Level (0 à 100 ; défaut 50), Drive (0 à 100 ; défaut 40), Tone (0 à 100 ; défaut 55)
- **T Screamer** : Level (0 à 100 ; défaut 55), Drive (0 à 100 ; défaut 60), Tone (0 à 100 ; défaut 60)
- **Blues Drive** : Level (0 à 100 ; défaut 40), Gain (0 à 100 ; défaut 65), Tone (0 à 100 ; défaut 50)
- **Morning Drive** : Volume (0 à 100 ; défaut 50), Drive (0 à 100 ; défaut 70), Tone (0 à 100 ; défaut 65)
- **Eat Dist** : Volume (0 à 100 ; défaut 60), Distortion (0 à 100 ; défaut 65), Filter (0 à 100 ; défaut 70)
- **Red Dirt** : Level (0 à 100 ; défaut 50), Drive (0 à 100 ; défaut 65), Tone (0 à 100 ; défaut 50)
- **Crunch** : Volume (0 à 100 ; défaut 25), Gain (0 à 100 ; défaut 45), Tone (0 à 100 ; défaut 50)
- **Muff Fuzz** : Volume (0 à 100 ; défaut 40), Sustain (0 à 100 ; défaut 40), Tone (0 à 100 ; défaut 50)
- **Katana** : Volume (0 à 100 ; défaut 45), Boost (Off / On ; défaut Off)
- **ST Singer** : Volume (0 à 100 ; défaut 50), Gain (0 à 100 ; défaut 50), Filter (0 à 100 ; défaut 40)
- **Touch Wah** : Type (Cry / VX / Full / Talk ; défaut VX), Wow (0 à 100 ; défaut 35), Sense (0 à 100 ; défaut 90), Level (0 à 100 ; défaut 100), Up/Down Switch (Bas / Haut ; défaut Bas)

### `amp` — Ampli

- **Jazz Clean** — Guitar : Gain (0 à 100 ; défaut 65), Master (0 à 100 ; défaut 70), Bass (0 à 100 ; défaut 50), Middle (0 à 100 ; défaut 65), Treble (0 à 100 ; défaut 55), Bright (Off / On ; défaut On)
- **Deluxe Rvb** : Gain (0 à 100 ; défaut 65), Master (0 à 100 ; défaut 80), Bass (0 à 100 ; défaut 50), Middle (0 à 100 ; défaut 70), Treble (0 à 100 ; défaut 60)
- **Bass Mate** — Bass : Gain (0 à 100 ; défaut 60), Master (0 à 100 ; défaut 85), Bass (0 à 100 ; défaut 60), Middle (0 à 100 ; défaut 70), Treble (0 à 100 ; défaut 55), Presence (0 à 100 ; défaut 100)
- **Tweedy** — Guitar : Gain (0 à 100 ; défaut 78), Master (0 à 100 ; défaut 80), Tone (0 à 100 ; défaut 68)
- **Twin Reverb** : Gain (0 à 100 ; défaut 50), Master (0 à 100 ; défaut 50), Bass (0 à 100 ; défaut 50), Middle (0 à 100 ; défaut 50), Treble (0 à 100 ; défaut 50), Bright (Off / On ; défaut On)
- **Hiwire** : Gain (0 à 100 ; défaut 50), Master (0 à 100 ; défaut 76), Bass (0 à 100 ; défaut 75), Middle (0 à 100 ; défaut 62), Treble (0 à 100 ; défaut 50), Presence (0 à 100 ; défaut 54)
- **Cali Crunch** : Gain (0 à 100 ; défaut 60), Master (0 à 100 ; défaut 92), Bass (0 à 100 ; défaut 42), Middle (0 à 100 ; défaut 59), Treble (0 à 100 ; défaut 66), Presence (0 à 100 ; défaut 49)
- **Class A15** : Gain (0 à 100 ; défaut 50), Master (0 à 100 ; défaut 50), Bass (0 à 100 ; défaut 50), Treble (0 à 100 ; défaut 50), Cut (0 à 100 ; défaut 50)
- **Class A30** : Gain (0 à 100 ; défaut 50), Master (0 à 100 ; défaut 80), Bass (0 à 100 ; défaut 60), Treble (0 à 100 ; défaut 60), Cut (0 à 100 ; défaut 40)
- **Plexi 100** : Gain (0 à 100 ; défaut 71), Master (0 à 100 ; défaut 66), Bass (0 à 100 ; défaut 60), Middle (0 à 100 ; défaut 62), Treble (0 à 100 ; défaut 53), Presence (0 à 100 ; défaut 67)
- **Plexi 45** : Gain (0 à 100 ; défaut 26), Master (0 à 100 ; défaut 53), Bass (0 à 100 ; défaut 60), Middle (0 à 100 ; défaut 62), Treble (0 à 100 ; défaut 53), Presence (0 à 100 ; défaut 67)
- **Brit 800** : Gain (0 à 100 ; défaut 44), Master (0 à 100 ; défaut 81), Bass (0 à 100 ; défaut 35), Middle (0 à 100 ; défaut 71), Treble (0 à 100 ; défaut 52), Presence (0 à 100 ; défaut 58)
- **1987x50** : Gain (0 à 100 ; défaut 44), Master (0 à 100 ; défaut 81), Bass (0 à 100 ; défaut 35), Middle (0 à 100 ; défaut 71), Treble (0 à 100 ; défaut 52), Presence (0 à 100 ; défaut 58)
- **Slo 100** : Gain (0 à 100 ; défaut 44), Master (0 à 100 ; défaut 81), Bass (0 à 100 ; défaut 35), Middle (0 à 100 ; défaut 71), Treble (0 à 100 ; défaut 52), Presence (0 à 100 ; défaut 58)
- **Fireman HBE** : Gain (0 à 100 ; défaut 70), Master (0 à 100 ; défaut 77), Bass (0 à 100 ; défaut 55), Middle (0 à 100 ; défaut 65), Treble (0 à 100 ; défaut 60), Presence (0 à 100 ; défaut 70)
- **Dual Rect** : Gain (0 à 100 ; défaut 60), Master (0 à 100 ; défaut 70), Bass (0 à 100 ; défaut 55), Middle (0 à 100 ; défaut 65), Treble (0 à 100 ; défaut 50), Presence (0 à 100 ; défaut 65)
- **DIE VH4** : Gain (0 à 100 ; défaut 68), Master (0 à 100 ; défaut 72), Bass (0 à 100 ; défaut 41), Middle (0 à 100 ; défaut 64), Treble (0 à 100 ; défaut 55), Presence (0 à 100 ; défaut 51)
- **Vibro King** : Gain (0 à 100 ; défaut 50), Master (0 à 100 ; défaut 50), Bass (0 à 100 ; défaut 50), Middle (0 à 100 ; défaut 50), Treble (0 à 100 ; défaut 50), Bright (Off / On ; défaut On)
- **Budda** : Gain (0 à 100 ; défaut 50), Master (0 à 100 ; défaut 50), Bass (0 à 100 ; défaut 50), Middle (0 à 100 ; défaut 50), Treble (0 à 100 ; défaut 50), Cut (0 à 100 ; défaut 50)
- **Mr. Z38** : Gain (0 à 100 ; défaut 44), Master (0 à 100 ; défaut 81), Bass (0 à 100 ; défaut 35), Middle (0 à 100 ; défaut 71), Treble (0 à 100 ; défaut 52), Cut (0 à 100 ; défaut 58)
- **Super Rvb** : Gain (0 à 100 ; défaut 65), Master (0 à 100 ; défaut 70), Bass (0 à 100 ; défaut 50), Middle (0 à 100 ; défaut 65), Treble (0 à 100 ; défaut 55), Bright (Off / On ; défaut On)
- **Brit Blues** : Gain (0 à 100 ; défaut 50), Master (0 à 100 ; défaut 50), Bass (0 à 100 ; défaut 50), Middle (0 à 100 ; défaut 50), Treble (0 à 100 ; défaut 50), Presence (0 à 100 ; défaut 50)
- **Match D30** : Gain (0 à 100 ; défaut 50), Master (0 à 100 ; défaut 50), Bass (0 à 100 ; défaut 50), Treble (0 à 100 ; défaut 50), Cut (0 à 100 ; défaut 50)
- **Brit 2000** : Gain (0 à 100 ; défaut 50), Master (0 à 100 ; défaut 50), Bass (0 à 100 ; défaut 50), Middle (0 à 100 ; défaut 50), Treble (0 à 100 ; défaut 50), Presence (0 à 100 ; défaut 50)
- **Uber HiGain** : Gain (0 à 100 ; défaut 50), Master (0 à 100 ; défaut 50), Bass (0 à 100 ; défaut 50), Middle (0 à 100 ; défaut 50), Treble (0 à 100 ; défaut 50), Presence (0 à 100 ; défaut 50)
- **AGL** — Bass : Gain (0 à 100 ; défaut 61), Master (0 à 100 ; défaut 89), Bass (0 à 100 ; défaut 72), Mid Freq (0 à 100 ; défaut 63), Middle (0 à 100 ; défaut 50), Treble (0 à 100 ; défaut 63)
- **MLD** : Gain (0 à 100 ; défaut 70), Master (0 à 100 ; défaut 91), Bass (0 à 100 ; défaut 59), Mid Freq (0 à 100 ; défaut 63), Middle (0 à 100 ; défaut 50), Treble (0 à 100 ; défaut 61)
- **Optima Air** — Acoustic : Gain (0 à 100 ; défaut 72), Master (0 à 100 ; défaut 100), Bass (0 à 100 ; défaut 50), Middle (0 à 100 ; défaut 50), Treble (0 à 100 ; défaut 50)
- **Stageman** : Gain (0 à 100 ; défaut 60), Master (0 à 100 ; défaut 90), Bass (0 à 100 ; défaut 50), Middle (0 à 100 ; défaut 50), Treble (0 à 100 ; défaut 50)

### `cab` — Baffle / IR

- **JZ120** — Electric IR : Level (−12 à +12 dB ; défaut +0.0 dB), Low Cut (20 à 300 Hz ; défaut 20 Hz), High Cut (5 à 20 kHz ; défaut 20.0 kHz)
- **DR112** : Level (−12 à +12 dB ; défaut +0.0 dB), Low Cut (20 à 300 Hz ; défaut 20 Hz), High Cut (5 à 20 kHz ; défaut 20.0 kHz)
- **TR212** : Level (−12 à +12 dB ; défaut +0.0 dB), Low Cut (20 à 300 Hz ; défaut 20 Hz), High Cut (5 à 20 kHz ; défaut 20.0 kHz)
- **HIWIRE412** : Level (−12 à +12 dB ; défaut +0.0 dB), Low Cut (20 à 300 Hz ; défaut 20 Hz), High Cut (5 à 20 kHz ; défaut 20.0 kHz)
- **CALI 112** : Level (−12 à +12 dB ; défaut +0.0 dB), Low Cut (20 à 300 Hz ; défaut 20 Hz), High Cut (5 à 20 kHz ; défaut 20.0 kHz)
- **A112** : Level (−12 à +12 dB ; défaut +0.0 dB), Low Cut (20 à 300 Hz ; défaut 20 Hz), High Cut (5 à 20 kHz ; défaut 20.0 kHz)
- **GB412** : Level (−12 à +12 dB ; défaut +0.0 dB), Low Cut (20 à 300 Hz ; défaut 20 Hz), High Cut (5 à 20 kHz ; défaut 20.0 kHz)
- **M1960AX** : Level (−12 à +12 dB ; défaut +0.0 dB), Low Cut (20 à 300 Hz ; défaut 20 Hz), High Cut (5 à 20 kHz ; défaut 20.0 kHz)
- **M1960AV** : Level (−12 à +12 dB ; défaut +0.0 dB), Low Cut (20 à 300 Hz ; défaut 20 Hz), High Cut (5 à 20 kHz ; défaut 20.0 kHz)
- **M1960TV** : Level (−12 à +12 dB ; défaut +0.0 dB), Low Cut (20 à 300 Hz ; défaut 20 Hz), High Cut (5 à 20 kHz ; défaut 20.0 kHz)
- **SLO412** : Level (−12 à +12 dB ; défaut +0.0 dB), Low Cut (20 à 300 Hz ; défaut 20 Hz), High Cut (5 à 20 kHz ; défaut 20.0 kHz)
- **FIREMAN 412** : Level (−12 à +12 dB ; défaut +0.0 dB), Low Cut (20 à 300 Hz ; défaut 20 Hz), High Cut (5 à 20 kHz ; défaut 20.0 kHz)
- **RECT 412** : Level (−12 à +12 dB ; défaut +0.0 dB), Low Cut (20 à 300 Hz ; défaut 20 Hz), High Cut (5 à 20 kHz ; défaut 20.0 kHz)
- **DIE412** : Level (−12 à +12 dB ; défaut +0.0 dB), Low Cut (20 à 300 Hz ; défaut 20 Hz), High Cut (5 à 20 kHz ; défaut 20.0 kHz)
- **MATCH212** : Level (−12 à +12 dB ; défaut +0.0 dB), Low Cut (20 à 300 Hz ; défaut 20 Hz), High Cut (5 à 20 kHz ; défaut 20.0 kHz)
- **UBER412** : Level (−12 à +12 dB ; défaut +0.0 dB), Low Cut (20 à 300 Hz ; défaut 20 Hz), High Cut (5 à 20 kHz ; défaut 20.0 kHz)
- **BS410** : Level (−12 à +12 dB ; défaut +0.0 dB), Low Cut (20 à 300 Hz ; défaut 20 Hz), High Cut (5 à 20 kHz ; défaut 20.0 kHz)
- **A212** : Level (−12 à +12 dB ; défaut +0.0 dB), Low Cut (20 à 300 Hz ; défaut 20 Hz), High Cut (5 à 20 kHz ; défaut 20.0 kHz)
- **M1960AHW** : Level (−12 à +12 dB ; défaut +0.0 dB), Low Cut (20 à 300 Hz ; défaut 20 Hz), High Cut (5 à 20 kHz ; défaut 20.0 kHz)
- **M1936** : Level (−12 à +12 dB ; défaut +0.0 dB), Low Cut (20 à 300 Hz ; défaut 20 Hz), High Cut (5 à 20 kHz ; défaut 20.0 kHz)
- **BUDDA112** : Level (−12 à +12 dB ; défaut +0.0 dB), Low Cut (20 à 300 Hz ; défaut 20 Hz), High Cut (5 à 20 kHz ; défaut 20.0 kHz)
- **Z212** : Level (−12 à +12 dB ; défaut +0.0 dB), Low Cut (20 à 300 Hz ; défaut 20 Hz), High Cut (5 à 20 kHz ; défaut 20.0 kHz)
- **SUPERVERB410** : Level (−12 à +12 dB ; défaut +0.0 dB), Low Cut (20 à 300 Hz ; défaut 20 Hz), High Cut (5 à 20 kHz ; défaut 20.0 kHz)
- **VIBROKING310** : Level (−12 à +12 dB ; défaut +0.0 dB), Low Cut (20 à 300 Hz ; défaut 20 Hz), High Cut (5 à 20 kHz ; défaut 20.0 kHz)
- **AGL_DB810** — Bass IR : Level (−12 à +12 dB ; défaut +0.0 dB), Low Cut (20 à 300 Hz ; défaut 20 Hz), High Cut (5 à 20 kHz ; défaut 20.0 kHz)
- **AMP_SV212** : Level (−12 à +12 dB ; défaut +0.0 dB), Low Cut (20 à 300 Hz ; défaut 20 Hz), High Cut (5 à 20 kHz ; défaut 20.0 kHz)
- **AMP_SV410** : Level (−12 à +12 dB ; défaut +0.0 dB), Low Cut (20 à 300 Hz ; défaut 20 Hz), High Cut (5 à 20 kHz ; défaut 20.0 kHz)
- **AMP_SV810** : Level (−12 à +12 dB ; défaut +0.0 dB), Low Cut (20 à 300 Hz ; défaut 20 Hz), High Cut (5 à 20 kHz ; défaut 20.0 kHz)
- **BASSGUY410** : Level (−12 à +12 dB ; défaut +0.0 dB), Low Cut (20 à 300 Hz ; défaut 20 Hz), High Cut (5 à 20 kHz ; défaut 20.0 kHz)
- **EDEN410** : Level (−12 à +12 dB ; défaut +0.0 dB), Low Cut (20 à 300 Hz ; défaut 20 Hz), High Cut (5 à 20 kHz ; défaut 20.0 kHz)
- **MKB410** : Level (−12 à +12 dB ; défaut +0.0 dB), Low Cut (20 à 300 Hz ; défaut 20 Hz), High Cut (5 à 20 kHz ; défaut 20.0 kHz)
- **G-HBIRD** — Acoustic IR : Level (−12 à +12 dB ; défaut +0.0 dB), Low Cut (20 à 300 Hz ; défaut 20 Hz), High Cut (5 à 20 kHz ; défaut 20.0 kHz)
- **G-J15** : Level (−12 à +12 dB ; défaut +0.0 dB), Low Cut (20 à 300 Hz ; défaut 20 Hz), High Cut (5 à 20 kHz ; défaut 20.0 kHz)
- **M-D45** : Level (−12 à +12 dB ; défaut +0.0 dB), Low Cut (20 à 300 Hz ; défaut 20 Hz), High Cut (5 à 20 kHz ; défaut 20.0 kHz)
- **IR perso 1 … IR perso 20** : mêmes réglages que les autres baffles (Level, Low Cut, High Cut).

### `eq` — Égaliseur

- **6-Band** : 100 (−15 à +15 dB ; défaut +0.0 dB), 220 (−15 à +15 dB ; défaut +0.0 dB), 500 (−15 à +15 dB ; défaut +0.0 dB), 1.2K (−15 à +15 dB ; défaut +0.0 dB), 2.6K (−15 à +15 dB ; défaut +0.0 dB), 6.4K (−15 à +15 dB ; défaut +0.0 dB)
- **10-Band** : Vol (−15 à +15 dB ; défaut +0.0 dB), 31 (−15 à +15 dB ; défaut +0.0 dB), 62 (−15 à +15 dB ; défaut +0.0 dB), 125 (−15 à +15 dB ; défaut +0.0 dB), 250 (−15 à +15 dB ; défaut +0.0 dB), 500 (−15 à +15 dB ; défaut +0.0 dB), 1K (−15 à +15 dB ; défaut +0.0 dB), 2K (−15 à +15 dB ; défaut +0.0 dB), 4K (−15 à +15 dB ; défaut +0.0 dB), 8K (−15 à +15 dB ; défaut +0.0 dB), 16K (−15 à +15 dB ; défaut +0.0 dB)

### `mod` — Modulation

- **CE-1** : Rate (0 à 100 ; défaut 39), Depth (0 à 100 ; défaut 60), Intensity (0 à 100 ; défaut 32)
- **CE-2** : Rate (0 à 100 ; défaut 50), Depth (0 à 100 ; défaut 50)
- **ST Chorus** : Rate (0 à 100 ; défaut 60), Width (0 à 100 ; défaut 36), Intensity (0 à 100 ; défaut 74)
- **Vibrato** : Rate (0 à 100 ; défaut 56), Depth (0 à 100 ; défaut 68)
- **Detune** : Shift-L (0 à 100 ; défaut 54), Shift-R (0 à 100 ; défaut 0), Mix (0 à 100 ; défaut 80)
- **Flanger** : Rate (0 à 100 ; défaut 59), Width (0 à 100 ; défaut 63), Level (0 à 100 ; défaut 59), Feedback (0 à 100 ; défaut 63)
- **Phase 90** : Speed (0 à 100 ; défaut 60)
- **Phase 100** : Speed (0 à 100 ; défaut 39), Intensity (0 à 100 ; défaut 60)
- **S.C.F.** : Speed (0 à 100 ; défaut 60), Width (0 à 100 ; défaut 70), Intensity (0 à 100 ; défaut 60), Mode (Chorus / P.M. / Flanger ; défaut P.M.)
- **U-Vibe** : Speed (0 à 100 ; défaut 50), Volume (0 à 100 ; défaut 80), Intensity (0 à 100 ; défaut 80), Mode (Chorus / Vibrato ; défaut Chorus)
- **Tremolo** : Rate (0 à 100 ; défaut 70), Depth (0 à 100 ; défaut 15)
- **Rotary** : Speed (0 à 100 ; défaut 50), Balance (0 à 100 ; défaut 50)
- **SCH-1** : Rate (0 à 100 ; défaut 30), Depth (0 à 100 ; défaut 70), Tone (0 à 100 ; défaut 60)
- **Mono Octave** : Sub (0 à 100 ; défaut 50), Dry (0 à 100 ; défaut 50), Up (0 à 100 ; défaut 50)

### `delay` — Delay

- **Analog** : Intensity (0 à 100 ; défaut 52), Rate (durée de 40 à 401 ms ; défaut 203 ms), Echo (0 à 100 ; défaut 45)
- **Digital Delay** : E.Level (0 à 100 ; défaut 49), Time (durée de 80 à 990 ms ; défaut 476 ms), Feedback (0 à 100 ; défaut 68)
- **Modulation** : Level (0 à 100 ; défaut 68), Time (durée de 18 à 1192 ms ; défaut 582 ms), Repeat (0 à 100 ; défaut 48), Mod (0 à 100 ; défaut 68)
- **Tape Echo** : Level (0 à 100 ; défaut 43), Time (durée de 53 à 546 ms ; défaut 438 ms), Repeat (0 à 100 ; défaut 56)
- **Pan Delay** : Level (0 à 100 ; défaut 45), Time (durée de 80 à 990 ms ; défaut 503 ms), Repeat (0 à 100 ; défaut 50)
- **Phi Delay** : Time (durée de 80 à 990 ms ; défaut 503 ms), Repeat (0 à 100 ; défaut 50), Mix (0 à 100 ; défaut 45)

### `reverb` — Reverb

- **Room** : Level (0 à 100 ; défaut 50), Decay (0 à 100 ; défaut 50), Tone (0 à 100 ; défaut 50)
- **Hall** : Level (0 à 100 ; défaut 50), Decay (0 à 100 ; défaut 50), Pre Delay (0 à 100 ; défaut 50), Liveliness (0 à 100 ; défaut 50)
- **Plate** : Level (0 à 100 ; défaut 50), Decay (0 à 100 ; défaut 50)
- **Spring** : Level (0 à 100 ; défaut 50), Decay (0 à 100 ; défaut 32)
- **Shimmer** : Mix (0 à 100 ; défaut 50), Decay (0 à 100 ; défaut 50), Shimmer (0 à 100 ; défaut 50)
- **Damp** : Mix (0 à 100 ; défaut 50), Depth (0 à 100 ; défaut 50)
