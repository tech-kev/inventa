#!/usr/bin/env python3
"""Generate the location icons for web and app from one catalog.

The SVG files in server/inventa/assets/icons are the source (the server prints them on
labels). To add an icon: put the SVG there, add a line to CATALOG, run this script.

    python scripts/gen_icons.py          # write the generated files
    python scripts/gen_icons.py --check  # exit 1 if they are out of date

Keys are stored in the database (location_types.icon): never rename or remove one.
"""

from __future__ import annotations

import json
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SVG_DIR = ROOT / "server/inventa/assets/icons"
WEB = ROOT / "web/src/lib/locationIcons.gen.ts"
ANDROID = ROOT / "android/app/src/main/java/de/techkev/inventa/ui/components/LocationIcons.kt"

# group → (key = SVG file name, label, extra search words)
CATALOG: list[tuple[str, list[tuple[str, str, str]]]] = [
    ("Räume", [
        ("door-open", "Raum", "Zimmer Tür"),
        ("hallway", "Flur", "Diele Gang Eingang"),
        ("sofa", "Wohnzimmer", "Sofa Couch"),
        ("bed-double", "Schlafzimmer", "Bett Doppelbett"),
        ("cooking-pot", "Küche", "Topf Kochen"),
        ("utensils", "Esszimmer", "Besteck Essen"),
        ("bath", "Bad", "Badezimmer Badewanne"),
        ("toilet", "WC", "Toilette Gäste-WC"),
        ("baby", "Kinderzimmer", "Baby Kind"),
        ("lamp-desk", "Arbeitszimmer", "Büro Schreibtischlampe"),
        ("door-stairwell", "Keller", "Treppe Treppenhaus"),
        ("attic", "Dachboden", "Speicher Dach"),
        ("washing-machine", "Waschküche", "Waschmaschine Hauswirtschaftsraum"),
        ("server", "Technikraum", "Server Hausanschlussraum"),
        ("hammer", "Werkstatt", "Hammer Hobbyraum"),
        ("dumbbell", "Sportraum", "Fitness Hantel"),
        ("car", "Garage", "Auto Carport"),
        ("warehouse", "Lager", "Halle Abstellraum Schuppen"),
        ("flower-2", "Garten", "Blume Beet"),
        ("sun", "Balkon", "Terrasse Sonne"),
        ("home", "Haus", "Wohnung Zuhause"),
        ("building-2", "Gebäude", "Firma Mehrfamilienhaus"),
    ]),
    ("Möbel", [
        ("dining-table", "Tisch", "Esstisch Küchentisch"),
        ("coffee-table", "Couchtisch", "Wohnzimmertisch Beistelltisch"),
        ("desk", "Schreibtisch", "Büro Arbeitsplatz"),
        ("dresser", "Kommode", "Sideboard Schubladen"),
        ("nightstand", "Nachttisch", "Nachtkommode"),
        ("archive", "Schrank", "Archiv"),
        ("wardrobe", "Kleiderschrank", "Kleidung"),
        ("library", "Regal", "Bücherregal Bücher"),
        ("shelving-unit", "Lagerregal", "Kellerregal Schwerlastregal"),
        ("layers", "Regalfach", "Fach Ebene Boden"),
        ("inbox", "Schublade", "Ablage"),
        ("tv-stand", "TV-Möbel", "Fernseher Lowboard"),
        ("hanger", "Garderobe", "Kleiderbügel Jacken"),
        ("armchair", "Sessel", "Stuhl Sofa"),
        ("bed-single", "Bett", "Einzelbett Bettkasten"),
        ("refrigerator", "Kühlschrank", "Küche"),
        ("snowflake", "Gefrierschrank", "Gefriertruhe Tiefkühler"),
        ("vault", "Tresor", "Safe"),
    ]),
    ("Behälter", [
        ("package", "Box", "Paket Karton Kiste"),
        ("box", "Würfel", "Box Kiste"),
        ("boxes", "Kisten", "Kartons Stapel"),
        ("grid-2x2", "Fächer", "Setzkasten Sortierkasten"),
        ("shopping-basket", "Korb", "Einkaufskorb"),
        ("shopping-bag", "Tasche", "Beutel Tüte"),
        ("backpack", "Rucksack", ""),
        ("luggage", "Koffer", "Reise Gepäck"),
        ("briefcase", "Aktentasche", "Arbeit Büro"),
        ("toolbox", "Werkzeugkiste", "Werkzeugkasten"),
        ("folder", "Ordner", "Mappe Dokumente"),
        ("cylinder", "Tonne", "Dose Fass Eimer"),
        ("container", "Container", ""),
        ("mailbox", "Briefkasten", "Post"),
        ("square-dashed", "Freifläche", "Stellplatz Boden"),
    ]),
    ("Themen", [
        ("wrench", "Werkzeug", "Schraubenschlüssel"),
        ("drill", "Maschinen", "Bohrmaschine Akkuschrauber"),
        ("plug", "Elektro", "Strom Kabel Stecker"),
        ("monitor", "Computer", "Bildschirm PC"),
        ("gamepad-2", "Spiele", "Konsole Spielzimmer"),
        ("toy-brick", "Spielzeug", "Lego Bausteine"),
        ("book-open", "Bücher", "Lesen"),
        ("music", "Musik", "Instrumente"),
        ("shirt", "Kleidung", "Wäsche T-Shirt"),
        ("footprints", "Schuhe", "Schuhschrank"),
        ("spray-can", "Putzmittel", "Reinigung Farbe Spray"),
        ("paint-bucket", "Farben", "Malern Lack"),
        ("scissors", "Basteln", "Nähen Schere"),
        ("briefcase-medical", "Medizin", "Hausapotheke Erste Hilfe"),
        ("coffee", "Kaffee", "Tassen Geschirr"),
        ("wine", "Wein", "Weinkeller Getränke Gläser"),
        ("key-round", "Schlüssel", "Schlüsselkasten"),
        ("shovel", "Gartengeräte", "Schaufel Spaten"),
        ("bike", "Fahrrad", "Rad"),
        ("tent", "Camping", "Zelt Urlaub"),
        ("caravan", "Wohnwagen", "Wohnmobil"),
        ("truck", "Anhänger", "LKW Transporter"),
        ("paw-print", "Haustier", "Hund Katze"),
        ("tree-pine", "Weihnachten", "Deko Tannenbaum"),
        ("gift", "Geschenke", "Geburtstag"),
    ]),
]

SVG_NS = "{http://www.w3.org/2000/svg}"


def read_svg(key: str) -> list[tuple[str, dict[str, str]]]:
    root = ET.parse(SVG_DIR / f"{key}.svg").getroot()
    return [(el.tag.removeprefix(SVG_NS), dict(el.attrib)) for el in root]


def num(v: float) -> str:
    return f"{v:.3f}".rstrip("0").rstrip(".")


def to_path(tag: str, a: dict[str, str]) -> str:
    """SVG element as path data; Android vectors only know paths."""
    def f(k: str, default: float = 0) -> float:
        return float(a.get(k, default))

    if tag == "path":
        # A leading relative moveto is absolute on its own, but not once paths are joined.
        # Coordinates following it are relative linetos and have to stay relative.
        n = r"[\s,]*([-+]?(?:\d+\.?\d*|\.\d+))"
        return re.sub(rf"^m{n}{n}(?=[\s,]*([-+.\d])?)", lambda m: f"M{m[1]} {m[2]}" + ("l" if m[3] else ""), a["d"])
    if tag == "line":
        return f"M{num(f('x1'))} {num(f('y1'))}L{num(f('x2'))} {num(f('y2'))}"
    if tag in ("polyline", "polygon"):
        return "M" + a["points"] + ("z" if tag == "polygon" else "")
    if tag in ("circle", "ellipse"):
        rx, ry = (f("r"), f("r")) if tag == "circle" else (f("rx"), f("ry"))
        arc = f"a{num(rx)} {num(ry)} 0 1 0 "
        return f"M{num(f('cx') - rx)} {num(f('cy'))}{arc}{num(2 * rx)} 0{arc}{num(-2 * rx)} 0"
    if tag == "rect":
        x, y, w, h = f("x"), f("y"), f("width"), f("height")
        r = f("rx", f("ry"))
        if not r:
            return f"M{num(x)} {num(y)}h{num(w)}v{num(h)}h{num(-w)}z"
        c = f"a{num(r)} {num(r)} 0 0 1 "
        return (f"M{num(x + r)} {num(y)}h{num(w - 2 * r)}{c}{num(r)} {num(r)}v{num(h - 2 * r)}{c}{num(-r)} {num(r)}"
                f"h{num(2 * r - w)}{c}{num(-r)} {num(-r)}v{num(2 * r - h)}{c}{num(r)} {num(-r)}z")
    raise ValueError(f"unsupported SVG element <{tag}>")


def render_web() -> str:
    out = [
        "// Generated by scripts/gen_icons.py. Do not edit.",
        "// Lucide icons (ISC licence) plus own furniture icons in the same style.",
        "import { createLucideIcon, type LucideIcon } from 'lucide-react'",
        "",
        "export type LocationIcon = { key: string; label: string; keywords: string; icon: LucideIcon }",
        "",
        "export const LOCATION_ICON_GROUPS: { name: string; icons: LocationIcon[] }[] = [",
    ]
    for group, icons in CATALOG:
        out += ["  {", f"    name: {json.dumps(group, ensure_ascii=False)},", "    icons: ["]
        for key, label, words in icons:
            nodes = [[tag, {**attrs, "key": str(i)}] for i, (tag, attrs) in enumerate(read_svg(key))]
            head = ", ".join(f"{k}: {json.dumps(v, ensure_ascii=False)}"
                             for k, v in (("key", key), ("label", label), ("keywords", words)))
            out.append(f"      {{ {head}, icon: createLucideIcon({json.dumps(key)}, {json.dumps(nodes)}) }},")
        out += ["    ],", "  },"]
    return "\n".join(out + ["]", ""])


def render_android() -> str:
    def q(s: str) -> str:
        return json.dumps(s, ensure_ascii=False).replace("$", "\\$")

    out = [
        "// Generated by scripts/gen_icons.py. Do not edit.",
        "package de.techkev.inventa.ui.components",
        "",
        "/** Icon of a location type; `path` is drawn by [Lucide.icon]. */",
        "class LocationIcon(val key: String, val label: String, val path: String)",
        "",
        "/** Lucide icons (ISC licence) plus own furniture icons in the same style, same keys as web and server. */",
        "object LocationIcons {",
        "    val groups: List<Pair<String, List<LocationIcon>>> = listOf(",
    ]
    for group, icons in CATALOG:
        out.append(f"        {q(group)} to listOf(")
        for key, label, _ in icons:
            path = " ".join(to_path(tag, attrs) for tag, attrs in read_svg(key))
            out.append(f"            LocationIcon({q(key)}, {q(label)}, {q(path)}),")
        out.append("        ),")
    out += [
        "    )",
        "",
        "    val byKey: Map<String, LocationIcon> = groups.flatMap { it.second }.associateBy { it.key }",
        "}",
        "",
    ]
    return "\n".join(out)


def main() -> int:
    keys = [key for _, icons in CATALOG for key, _, _ in icons]
    files = {p.stem for p in SVG_DIR.glob("*.svg")}
    if len(keys) != len(set(keys)) or set(keys) != files:
        dup = sorted({k for k in keys if keys.count(k) > 1})
        print(f"Catalog and SVG files differ: {sorted(set(keys) ^ files)}, duplicates: {dup}")
        return 1
    stale = False
    for path, content in ((WEB, render_web()), (ANDROID, render_android())):
        if "--check" in sys.argv:
            if not path.exists() or path.read_text("utf-8") != content:
                print(f"Out of date: {path.relative_to(ROOT)}")
                stale = True
        else:
            path.write_text(content, "utf-8")
    return 1 if stale else 0


if __name__ == "__main__":
    sys.exit(main())
