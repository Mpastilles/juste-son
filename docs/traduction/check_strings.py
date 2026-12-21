#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-or-later
"""Valide un fichier res/values-XX/strings.xml contre la source anglaise (res/values/strings.xml).

Usage : python3 -I check_strings.py <res_dir> <dossier-qualificatif> <code-pluriel> [fichier, défaut strings.xml]
  ex.  : python3 -I docs/traduction/check_strings.py app/src/main/res pt-rPT pt-PT strings_engine.xml
  (le code pluriel est l’étiquette de la langue : pt-PT, zh, id… ; voir PLURALS ci-dessous)
Sortie : liste des ERREURS (bloquantes) et AVERTISSEMENTS ; code 1 s'il reste une erreur.
"""
import re
import sys
import xml.etree.ElementTree as ET

# Catégories de pluriel CLDR (entiers et décimaux), par langue. Il faut exactement celles-ci.
PLURALS = {
    "en": {"one", "other"}, "fr": {"one", "many", "other"},
    "bg": {"one", "other"}, "cs": {"one", "few", "many", "other"}, "da": {"one", "other"},
    "de": {"one", "other"}, "el": {"one", "other"}, "es": {"one", "many", "other"},
    "et": {"one", "other"}, "fi": {"one", "other"}, "ga": {"one", "two", "few", "many", "other"},
    "hr": {"one", "few", "other"}, "hu": {"one", "other"}, "it": {"one", "many", "other"},
    "lt": {"one", "few", "many", "other"}, "lv": {"zero", "one", "other"},
    "mt": {"one", "two", "few", "many", "other"}, "nl": {"one", "other"},
    "pl": {"one", "few", "many", "other"}, "pt": {"one", "many", "other"}, "pt-PT": {"one", "many", "other"},
    "ro": {"one", "few", "other"}, "sk": {"one", "few", "many", "other"},
    "sl": {"one", "two", "few", "other"}, "sv": {"one", "other"},
    "zh": {"other"}, "hi": {"one", "other"}, "ar": {"zero", "one", "two", "few", "many", "other"},
    "bn": {"one", "other"}, "ru": {"one", "few", "many", "other"}, "id": {"other"},
    "ur": {"one", "other"}, "ja": {"other"}, "mr": {"one", "other"}, "vi": {"other"},
    "te": {"one", "other"}, "tr": {"one", "other"}, "ta": {"one", "other"},
}

FMT = re.compile(r"%(?:\d+\$)?[-+ 0#,(]*\d*(?:\.\d+)?[sdfx%]")


def raw_entries(path):
    """name -> texte brut (entre les balises), lu sans interpréter les échappements Android."""
    text = open(path, encoding="utf-8").read()
    out = {}
    for m in re.finditer(r'<string name="([^"]+)"[^>]*>(.*?)</string>', text, re.S):
        out[("s", m.group(1))] = m.group(2)
    for m in re.finditer(r'<plurals name="([^"]+)">(.*?)</plurals>', text, re.S):
        for it in re.finditer(r'<item quantity="([^"]+)">(.*?)</item>', m.group(2), re.S):
            out[("p", m.group(1), it.group(1))] = it.group(2)
    return text, out


def order(path):
    return re.findall(r'<(?:string|plurals) name="([^"]+)"', open(path, encoding="utf-8").read())


def fmts(s):
    return sorted(f for f in FMT.findall(s))


def main():
    res, folder, plural_code = sys.argv[1], sys.argv[2], sys.argv[3]
    name = sys.argv[4] if len(sys.argv) > 4 else "strings.xml"
    src_path = f"{res}/values/{name}"
    dst_path = f"{res}/values-{folder}/{name}"
    errors, warns = [], []
    try:
        ET.parse(dst_path)
    except ET.ParseError as e:
        print(f"ERREUR XML mal formé : {e}")
        return 1
    _, src = raw_entries(src_path)
    dst_text, dst = raw_entries(dst_path)

    src_names, dst_names = order(src_path), order(dst_path)
    missing = [n for n in src_names if n not in dst_names]
    extra = [n for n in dst_names if n not in src_names]
    if missing:
        errors.append(f"clés manquantes ({len(missing)}) : {', '.join(missing[:40])}")
    if extra:
        errors.append(f"clés en trop : {', '.join(extra)}")
    if len(set(dst_names)) != len(dst_names):
        errors.append("clés en double : " + ", ".join(sorted({n for n in dst_names if dst_names.count(n) > 1})))
    if not missing and not extra and src_names != dst_names:
        warns.append("ordre des clés différent de la source")

    expected_q = PLURALS[plural_code]
    plural_names = {k[1] for k in src if k[0] == "p"}
    for name in plural_names:
        got = {k[2] for k in dst if k[0] == "p" and k[1] == name}
        if got and got != expected_q:
            errors.append(f"pluriel {name} : quantités {sorted(got)}, attendues {sorted(expected_q)}")
        ref = fmts(src[("p", name, "other")])
        for q in got:
            f = fmts(dst[("p", name, q)])
            # Une forme singulière peut omettre le nombre (« un fichier ») sauf s'il y a d'autres paramètres.
            if f != ref and not (q in ("one", "zero", "two") and [x for x in ref if x != "%1$d"] == f):
                errors.append(f"pluriel {name}[{q}] : paramètres {f} au lieu de {ref}")

    for key, s in dst.items():
        label = key[1] if key[0] == "s" else f"{key[1]}[{key[2]}]"
        if key[0] == "s":
            if key not in src:
                continue
            if fmts(s) != fmts(src[key]):
                errors.append(f"{label} : paramètres {fmts(s)} au lieu de {fmts(src[key])}")
            if s.count("\\n") != src[key].count("\\n"):
                warns.append(f"{label} : {s.count(chr(92) + 'n')} retours à la ligne \\n au lieu de {src[key].count(chr(92) + 'n')}")
        if not s.strip():
            errors.append(f"{label} : vide")
        quoted = len(s) >= 2 and s[0] == '"' and s[-1] == '"'
        body = s[1:-1] if quoted else s
        if re.search(r"(?<!\\)'", body) and not quoted:
            errors.append(f"{label} : apostrophe ' non échappée (écrire \\' ou utiliser ’)")
        if re.search(r'(?<!\\)"', body):
            errors.append(f"{label} : guillemet \" non échappé (écrire \\\" ou utiliser des guillemets typographiques)")
        if re.match(r"\s*[@?]", s):
            errors.append(f"{label} : commence par @ ou ? (échapper avec \\)")
        if "Juste son" in src.get(key if key[0] == "s" else ("p", key[1], "other"), "") and "Juste son" not in s:
            warns.append(f"{label} : le nom « Juste son » a disparu (il ne se traduit pas)")
        if key[0] == "s" and key in src and s == src[key] and len(s) > 12:
            warns.append(f"{label} : identique à l'anglais (à confirmer)")

    for e in errors:
        print("ERREUR", e)
    for w in warns:
        print("AVERTISSEMENT", w)
    n = len([k for k in dst if k[0] == "s"])
    print(f"--- {dst_path} : {n} chaînes, {len(plural_names)} pluriels ; {len(errors)} erreur(s), {len(warns)} avertissement(s)")
    return 1 if errors else 0


if __name__ == "__main__":
    sys.exit(main())
