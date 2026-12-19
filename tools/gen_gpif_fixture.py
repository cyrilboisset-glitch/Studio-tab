#!/usr/bin/env python3
"""Produit `sample7.gp` (archive Guitar Pro 7/8 écrite à la main, d'après la structure GPIF documentée par d'autres lecteurs libres)
et `sample7.gp.expected.txt` (ce que le lecteur doit en tirer, au format des fichiers `.oracle.txt`).

ATTENTION : ce n'est PAS un fichier produit par Guitar Pro. Il vérifie que le lecteur applique bien la structure décrite ici ;
il ne prouve pas que tous les fichiers de Guitar Pro 7/8 se lisent. Un vrai fichier .gp reste à essayer.

Usage : python3 tools/gen_gpif_fixture.py engine/src/test/resources/gp
"""
import os
import sys
import zipfile

OUT = sys.argv[1]
os.makedirs(OUT, exist_ok=True)

VALUES = {"Whole": 3840, "Half": 1920, "Quarter": 960, "Eighth": 480, "16th": 240, "32nd": 120}
# rythmes : (valeur, points, triolet (num, den) ou None)
RHYTHMS = [
    ("Quarter", 0, None),   # 0 : 960
    ("Eighth", 0, None),    # 1 : 480
    ("Half", 0, None),      # 2 : 1920
    ("Whole", 0, None),     # 3 : 3840
    ("Quarter", 1, None),   # 4 : 1440
    ("Eighth", 0, (3, 2)),  # 5 : 320
]

def ticks(r):
    value, dots, tup = RHYTHMS[r]
    t = VALUES[value] * (2 - 0.5 ** dots)
    if tup:
        t = t * tup[1] / tup[0]
    return round(t)

# Un temps : (rythme, [(corde GPIF 0 = grave, case, drapeaux)], note d'agrément ?). Drapeaux : t liée, x étouffée, g fantôme.
GUITAR_TUNING = [40, 45, 50, 55, 59, 64]
BASS_TUNING = [28, 33, 38, 43]
Q = 0
GUITAR = [  # voix 1 puis voix 2 ; chacune = une liste de mesures
    [
        [(0, [(0, 3, ""), (2, 5, ""), (3, 5, "")], False), (1, [(1, 0, "")], False), (1, [(1, 0, "x")], False), (2, [(4, 1, "g")], False)],
        [(5, [(5, 12, "")], False), (5, [(5, 14, "")], False), (5, [(5, 15, "")], False), (4, [(3, 7, "")], False),
         (0, [(0, 0, "")], True), (1, [], False), (0, [(2, 2, "")], False)],
        [(0, [(1, 2, "")], False), (0, [(1, 2, "t")], False), (0, [], False)],
        [(3, [(0, 0, ""), (5, 3, "")], False)],
    ],
    [
        [(0, [(0, 7, "")], False), (0, [], False), (0, [], False), (0, [], False)],
        [], [], [],
    ],
]
BASS = [
    [
        [(0, [(0, 0, "")], False)] * 4,
        [(2, [(1, 2, "")], False), (2, [(2, 2, "")], False)],
        [(0, [(3, 5, "")], False)] * 3,
        [(3, [(0, 3, "")], False)],
    ],
]
# mesures : (num, den, (début de reprise, fin de reprise, nombre), fins alternées, section)
MEASURES = [
    (4, 4, (True, False, 0), [], "Intro"),
    (4, 4, (False, True, 2), [], None),
    (3, 4, (False, False, 0), [1, 2], None),
    (4, 4, (False, False, 0), [], "Fin"),
]
TEMPOS = [(0, 0.0, 120, 2), (1, 0.5, 90, 2)]  # (mesure, position dans la mesure, valeur, référence)
TRACKS = [("Guitare", GUITAR_TUNING, GUITAR), ("Piano", None, None), ("Basse", BASS_TUNING, BASS)]

notes_xml, beats_xml, voices_xml, bars_xml = [], [], [], []
counter = {"note": 0, "beat": 0, "voice": 0, "bar": 0}

def next_id(kind):
    counter[kind] += 1
    return counter[kind] - 1

def emit_voice(string_count, beats):
    """Écrit un voix ; renvoie (id, temps attendus : (tick, durée, [(corde modèle, case, genre, fantôme)]))."""
    beat_ids, expected, tick = [], [], 0
    for rhythm, notes, grace in beats:
        note_ids, exp = [], []
        for string, fret, flags in notes:
            nid = next_id("note")
            props = f'<Property name="String"><String>{string}</String></Property><Property name="Fret"><Fret>{fret}</Fret></Property>'
            if "x" in flags:
                props += '<Property name="Muted"><Enable/></Property>'
            extra = ('<Tie origin="false" destination="true"/>' if "t" in flags else "") + ("<AntiAccent>Normal</AntiAccent>" if "g" in flags else "")
            notes_xml.append(f'<Note id="{nid}">{extra}<Properties>{props}</Properties></Note>')
            note_ids.append(nid)
            kind = "x" if "x" in flags else ("t" if "t" in flags else "n")
            exp.append((string_count - string, fret, kind, 1 if "g" in flags else 0))
        bid = next_id("beat")
        notes_part = f"<Notes>{' '.join(map(str, note_ids))}</Notes>" if note_ids else ""
        grace_part = "<GraceNotes>BeforeBeat</GraceNotes>" if grace else ""
        beats_xml.append(f'<Beat id="{bid}">{grace_part}<Rhythm ref="{rhythm}"/>{notes_part}</Beat>')
        beat_ids.append(bid)
        if not grace:
            expected.append((tick, ticks(rhythm), sorted(exp)))
            tick += ticks(rhythm)
    vid = next_id("voice")
    voices_xml.append(f'<Voice id="{vid}"><Beats>{" ".join(map(str, beat_ids))}</Beats></Voice>')
    return vid, expected

bar_ids = [[] for _ in MEASURES]
track_xml = []
expected = []  # par piste gardée : nom, accordage modèle, {(voix, mesure): temps}
for index, (name, tuning, voices) in enumerate(TRACKS):
    if tuning is None:
        track_xml.append(f'<Track id="{index}"><Name>{name}</Name><Properties></Properties></Track>')
    else:
        pitches = " ".join(map(str, tuning))
        track_xml.append(f'<Track id="{index}"><Name>{name}</Name><Properties><Property name="Tuning"><Pitches>{pitches}</Pitches></Property></Properties></Track>')
        expected.append({"name": name, "tuning": list(reversed(tuning)), "beats": {}, "voices": len(voices)})
    for m in range(len(MEASURES)):
        slots = [-1, -1]
        if tuning is not None:
            for v in range(len(voices)):
                beats = voices[v][m]
                if beats:
                    vid, exp = emit_voice(len(tuning), beats)
                    slots[v] = vid
                    expected[-1]["beats"][(v, m)] = exp
        bid = next_id("bar")
        bars_xml.append(f'<Bar id="{bid}"><Clef>G2</Clef><Voices>{slots[0]} {slots[1]} -1 -1</Voices></Bar>')
        bar_ids[m].append(bid)

master_bars = []
for m, (num, den, (start, end, count), alternatives, section) in enumerate(MEASURES):
    parts = [f"<Time>{num}/{den}</Time>"]
    if start or end:
        parts.append(f'<Repeat start="{str(start).lower()}" end="{str(end).lower()}" count="{count}"/>')
    if alternatives:
        parts.append(f"<AlternateEndings>{' '.join(map(str, alternatives))}</AlternateEndings>")
    if section:
        parts.append(f"<Section><Letter>A</Letter><Text>{section}</Text></Section>")
    parts.append(f"<Bars>{' '.join(map(str, bar_ids[m]))}</Bars>")
    master_bars.append("<MasterBar>" + "".join(parts) + "</MasterBar>")

automations = "".join(
    f"<Automation><Type>Tempo</Type><Linear>false</Linear><Bar>{b}</Bar><Position>{p}</Position><Visible>true</Visible><Value>{v} {r}</Value></Automation>"
    for b, p, v, r in TEMPOS)
rhythms = "".join(
    f'<Rhythm id="{i}"><NoteValue>{value}</NoteValue>' + (f'<AugmentationDot count="{d}"/>' if d else "")
    + (f'<PrimaryTuplet num="{t[0]}" den="{t[1]}"/>' if t else "") + "</Rhythm>"
    for i, (value, d, t) in enumerate(RHYTHMS))
gpif = (
    '<?xml version="1.0" encoding="utf-8"?><GPIF><GPVersion>7.5.0</GPVersion>'
    "<Score><Title><![CDATA[Essai é]]></Title><Artist><![CDATA[Artiste]]></Artist><Album><![CDATA[Album]]></Album></Score>"
    f"<MasterTrack><Tracks>0 1 2</Tracks><Automations>{automations}</Automations></MasterTrack>"
    f'<Tracks>{"".join(track_xml)}</Tracks><MasterBars>{"".join(master_bars)}</MasterBars>'
    f'<Bars>{"".join(bars_xml)}</Bars><Voices>{"".join(voices_xml)}</Voices><Beats>{"".join(beats_xml)}</Beats>'
    f'<Notes>{"".join(notes_xml)}</Notes><Rhythms>{rhythms}</Rhythms></GPIF>'
)
with zipfile.ZipFile(os.path.join(OUT, "sample7.gp"), "w", zipfile.ZIP_DEFLATED) as z:
    z.writestr("Content/score.gpif", gpif.encode("utf-8"))
    z.writestr("Content/BinaryStylesheet", b"\x00")

# ---- ce que le lecteur doit rendre ------------------------------------------------------------------------------
lines = ["SONG\tEssai é\tArtiste\t120"]
for m, (num, den, (start, end, count), alternatives, section) in enumerate(MEASURES):
    mask = 0
    for k in alternatives:
        mask |= 1 << (k - 1)
    extra = max(1, min(99, count - 1)) if end else 0
    lines.append(f"M\t{m + 1}\t{num}\t{den}\t{1 if start else 0}\t{extra}\t{mask}\t{num * 3840 // den}\t{section or ''}")
for t, track in enumerate(expected):
    lines.append(f"T\t{t}\t{track['name']}\t0\t{','.join(map(str, track['tuning']))}")
for t, track in enumerate(expected):
    voice_count = 2 if track["voices"] > 1 else 1
    for v in range(voice_count):
        for m, (num, den, _, _, _) in enumerate(MEASURES):
            beats = track["beats"].get((v, m))
            if beats is None:
                beats = [(0, num * 3840 // den, [])] if v == 0 else []   # une mesure sans voix devient un silence entier
            pending = [(p, val) for (b, p, val, r) in TEMPOS if b == m and not (m == 0 and p == 0.0)]
            measure_len = num * 3840 // den
            for tick, duration, notes in beats:
                tempo = ""
                due = [x for x in pending if tick >= int(x[0] * measure_len) - 1]
                if due and v == 0:
                    tempo = str(due[0][1])
                    pending.remove(due[0])
                text = ";".join(f"{s}:{f}:{k}:{g}" for s, f, k, g in notes)
                lines.append(f"B\t{t}\t{v}\t{m}\t{tick}\t{duration}\t{0 if notes else 1}\t{tempo}\t{text}")
open(os.path.join(OUT, "sample7.gp.expected.txt"), "w").write("\n".join(lines) + "\n")
print("ok", len(lines), "lignes")
