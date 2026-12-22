#!/usr/bin/env python3
"""Génère engine/src/main/resources/catalogue/presets.json, le catalogue de presets livré avec l'appli.

Les réglages sont composés à la main d'après la connaissance générale du matériel des artistes : ce sont des
points de départ, pas des copies vérifiées à l'oreille. Le test PresetCatalogTest relit tout le fichier avec
le lecteur de l'appli.
"""
import json
import pathlib

OUT = pathlib.Path(__file__).resolve().parent.parent / "engine/src/main/resources/catalogue/presets.json"


def fx(effect, **settings):
    """Un module allumé : nom de l'effet et réglages (les « _ » des noms deviennent des espaces)."""
    return {"effet": effect, "reglages": {k.replace("__", ".").replace("_", " "): v for k, v in settings.items()}}


def amp(name, gain, master, bass=None, middle=None, treble=None, presence=None, cut=None, tone=None):
    values = [("Gain", gain), ("Master", master), ("Bass", bass), ("Middle", middle), ("Treble", treble),
              ("Presence", presence), ("Cut", cut), ("Tone", tone)]
    return {"effet": name, "reglages": {k: v for k, v in values if v is not None}}


def cab(name, low="80 Hz", high="9 kHz", level="+0 dB"):
    return {"effet": name, "reglages": {"Level": level, "Low Cut": low, "High Cut": high}}


def gate(sens=40, decay=45):
    return fx("Noise Gate", Sensitivity=sens, Decay=decay)


def comp(level=52, sustain=55):
    return fx("Rose Comp", Level=level, Sustain=sustain)


def room(level=15, decay=30):
    return fx("Room", Level=level, Decay=decay, Tone=50)


def plate(level=22, decay=38):
    return fx("Plate", Level=level, Decay=decay)


def hall(level=25, decay=50):
    return fx("Hall", Level=level, Decay=decay, Pre_Delay=30, Liveliness=45)


def spring(level=25, decay=30):
    return fx("Spring", Level=level, Decay=decay)


def digital(ms, feedback=25, level=28):
    return {"effet": "Digital Delay", "reglages": {"E.Level": level, "Time": f"{ms} ms", "Feedback": feedback}}


def tape(ms, repeat=28, level=28):
    return {"effet": "Tape Echo", "reglages": {"Level": level, "Time": f"{ms} ms", "Repeat": repeat}}


def eq(b100=0, b220=0, b500=0, k12=0, k26=0, k64=0):
    def db(v):
        return f"{v:+d} dB"
    return {"effet": "6-Band", "reglages": {"100": db(b100), "220": db(b220), "500": db(b500),
                                             "1.2K": db(k12), "2.6K": db(k26), "6.4K": db(k64)}}


def bass_rig(gain=50, master=80, bass=60, mid=50, treble=55, model="AGL", speaker="AGL_DB810",
             drive=None, compressor=(52, 55), equalizer=None, high="7 kHz"):
    modules = {"comp": comp(*compressor)}
    if drive is not None:
        modules["efx"] = drive
    if model == "Bass Mate":
        modules["amp"] = amp(model, gain, master, bass, mid, treble, presence=60)
    else:
        modules["amp"] = {"effet": model, "reglages": {"Gain": gain, "Master": master, "Bass": bass,
                                                       "Mid Freq": 60, "Middle": mid, "Treble": treble}}
    modules["cab"] = cab(speaker, low="30 Hz", high=high)
    if equalizer is not None:
        modules["eq"] = equalizer
    return modules


CAUTION = " Point de départ d'après ma connaissance du matériel, non vérifié à l'oreille : ajustez le gain en premier."

SONGS = []


def song(artist, title, guitar=None, bass=None):
    presets = []
    for instrument, spec in (("guitare", guitar), ("basse", bass)):
        if spec is None:
            continue
        note, level, modules = spec
        presets.append({"nom": f"{title} - {instrument}", "morceau": f"{artist} - {title}", "instrument": instrument,
                        "notes": note + CAUTION, "niveau": level, "modules": modules})
    SONGS.extend(presets)


# ------------------------------------------------------------------ Muse

song("Muse", "Plug in Baby",
     guitar=("Fuzz épais devant un ampli britannique peu saturé, baffle 4x12. L'octave et la Whammy ne sont pas reproduites.", 55,
             {"gate": gate(45, 40), "efx": fx("Muff Fuzz", Volume=55, Sustain=72, Tone=55),
              "amp": amp("Plexi 100", 35, 60, 50, 60, 55, presence=55), "cab": cab("M1960AV", high="8 kHz"), "reverb": room()}),
     bass=("Basse ronde avec du mordant : compresseur, légère saturation, baffle 8x10.", 55,
           bass_rig(55, 80, 60, 50, 60, drive=fx("Dist One", Level=50, Drive=35, Tone=50),
                    equalizer=eq(b100=2, b500=-2, k12=2, k26=1, k64=-2))))

song("Muse", "Hysteria",
     guitar=("Saturation serrée d'ampli à fort gain pour le refrain et les accords.", 52,
             {"gate": gate(48, 40), "amp": amp("Brit 800", 68, 62, 45, 65, 58, presence=55),
              "cab": cab("M1960AV", high="8 kHz"), "reverb": room(12, 28)}),
     bass=("Le riff : basse très saturée (fuzz et distorsion), avec du grave conservé par l'ampli de basse.", 52,
           bass_rig(62, 75, 58, 55, 62, drive=fx("Muff Fuzz", Volume=55, Sustain=68, Tone=62),
                    compressor=(50, 60), equalizer=eq(b100=3, b220=-1, b500=-2, k12=2, k26=2, k64=-1), high="8 kHz")))

song("Muse", "New Born",
     guitar=("Partie saturée : fuzz devant un ampli britannique. L'introduction au piano n'a pas de guitare.", 54,
             {"gate": gate(48, 40), "efx": fx("Muff Fuzz", Volume=52, Sustain=65, Tone=58),
              "amp": amp("Brit 800", 48, 62, 50, 60, 58, presence=58), "cab": cab("M1960AV", high="8 kHz"),
              "reverb": room(14, 30)}),
     bass=("Basse saturée et nette dans l'attaque.", 54,
           bass_rig(58, 78, 60, 55, 60, drive=fx("Dist One", Level=52, Drive=55, Tone=55),
                    equalizer=eq(b100=2, b500=-2, k12=2, k26=1))))

song("Muse", "Time Is Running Out",
     guitar=("Crunch puis refrain saturé, ampli britannique.", 52,
             {"gate": gate(40, 45), "amp": amp("Brit 800", 55, 62, 48, 65, 56, presence=52),
              "cab": cab("M1960AV", high="8 kHz"), "reverb": room()}),
     bass=("Ligne de basse ronde avec une saturation légère qui la fait ressortir.", 55,
           bass_rig(52, 80, 65, 50, 52, drive=fx("Dist One", Level=50, Drive=28, Tone=45),
                    equalizer=eq(b100=2, b500=-1, k12=1, k64=-2))))

song("Muse", "Supermassive Black Hole",
     guitar=("Fuzz très compressé et peu de grave, son sec.", 52,
             {"gate": gate(55, 35), "efx": fx("Muff Fuzz", Volume=50, Sustain=78, Tone=65),
              "amp": amp("Plexi 45", 40, 55, 40, 68, 60, presence=55), "cab": cab("GB412", low="120 Hz", high="7 kHz")}),
     bass=("Basse sèche et précise, saturation modérée.", 55,
           bass_rig(50, 80, 58, 55, 52, drive=fx("Dist One", Level=50, Drive=30, Tone=50))))

song("Muse", "Stockholm Syndrome",
     guitar=("Riff à fort gain, ampli moderne et baffle 4x12.", 50,
             {"gate": gate(58, 35), "amp": amp("Dual Rect", 68, 58, 52, 52, 58, presence=60),
              "cab": cab("RECT 412", high="8 kHz"), "reverb": room(10, 25)}),
     bass=("Basse saturée et lourde.", 52,
           bass_rig(62, 76, 62, 50, 58, drive=fx("Muff Fuzz", Volume=50, Sustain=58, Tone=55))))

# ------------------------------------------------------------------ Jamiroquai

song("Jamiroquai", "Too Young to Die",
     guitar=("Guitare funk claire et percussive : ampli clair, compression, peu de grave.", 58,
             {"comp": comp(55, 50), "amp": amp("Twin Reverb", 35, 60, 40, 55, 62),
              "cab": cab("TR212", low="120 Hz", high="9 kHz"), "reverb": room(12, 25)}),
     bass=("Basse funk ronde et claire, compression nette.", 58,
           bass_rig(40, 82, 62, 50, 58, compressor=(55, 62), speaker="AMP_SV410",
                    equalizer=eq(b100=2, b500=-2, k26=2))))

song("Jamiroquai", "Virtual Insanity",
     guitar=("Guitare claire discrète, accords courts.", 55,
             {"comp": comp(52, 48), "amp": amp("Jazz Clean", 45, 62, 42, 55, 58),
              "cab": cab("JZ120", low="120 Hz"), "reverb": room()}),
     bass=("Basse profonde et chaude, attaque douce.", 58,
           bass_rig(38, 82, 68, 48, 45, compressor=(55, 58), speaker="AMP_SV410", high="5 kHz")))

song("Jamiroquai", "Cosmic Girl",
     guitar=("Funk clair avec un peu de chorus.", 55,
             {"comp": comp(55, 52), "amp": amp("Jazz Clean", 45, 62, 40, 55, 62), "cab": cab("JZ120", low="120 Hz"),
              "mod": fx("CE-2", Rate=35, Depth=35), "reverb": room(14, 30)}),
     bass=("Basse disco, régulière et compressée.", 58,
           bass_rig(40, 82, 62, 52, 55, compressor=(56, 62), speaker="AMP_SV410")))

# ------------------------------------------------------------------ Rock

song("AC/DC", "Back in Black",
     guitar=("Plexi ouvert, gain moyen : le son vient de l'attaque, pas de la saturation.", 55,
             {"amp": amp("Plexi 100", 52, 65, 48, 65, 60, presence=55), "cab": cab("M1960AX"), "reverb": room(8, 20)}),
     bass=("Basse droite et épaisse.", 57, bass_rig(48, 82, 62, 55, 45, speaker="AMP_SV810", high="5 kHz")))

song("AC/DC", "Highway to Hell",
     guitar=("Plexi crunch, médiums en avant.", 55,
             {"amp": amp("Plexi 100", 55, 65, 48, 68, 58, presence=55), "cab": cab("M1960AX"), "reverb": room(8, 20)}),
     bass=("Basse droite et épaisse.", 57, bass_rig(46, 82, 62, 55, 45, speaker="AMP_SV810", high="5 kHz")))

song("Guns N' Roses", "Sweet Child O' Mine",
     guitar=("Ampli britannique à gain soutenu, son chaud, un peu de delay pour le solo.", 52,
             {"gate": gate(35, 50), "amp": amp("Brit 800", 66, 62, 52, 68, 50, presence=50), "cab": cab("M1960AV", high="7 kHz"),
              "delay": digital(330, 20, 20), "reverb": plate(18, 35)}),
     bass=("Basse claire avec de l'attaque.", 55, bass_rig(48, 80, 58, 55, 62)))

song("Metallica", "Enter Sandman",
     guitar=("Fort gain serré, médiums creusés, noise gate marqué.", 48,
             {"gate": gate(62, 30), "amp": amp("Dual Rect", 70, 55, 62, 35, 62, presence=60), "cab": cab("RECT 412", high="8 kHz"),
              "eq": eq(b100=2, b500=-4, k26=2)}),
     bass=("Basse puissante, peu de médiums.", 55, bass_rig(52, 80, 65, 40, 55, speaker="AMP_SV810")))

song("Metallica", "Nothing Else Matters",
     guitar=("Arpèges clairs, chorus léger et réverbération.", 55,
             {"comp": comp(50, 50), "amp": amp("Jazz Clean", 48, 65, 48, 55, 58), "cab": cab("JZ120"),
              "mod": fx("CE-2", Rate=30, Depth=35), "reverb": hall(28, 55)}),
     bass=("Basse douce et ronde.", 57, bass_rig(38, 82, 62, 48, 45, high="5 kHz")))

song("Nirvana", "Smells Like Teen Spirit",
     guitar=("Refrain : distorsion franche devant un ampli clair. Le couplet se joue distorsion coupée, avec le chorus.", 50,
             {"gate": gate(40, 40), "efx": fx("Distortion+", Output=62, Sensitivity=82),
              "amp": amp("Twin Reverb", 40, 58, 55, 45, 58), "cab": cab("GB412", high="8 kHz"), "reverb": room(10, 25)}),
     bass=("Basse grasse, légèrement saturée.", 55,
           bass_rig(55, 80, 62, 52, 50, drive=fx("Dist One", Level=50, Drive=25, Tone=45))))

song("Nirvana", "Come As You Are",
     guitar=("Chorus très marqué sur un son presque clair.", 55,
             {"amp": amp("Twin Reverb", 42, 62, 55, 55, 48), "cab": cab("TR212", high="7 kHz"),
              "mod": fx("CE-2", Rate=28, Depth=72), "reverb": room(14, 30)}),
     bass=("Basse ronde.", 57, bass_rig(46, 80, 62, 52, 45, high="5 kHz")))

song("Red Hot Chili Peppers", "Californication",
     guitar=("Son presque clair et sec, type Stratocaster dans un ampli peu poussé.", 57,
             {"comp": comp(50, 45), "amp": amp("Twin Reverb", 38, 62, 48, 55, 58), "cab": cab("TR212"), "reverb": room(12, 28)}),
     bass=("Basse claire et dynamique.", 57, bass_rig(46, 80, 58, 52, 60, speaker="AMP_SV410")))

song("Red Hot Chili Peppers", "Under the Bridge",
     guitar=("Clair, chaud, avec une réverbération légère.", 57,
             {"comp": comp(48, 48), "amp": amp("Deluxe Rvb", 40, 65, 50, 58, 55), "cab": cab("TR212"), "reverb": spring(22, 30)}),
     bass=("Basse chaude et présente.", 57, bass_rig(44, 80, 62, 52, 52, speaker="AMP_SV410")))

song("Rage Against the Machine", "Killing in the Name",
     guitar=("Ampli britannique serré, gain fort mais lisible. Guitare accordée en drop D.", 52,
             {"gate": gate(52, 35), "amp": amp("Brit 800", 64, 62, 58, 60, 55, presence=55), "cab": cab("M1960AV", high="8 kHz")}),
     bass=("Basse saturée et agressive.", 52,
           bass_rig(60, 78, 62, 55, 58, drive=fx("Muff Fuzz", Volume=50, Sustain=52, Tone=55))))

song("The White Stripes", "Seven Nation Army",
     guitar=("Son brut et fuzzé. Le riff d'origine est joué à la guitare avec une octave vers le bas.", 52,
             {"gate": gate(48, 40), "efx": fx("Muff Fuzz", Volume=48, Sustain=55, Tone=50),
              "amp": amp("Tweedy", 55, 62, tone=55), "cab": cab("A212", high="7 kHz"), "reverb": room(15, 30)}),
     bass=("Pour jouer le riff à la basse : son plein, un peu de grain.", 55,
           bass_rig(55, 80, 64, 55, 48, drive=fx("Dist One", Level=50, Drive=30, Tone=45), high="5 kHz")))

song("Deep Purple", "Smoke on the Water",
     guitar=("Crunch d'ampli britannique, médiums présents.", 55,
             {"amp": amp("Plexi 100", 50, 65, 45, 70, 58, presence=55), "cab": cab("M1960AX"), "reverb": room(12, 30)}),
     bass=("Basse avec de l'attaque et un léger grain.", 55,
           bass_rig(55, 80, 58, 58, 58, drive=fx("Dist One", Level=50, Drive=22, Tone=55))))

song("Led Zeppelin", "Whole Lotta Love",
     guitar=("Crunch ouvert et un peu de slap-back. Les effets de studio de l'original ne sont pas reproduits.", 53,
             {"amp": amp("Plexi 45", 62, 62, 50, 65, 58, presence=55), "cab": cab("GB412", high="8 kHz"),
              "delay": tape(110, 10, 18), "reverb": room(14, 30)}),
     bass=("Basse chaude, attaque aux doigts.", 57, bass_rig(50, 80, 62, 55, 45, model="Bass Mate", speaker="BASSGUY410", high="5 kHz")))

# ------------------------------------------------------------------ Guitar heroes et pop rock

song("Jimi Hendrix", "Purple Haze",
     guitar=("Fuzz devant un Plexi. L'Octavia du solo n'est pas reproduite.", 52,
             {"gate": gate(40, 45), "efx": fx("Muff Fuzz", Volume=50, Sustain=58, Tone=58),
              "amp": amp("Plexi 100", 45, 65, 50, 60, 55, presence=55), "cab": cab("M1960AX", high="8 kHz"), "reverb": room(14, 32)}),
     bass=("Basse ronde et un peu poussée.", 55, bass_rig(55, 80, 60, 55, 45, model="Bass Mate", speaker="BASSGUY410", high="5 kHz")))

song("Pink Floyd", "Another Brick in the Wall",
     guitar=("Clair compressé et léger delay pour la rythmique ; montez le gain pour le solo.", 55,
             {"comp": comp(55, 58), "amp": amp("Hiwire", 35, 68, 55, 55, 58, presence=50), "cab": cab("HIWIRE412"),
              "delay": digital(440, 22, 18), "reverb": plate(18, 35)}),
     bass=("Basse ronde et mate.", 57, bass_rig(42, 82, 64, 50, 40, high="5 kHz")))

song("Pink Floyd", "Comfortably Numb",
     guitar=("Solo : fuzz doux, Hiwatt, delay long et réverbération.", 50,
             {"gate": gate(35, 60), "comp": comp(52, 55), "efx": fx("Muff Fuzz", Volume=52, Sustain=68, Tone=48),
              "amp": amp("Hiwire", 35, 66, 55, 60, 52, presence=45), "cab": cab("HIWIRE412", high="7 kHz"),
              "delay": digital(440, 32, 30), "reverb": hall(25, 55)}),
     bass=("Basse profonde et douce.", 57, bass_rig(40, 82, 64, 48, 40, high="5 kHz")))

song("Dire Straits", "Sultans of Swing",
     guitar=("Clair avec un soupçon de grain, réverbération à ressort, jeu aux doigts.", 58,
             {"comp": comp(48, 45), "amp": amp("Twin Reverb", 40, 62, 45, 58, 62), "cab": cab("TR212", low="100 Hz"),
              "reverb": spring(20, 28)}),
     bass=("Basse claire et souple.", 57, bass_rig(40, 80, 58, 50, 55, speaker="AMP_SV410")))

song("Queen", "Another One Bites the Dust",
     guitar=("Accords secs et clairs.", 55,
             {"amp": amp("Class A30", 40, 70, 45, treble=62, cut=45), "cab": cab("A212", low="100 Hz"), "reverb": room(8, 20)}),
     bass=("Basse sèche, médiums bas, peu d'aigus.", 58,
           bass_rig(42, 82, 64, 55, 40, compressor=(58, 62), speaker="AMP_SV410", high="5 kHz")))

song("Radiohead", "Creep",
     guitar=("Refrain : distorsion violente. Coupez le module efx pour les couplets clairs.", 50,
             {"gate": gate(45, 40), "efx": fx("Eat Dist", Volume=55, Distortion=70, Filter=55),
              "amp": amp("Class A30", 45, 65, 55, treble=55, cut=45), "cab": cab("A212", high="8 kHz"), "reverb": room(15, 35)}),
     bass=("Basse ronde et stable.", 57, bass_rig(44, 80, 62, 50, 45, high="5 kHz")))

song("Arctic Monkeys", "Do I Wanna Know?",
     guitar=("Crunch grave et épais, réverbération courte. Guitare baritone ou accordage plus bas dans l'original.", 55,
             {"gate": gate(38, 45), "efx": fx("Blues Drive", Level=45, Gain=55, Tone=40),
              "amp": amp("Class A30", 48, 65, 60, treble=45, cut=55), "cab": cab("A212", low="60 Hz", high="7 kHz"),
              "reverb": spring(18, 30)}),
     bass=("Basse pleine avec un peu de grain.", 55,
           bass_rig(52, 80, 65, 52, 45, drive=fx("Dist One", Level=50, Drive=20, Tone=40), high="5 kHz")))

song("The Police", "Message in a Bottle",
     guitar=("Clair avec flanger ou chorus, attaque nette.", 55,
             {"comp": comp(55, 50), "amp": amp("Jazz Clean", 50, 62, 42, 62, 62), "cab": cab("JZ120", low="100 Hz"),
              "mod": fx("Flanger", Rate=20, Width=45, Level=50, Feedback=35), "reverb": room(14, 30)}),
     bass=("Basse nette et ronde.", 57, bass_rig(42, 80, 60, 52, 55, speaker="AMP_SV410")))


def main():
    OUT.write_text(json.dumps({"format": "studiotab-presets", "version": 1, "presets": SONGS}, ensure_ascii=False, indent=1) + "\n",
                   encoding="utf-8")
    print(f"{len(SONGS)} presets, {len({p['morceau'] for p in SONGS})} morceaux")


if __name__ == "__main__":
    main()
