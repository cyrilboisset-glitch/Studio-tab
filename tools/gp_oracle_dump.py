#!/usr/bin/env python3
"""Relit un fichier Guitar Pro avec PyGuitarPro (bibliothèque indépendante) et l'écrit au format texte des
fichiers `engine/src/test/resources/gp/*.oracle.txt`, que les tests comparent à notre propre lecteur.

(PyGuitarPro note -1 « pas de reprise » ; notre modèle note 0.)

Usage : python3 tools/gp_oracle_dump.py fichier.gp5 > fichier.gp5.oracle.txt   (pip install pyguitarpro)
"""
import sys
import guitarpro as gp
from guitarpro import models as m

KIND = {m.NoteType.normal: "n", m.NoteType.tie: "t", m.NoteType.dead: "x"}

s = gp.parse(sys.argv[1])
print("SONG", s.title, s.artist, s.tempo, sep="\t")
for h in s.measureHeaders:
    print("M", h.number, h.timeSignature.numerator, h.timeSignature.denominator.value, int(bool(h.isRepeatOpen)),
          max(0, h.repeatClose), h.repeatAlternative, h.length, h.marker.title if h.marker else "", sep="\t")
for ti, t in enumerate(s.tracks):
    print("T", ti, t.name, int(bool(t.isPercussionTrack)), ",".join(str(x.value) for x in t.strings), sep="\t")
    for vi in range(2):
        for mi, me in enumerate(t.measures):
            for b in me.voices[vi].beats:
                if b.status == m.BeatStatus.empty:
                    continue
                tmp = ""
                mt = b.effect.mixTableChange
                if mt is not None and mt.tempo is not None:
                    tmp = mt.tempo.value
                rest = int(b.status != m.BeatStatus.normal or not b.notes)
                notes = ";".join(f"{n.string}:{n.value}:{KIND.get(n.type, 'n')}:{int(bool(n.effect.ghostNote))}" for n in b.notes)
                print("B", ti, vi, mi, b.start - me.header.start, b.duration.time, rest, tmp, notes, sep="\t")
