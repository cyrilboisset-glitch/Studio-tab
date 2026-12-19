#!/usr/bin/env python3
"""Génère la partie « catalogue » de docs/presets-json.md à partir de PlugProCatalog.kt.

Usage : python3 tools/gen_presets_doc.py   (depuis la racine du dépôt)
"""
import math
import re

CATALOG = "engine/src/main/kotlin/com/studiotab/engine/plugpro/PlugProCatalog.kt"
DOC = "docs/presets-json.md"

# Tables de durée de delay de PlugProValues (secondes aux positions 0, 25, 50, 75, 100).
TABLES = {
    "TEMPO": [.07972789115646259, .16124716553287982, .5031292517006802, .7398412698412699, .9902292],
    "TEMPO_ANALOG": [0.0402708333333333, 0.1602916666666667, 0.2803125, 0.3307291666666667, 0.4007708333333333],
    "TEMPO_TAPE": [0.0533125, 0.1883125, 0.3980416666666667, 0.4881458333333333, 0.5459375],
    "TEMPO_MOD": [0.01825, 0.198292, 0.5982083, 1.0399583, 1.1918125],
}


def delay_ms(kind, wire):
    t = TABLES[kind]
    x = wire / 25.0
    lo = min(int(x), 3)
    frac = x - lo
    return (t[lo] * (1 - frac) + t[lo + 1] * frac) * 1000


def human(kind, wire, labels):
    if kind == "PERCENT":
        return str(wire)
    if kind == "SWITCH":
        return labels[wire] if wire < len(labels) else str(wire)
    if kind == "DB12":
        return "%+.1f dB" % (wire / 100 * 24 - 12)
    if kind == "DB15":
        return "%+.1f dB" % (wire / 100 * 30 - 15)
    if kind == "LOWFREQ":
        return "%d Hz" % round(wire / 100 * 280 + 20)
    if kind == "HIGHFREQ":
        return "%.1f kHz" % (10 ** (math.log10(5000) + (math.log10(20000) - math.log10(5000)) * wire / 100) / 1000)
    return "%d ms" % round(delay_ms(kind, wire))


def kind_range(kind, labels):
    fixed = {
        "PERCENT": "0 à 100",
        "DB12": "−12 à +12 dB",
        "DB15": "−15 à +15 dB",
        "LOWFREQ": "20 à 300 Hz",
        "HIGHFREQ": "5 à 20 kHz",
        "SWITCH": " / ".join(labels),
    }
    if kind in fixed:
        return fixed[kind]
    return "durée de %d à %d ms" % (round(delay_ms(kind, 0)), round(delay_ms(kind, 100)))


def main():
    out = []
    eff = None
    params = []

    def flush():
        nonlocal eff, params
        if eff:
            ps = ", ".join("%s (%s ; défaut %s)" % (n, kind_range(k, lb), human(k, d, lb)) for n, k, d, lb in params)
            cat = " — " + eff[1] if eff[1] else ""
            out.append("- **%s**%s : %s" % (eff[0], cat, ps))
        eff = None
        params = []

    for line in open(CATALOG, encoding="utf-8").read().split("\n"):
        m = re.match(r'\s+ModuleDef\("(\w+)", "([^"]+)"', line)
        if m:
            flush()
            out.append("\n### `%s` — %s\n" % (m.group(1), m.group(2)))
            continue
        m = re.match(r'\s+EffectDef\("([^"]+)", (\d+), (null|"[^"]*")', line)
        if m:
            flush()
            eff = (m.group(1), None if m.group(3) == "null" else m.group(3).strip('"'))
            continue
        m = re.match(r'\s+ParamDef\("([^"]+)", \d+, -?\d+, ParamKind\.(\w+), (\d+)(?:, listOf\(([^)]*)\))?', line)
        if m:
            labels = re.findall(r'"([^"]*)"', m.group(4) or "")
            params.append((m.group(1), m.group(2), int(m.group(3)), labels))
    flush()
    text = "\n".join(out) + "\n"
    text = re.sub(
        r"(- \*\*IR perso \d+\*\*[^\n]*\n)+",
        "- **IR perso 1 … IR perso 20** : mêmes réglages que les autres baffles (Level, Low Cut, High Cut).\n",
        text,
    )
    doc = open(DOC, encoding="utf-8").read()
    head = doc.split("## Catalogue")[0]
    intro = (
        "## Catalogue\n\nModules : `gate`, `comp`, `efx`, `amp`, `cab`, `eq`, `mod`, `delay`, `reverb`. "
        "Pour chaque effet : ses réglages, leur plage et leur valeur par défaut. "
        "Un entier de 0 à 100 est toujours accepté ; l'unité (dB, Hz, ms) est une écriture plus lisible.\n"
    )
    open(DOC, "w", encoding="utf-8").write(head + intro + text)


main()
