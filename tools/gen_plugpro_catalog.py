#!/usr/bin/env python3
"""Génère engine/.../plugpro/PlugProCatalog.kt à partir des sources de Mightier Amp.

Usage : python3 tools/gen_plugpro_catalog.py <chemin vers mightier_amp> <fichier .kt de sortie>

Mightier Amp (c) 2020-2021 Dian Iliev (Tuntorius), licence MIT.
Le catalogue généré (noms d'effets, numéros de CC, positions dans le preset, valeurs par défaut)
dérive de ces sources ; l'attribution complète est dans le README de Studio Tab.
"""
import math
import re
import sys

root, out_path = sys.argv[1], sys.argv[2]
dev = root + "/lib/bluetooth/devices"


def read(p):
    return open(f"{dev}/{p}", encoding="utf-8").read()


consts = read("NuxConstants.dart")


def const_table(cls):
    m = re.search(r"class %s\b.*?\n}\n" % cls, consts, re.S)
    body = m.group(0)
    return {k: int(v) for k, v in re.findall(r"static const (\w+) = (\d+);", body)}


PAYLOAD = const_table("PresetDataIndexPlugPro")
CC = const_table("MidiCCValuesPro")


def match_brace(s, start, open_c="{", close_c="}"):
    depth = 0
    for i in range(start, len(s)):
        if s[i] == open_c:
            depth += 1
        elif s[i] == close_c:
            depth -= 1
            if depth == 0:
                return i
    raise ValueError("accolade non fermée")


def parse_classes(text):
    classes = {}
    for m in re.finditer(r"(?:abstract )?class (\w+) extends (\w+) \{", text):
        end = match_brace(text, m.end() - 1)
        classes[m.group(1)] = (m.group(2), text[m.end():end])
    return classes


def num(expr):
    expr = expr.strip()
    return float(expr)


def parse_params(body):
    m = re.search(r"List<Parameter> parameters = \[", body)
    if not m:
        return None
    start = m.end() - 1
    end = match_brace(body, start, "[", "]")
    lst = body[start:end]
    params = []
    for pm in re.finditer(r"Parameter\(", lst):
        pend = match_brace(lst, pm.end() - 1, "(", ")")
        p = lst[pm.end():pend]
        g = lambda key: re.search(key + r":\s*([^,\n]+)", p).group(1).strip()
        name = re.search(r'name:\s*"([^"]*)"', p).group(1)
        fmt = g("formatter").split(".")[-1]
        pay = PAYLOAD[g("devicePresetIndex").split(".")[-1]]
        cc_name = g("midiCC").split(".")[-1]
        cc = CC.get(cc_name, -1)
        params.append((name, fmt, num(g("value")), pay, cc))
    return params


def wire(fmt, v):
    if fmt == "decibelMPPro":
        return math.floor((v + 12) / 24 * 100)
    if fmt == "decibelEQ":
        return math.floor((v + 15) / 30 * 100)
    if fmt == "lowFreqFormatter":
        return math.floor((v - 20) / 280 * 100)
    return int(round(v))


SWITCH = {
    "brightModePro": ("Bright", ["Off", "On"]),
    "boostModePro": ("Boost", ["Off", "On"]),
    "vibeModePro": ("Mode", ["Chorus", "Vibrato"]),
    "scfMode": ("Mode", ["Chorus", "P.M.", "Flanger"]),
    "touchWahFormatterLiteMk2": ("Type", ["Cry", "VX", "Full", "Talk"]),
    "touchWahDirectionFormatterPro": ("Sens", ["Bas", "Haut"]),
}
KIND = {
    "percentageMPPro": "PERCENT", "percentage": "PERCENT",
    "decibelMPPro": "DB12", "decibelEQ": "DB15",
    "lowFreqFormatter": "LOWFREQ", "highFreqFormatter": "HIGHFREQ",
    "tempoPro": "TEMPO", "tempoProAnalog": "TEMPO_ANALOG", "tempoProTapeEcho": "TEMPO_TAPE", "tempoProMod": "TEMPO_MOD",
}


def kt(s):
    return '"' + s.replace("\\", "\\\\").replace('"', '\\"') + '"'


def effects_from(files, list_re_names):
    classes = {}
    for f in files:
        classes.update(parse_classes(read(f)))
    return classes


files = {
    "plug_pro/Amps.dart": None, "plug_pro/Cabinet.dart": None, "plug_pro/Compressor.dart": None,
    "plug_pro/Delay.dart": None, "plug_pro/EFX.dart": None, "plug_pro/EQ.dart": None,
    "plug_pro/Modulation.dart": None, "plug_pro/Reverb.dart": None, "NoiseGate.dart": None,
}
classes = {}
for f in files:
    classes.update(parse_classes(read("effects/" + f)))


def resolve(cname):
    """(nom, nuxIndex, catégorie, séparateur, params, defaultCab)"""
    parent, body = classes[cname]
    name = re.search(r'(?:final name|final cabName) = "([^"]*)"', body)
    nux = re.search(r"int get nuxIndex => (\w+);", body)
    cab_idx = re.search(r"static int get cabIndex => (\d+);", body)
    if nux and nux.group(1).isdigit():
        nux = int(nux.group(1))
    elif cab_idx:
        nux = int(cab_idx.group(1))
    else:
        raise ValueError(cname + ": nuxIndex introuvable")
    cat = re.search(r'String (?:get )?category (?:=|=>) "([^"]*)"', body)
    sep = bool(re.search(r"isSeparator (?:=|=>) true", body))
    params = parse_params(body)
    p = parent
    while params is None and p in classes:
        params = parse_params(classes[p][1])
        p = classes[p][0]
    dcab = re.search(r"int get defaultCab => (\w+)\.cabIndex;", body)
    return name.group(1) if name else None, nux, cat.group(1) if cat else None, sep, params, dcab.group(1) if dcab else None


pro = read("presets/PlugProPreset.dart")


def list_classes(list_name):
    m = re.search(r"%s\.addAll\(\[(.*?)\]\);" % list_name, pro, re.S)
    return [c.strip().rstrip("()") for c in re.findall(r"(\w+)\(\)", m.group(1))]


MODULES = [
    # clé, titre, FXID (position de l'en-tête), liste de classes
    ("gate", "Noise Gate", 5, ["NoiseGatePro"]),
    ("comp", "Compresseur", 1, list_classes("_compressorList")),
    ("efx", "Distorsion / EFX", 2, list_classes("efxList")),
    ("amp", "Ampli", 3, list_classes("amplifierList")),
    ("cab", "Baffle / IR", 9, list_classes("cabinetList")),
    ("eq", "Égaliseur", 4, list_classes("eqList")),
    ("mod", "Modulation", 6, list_classes("modulationList")),
    ("delay", "Delay", 7, list_classes("delayList")),
    ("reverb", "Reverb", 8, list_classes("_reverbList")),
]
# "UserCab" n'a pas de constructeur sans argument dans la liste statique : on les ajoute ensuite.
MODULES = [(k, t, f, [c for c in cl if c != "UserCab"]) for k, t, f, cl in MODULES]

amp_cab = {}
lines = []
w = lines.append
w("// FICHIER GÉNÉRÉ par tools/gen_plugpro_catalog.py : ne pas modifier à la main.")
w("//")
w("// Catalogue des effets du NUX Mighty Plug Pro (noms, numéros de CC, positions dans le preset,")
w("// valeurs par défaut). Dérivé du projet Mightier Amp, (c) 2020-2021 Dian Iliev (Tuntorius),")
w("// licence MIT : https://github.com/tuntorius/mightier_amp")
w("package com.studiotab.engine.plugpro")
w("")
w("/** Façon d'afficher et de convertir la valeur brute (0..100 sur le fil) d'un réglage. */")
w("enum class ParamKind {")
w("    PERCENT, DB12, DB15, LOWFREQ, HIGHFREQ, SWITCH,")
w("")
w("    /** Temps de delay : la valeur 0..100 se convertit en durée par une table propre à chaque delay. */")
w("    TEMPO, TEMPO_ANALOG, TEMPO_TAPE, TEMPO_MOD,")
w("}")
w("")
w("class ParamDef(")
w("    val name: String,")
w("    /** Position de la valeur dans le bloc de données d'un preset. */")
w("    val payloadIndex: Int,")
w("    /** Numéro de CC MIDI pour le réglage en direct, ou -1 s'il n'existe pas. */")
w("    val cc: Int,")
w("    val kind: ParamKind,")
w("    /** Valeur par défaut, en valeur brute du fil. */")
w("    val default: Int,")
w("    val switchLabels: List<String> = emptyList(),")
w(")")
w("")
w("class EffectDef(")
w("    val name: String,")
w("    /** Numéro de l'effet dans son module (valeur de l'en-tête). */")
w("    val index: Int,")
w("    val category: String?,")
w("    val params: List<ParamDef>,")
w("    /** Pour un ampli : numéro du baffle associé par défaut, ou -1. */")
w("    val defaultCab: Int = -1,")
w(")")
w("")
w("class ModuleDef(")
w("    val key: String,")
w("    val title: String,")
w("    /** Position de l'en-tête dans le preset ET numéro de CC de sélection/activation. */")
w("    val head: Int,")
w("    val effects: List<EffectDef>,")
w(")")
w("")
w("object PlugProCatalog {")

cab_index_by_class = {}
for key, title, fx, cl in MODULES:
    if key == "cab":
        for c in cl:
            cab_index_by_class[c] = resolve(c)[1]

w("    val modules: List<ModuleDef> = listOf(")
for key, title, fx, cl in MODULES:
    w(f"        ModuleDef({kt(key)}, {kt(title)}, {fx}, listOf(")
    for c in cl:
        name, nux, cat, sep, params, dcab = resolve(c)
        if name is None:
            raise ValueError(c)
        w(f"            EffectDef({kt(name)}, {nux}, {kt(cat) if cat else 'null'}, listOf(")
        for pn, fmt, val, pay, cc in params:
            if fmt in SWITCH:
                title_, labels = SWITCH[fmt]
                w(f"                ParamDef({kt(pn)}, {pay}, {cc}, ParamKind.SWITCH, {wire(fmt, val)}, listOf({', '.join(kt(x) for x in labels)})),")
            else:
                w(f"                ParamDef({kt(pn)}, {pay}, {cc}, ParamKind.{KIND[fmt]}, {wire(fmt, val)}),")
        dc = cab_index_by_class.get(dcab, -1) if dcab else -1
        w(f"            ), {dc}),")
    if key == "cab":
        # 20 emplacements d'IR utilisateur, numérotés à partir de 35 (customIRStart + 1).
        ref = resolve(cl[0])[4]
        for n in range(20):
            w(f"            EffectDef({kt('IR perso %d' % (n + 1))}, {35 + n}, {kt('IR perso') if n == 0 else 'null'}, listOf(")
            for pn, fmt, val, pay, cc in ref:
                w(f"                ParamDef({kt(pn)}, {pay}, {cc}, ParamKind.{KIND[fmt]}, {wire(fmt, val)}),")
            w("            ), -1),")
    w("        )),")
w("    )")
w("}")
open(out_path, "w", encoding="utf-8").write("\n".join(lines) + "\n")
print("ok", sum(len(m[3]) for m in MODULES), "effets")
